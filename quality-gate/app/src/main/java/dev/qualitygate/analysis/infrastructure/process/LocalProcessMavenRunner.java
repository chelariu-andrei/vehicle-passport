package dev.qualitygate.analysis.infrastructure.process;

import dev.qualitygate.analysis.application.port.out.MavenRunnerPort;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

/**
 * Runs {@code mvn} as a local process. The child sees only a whitelisted environment: {@code PATH},
 * {@code JAVA_HOME}, {@code MAVEN_*}, {@code HOME} and {@code LANG}. Nothing else (GITHUB_*, ACTIONS_*,
 * RUNNER_*, tokens) is inherited. Key matching is case-sensitive on POSIX and case-insensitive on Windows.
 * When the parent has no {@code HOME}, a fresh owner-only temporary directory is used as {@code HOME} for the
 * run and deleted afterwards; when it has no {@code LANG} it defaults to {@code C.UTF-8}.
 *
 * <p>Output is untrusted, so memory is bounded: a line is cut at 64 KiB, the full log keeps at most its first and
 * last 2 MiB, and the tail is a 100-line ring buffer. The pipe is always drained to the end.
 */
public class LocalProcessMavenRunner implements MavenRunnerPort {

    private static final int TAIL_LINES = 100;
    private static final int MAX_LINE = 64 * 1024;
    private static final int HALF_LOG = 2 * 1024 * 1024;
    private static final String DEFAULT_LANG = "C.UTF-8";

    private final Map<String, String> parentEnv;
    private final ProcessLauncher launcher;

    public LocalProcessMavenRunner(Map<String, String> parentEnv, ProcessLauncher launcher) {
        this.parentEnv = parentEnv;
        this.launcher = launcher;
    }

    @Override
    public MavenResult run(Path workdir, List<String> argv, Duration timeout) {
        Path tempHome = null;
        try {
            Map<String, String> env = whitelistedEnv();
            if (!env.containsKey("HOME")) {
                tempHome = createHome();
                env.put("HOME", tempHome.toString());
            }
            return execute(workdir, argv, timeout, env);
        } finally {
            if (tempHome != null) {
                deleteRecursively(tempHome);
            }
        }
    }

    private MavenResult execute(Path workdir, List<String> argv, Duration timeout, Map<String, String> env) {
        List<String> command = new ArrayList<>();
        command.add(mvnExecutable());
        command.addAll(argv);
        ProcessBuilder builder = new ProcessBuilder(command).directory(workdir.toFile()).redirectErrorStream(true);
        builder.environment().clear();
        builder.environment().putAll(env);

        Process process;
        try {
            process = launcher.start(builder);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot start mvn in " + workdir, e);
        }
        BoundedLog log = new BoundedLog();
        Thread reader = new Thread(() -> readLines(process, log), "mvn-output");
        reader.setDaemon(true);
        reader.start();

        boolean finished;
        boolean interrupted = false;
        try {
            finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            interrupted = true;
            finished = false;
        }
        if (!finished) {
            destroyTree(process);
        }
        try {
            reader.join(5_000);
        } catch (InterruptedException e) {
            interrupted = true;
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        int exit = finished ? process.exitValue() : -1;
        return log.result(exit, !finished && !interrupted);
    }

    private Map<String, String> whitelistedEnv() {
        boolean windows = isWindows();
        Map<String, String> env = windows ? new TreeMap<>(String.CASE_INSENSITIVE_ORDER) : new java.util.LinkedHashMap<>();
        parentEnv.forEach((k, v) -> {
            if (k.equals("PATH") || k.equals("JAVA_HOME") || k.startsWith("MAVEN_") || k.equals("HOME")
                    || k.equals("LANG") || (windows && isWhitelistedIgnoreCase(k))) {
                env.putIfAbsent(k, v);
            }
        });
        env.putIfAbsent("LANG", DEFAULT_LANG);
        return env;
    }

    private static boolean isWhitelistedIgnoreCase(String k) {
        String n = k.toUpperCase(Locale.ROOT);
        return n.equals("PATH") || n.equals("JAVA_HOME") || n.startsWith("MAVEN_") || n.equals("HOME")
                || n.equals("LANG");
    }

    private static Path createHome() {
        try {
            // Files.createTempDirectory is owner-only (0700) on POSIX file systems.
            return Files.createTempDirectory("qg-home");
        } catch (IOException e) {
            throw new UncheckedIOException("cannot create temporary HOME", e);
        }
    }

    private static void deleteRecursively(Path dir) {
        try {
            Files.walkFileTree(dir, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.deleteIfExists(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path d, IOException exc) throws IOException {
                    Files.deleteIfExists(d);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ignored) {
            // best effort cleanup
        }
    }

    private static void readLines(Process process, BoundedLog log) {
        try (BufferedReader r =
                new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            StringBuilder line = new StringBuilder();
            boolean any = false;
            int c;
            while ((c = r.read()) != -1) {
                if (c == '\n') {
                    log.add(stripCr(line));
                    line.setLength(0);
                    any = false;
                } else {
                    any = true;
                    if (line.length() < MAX_LINE) {
                        line.append((char) c);
                    }
                }
            }
            if (any) {
                log.add(stripCr(line));
            }
        } catch (IOException ignored) {
            // stream closed because the process was destroyed
        }
    }

    private static String stripCr(StringBuilder sb) {
        int n = sb.length();
        return n > 0 && sb.charAt(n - 1) == '\r' ? sb.substring(0, n - 1) : sb.toString();
    }

    /** Collects output with O(cap) memory. */
    private static final class BoundedLog {
        private final StringBuilder head = new StringBuilder();
        private final Deque<String> fullTail = new ArrayDeque<>();
        private final Deque<String> lastLines = new ArrayDeque<>();
        private long tailChars;
        private long truncated;
        private boolean headFull;

        synchronized void add(String line) {
            lastLines.addLast(line);
            if (lastLines.size() > TAIL_LINES) {
                lastLines.removeFirst();
            }
            int size = line.length() + 1;
            if (!headFull && head.length() + size <= HALF_LOG) {
                head.append(line).append('\n');
                return;
            }
            headFull = true;
            fullTail.addLast(line);
            tailChars += size;
            while (tailChars > HALF_LOG && fullTail.size() > 1) {
                String dropped = fullTail.removeFirst();
                tailChars -= dropped.length() + 1;
                truncated += dropped.length() + 1;
            }
        }

        synchronized MavenResult result(int exit, boolean timedOut) {
            StringBuilder full = new StringBuilder(head);
            if (truncated > 0) {
                full.append("\n… ").append(truncated).append(" bytes truncated …\n");
            }
            fullTail.forEach(l -> full.append(l).append('\n'));
            if (!full.isEmpty() && full.charAt(full.length() - 1) == '\n') {
                full.setLength(full.length() - 1);
            }
            return new MavenResult(exit, timedOut, String.join("\n", lastLines), full.toString());
        }
    }

    /** Destroys descendants deepest-first, then the process itself. */
    private static void destroyTree(Process process) {
        List<ProcessHandle> all = new ArrayList<>(process.descendants().toList());
        all.sort(Comparator.comparingInt((ProcessHandle h) -> depth(h)).reversed());
        all.forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
    }

    private static int depth(ProcessHandle h) {
        int d = 0;
        for (ProcessHandle p = h; p.parent().isPresent(); p = p.parent().get()) {
            d++;
        }
        return d;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private static String mvnExecutable() {
        return isWindows() ? "mvn.cmd" : "mvn";
    }
}
