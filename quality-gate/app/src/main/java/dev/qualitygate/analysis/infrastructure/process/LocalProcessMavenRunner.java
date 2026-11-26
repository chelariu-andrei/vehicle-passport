package dev.qualitygate.analysis.infrastructure.process;

import dev.qualitygate.analysis.application.port.out.MavenRunnerPort;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Runs {@code mvn} as a local process. The child sees only a whitelisted environment: {@code PATH},
 * {@code JAVA_HOME}, {@code MAVEN_*}, {@code HOME} and {@code LANG}. Nothing else (GITHUB_*, ACTIONS_*,
 * RUNNER_*, tokens) is inherited. When the parent has no {@code HOME} it defaults to
 * {@code java.io.tmpdir}; when it has no {@code LANG} it defaults to {@code C.UTF-8}.
 */
public class LocalProcessMavenRunner implements MavenRunnerPort {

    private static final int TAIL_LINES = 100;
    private static final String DEFAULT_LANG = "C.UTF-8";

    private final Map<String, String> parentEnv;
    private final ProcessLauncher launcher;

    public LocalProcessMavenRunner(Map<String, String> parentEnv, ProcessLauncher launcher) {
        this.parentEnv = parentEnv;
        this.launcher = launcher;
    }

    @Override
    public MavenResult run(Path workdir, List<String> argv, Duration timeout) {
        List<String> command = new ArrayList<>();
        command.add(mvnExecutable());
        command.addAll(argv);
        ProcessBuilder builder = new ProcessBuilder(command).directory(workdir.toFile()).redirectErrorStream(true);
        builder.environment().clear();
        builder.environment().putAll(whitelistedEnv());

        Process process;
        try {
            process = launcher.start(builder);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot start mvn in " + workdir, e);
        }
        List<String> lines = new ArrayList<>();
        Thread reader = new Thread(() -> readLines(process, lines), "mvn-output");
        reader.setDaemon(true);
        reader.start();

        boolean finished;
        try {
            finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            finished = false;
        }
        if (!finished) {
            destroyTree(process);
        }
        try {
            reader.join(5_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        int exit = finished ? process.exitValue() : -1;
        synchronized (lines) {
            int from = Math.max(0, lines.size() - TAIL_LINES);
            return new MavenResult(
                    exit, !finished, String.join("\n", lines.subList(from, lines.size())), String.join("\n", lines));
        }
    }

    private Map<String, String> whitelistedEnv() {
        Map<String, String> env = new java.util.LinkedHashMap<>();
        parentEnv.forEach((k, v) -> {
            String name = k.toUpperCase(Locale.ROOT);
            if (name.equals("PATH") || name.equals("JAVA_HOME") || name.startsWith("MAVEN_")
                    || name.equals("HOME") || name.equals("LANG")) {
                env.put(k, v);
            }
        });
        env.computeIfAbsent("HOME", k -> System.getProperty("java.io.tmpdir"));
        env.computeIfAbsent("LANG", k -> DEFAULT_LANG);
        return env;
    }

    private static void readLines(Process process, List<String> sink) {
        try (BufferedReader r =
                new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                synchronized (sink) {
                    sink.add(line);
                }
            }
        } catch (IOException ignored) {
            // stream closed because the process was destroyed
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

    private static String mvnExecutable() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win") ? "mvn.cmd" : "mvn";
    }
}
