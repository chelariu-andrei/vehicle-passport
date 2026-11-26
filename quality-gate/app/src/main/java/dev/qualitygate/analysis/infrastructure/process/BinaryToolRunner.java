package dev.qualitygate.analysis.infrastructure.process;

import dev.qualitygate.analysis.application.port.out.BinaryToolPort;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Runs a pinned binary tool (google-java-format, osv-scanner, oasdiff) as a local process with the same environment
 * whitelist as the Maven runner ({@link ProcessEnv}): no secrets, no Docker socket. Standard output and standard error
 * are kept apart and bounded (16 MiB and 64 KiB; the rest is drained and dropped), and a process that outlives the
 * timeout is destroyed with its descendants.
 */
public class BinaryToolRunner implements BinaryToolPort {

    static final int MAX_STDOUT = 16 * 1024 * 1024;
    static final int MAX_STDERR = 64 * 1024;

    private final Map<String, String> parentEnv;
    private final ProcessLauncher launcher;

    public BinaryToolRunner(Map<String, String> parentEnv, ProcessLauncher launcher) {
        this.parentEnv = parentEnv;
        this.launcher = launcher;
    }

    @Override
    public ToolResult run(Path workdir, List<String> argv, Duration timeout) {
        ProcessBuilder builder = new ProcessBuilder(argv).directory(workdir.toFile());
        builder.environment().clear();
        builder.environment().putAll(ProcessEnv.whitelisted(parentEnv));
        Process process;
        try {
            process = launcher.start(builder);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot start " + argv.get(0) + " in " + workdir, e);
        }
        try {
            process.getOutputStream().close();
        } catch (IOException ignored) {
            // nothing to feed
        }
        Capture out = new Capture(process.getInputStream(), MAX_STDOUT);
        Capture err = new Capture(process.getErrorStream(), MAX_STDERR);
        Thread outThread = daemon(out, "tool-stdout");
        Thread errThread = daemon(err, "tool-stderr");

        boolean finished;
        boolean interrupted = false;
        try {
            finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            interrupted = true;
            finished = false;
        }
        if (!finished) {
            List<ProcessHandle> all = process.descendants().sorted(
                    Comparator.comparingInt(BinaryToolRunner::depth).reversed()).toList();
            all.forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
        }
        try {
            outThread.join(5_000);
            errThread.join(5_000);
        } catch (InterruptedException e) {
            interrupted = true;
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        return new ToolResult(finished ? process.exitValue() : -1, !finished && !interrupted, out.text(), err.text());
    }

    private static Thread daemon(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        t.start();
        return t;
    }

    private static int depth(ProcessHandle h) {
        int d = 0;
        for (ProcessHandle p = h; p.parent().isPresent(); p = p.parent().get()) {
            d++;
        }
        return d;
    }

    /** Keeps the first {@code cap} bytes and drains the rest of the stream. */
    private static final class Capture implements Runnable {
        private final InputStream in;
        private final int cap;
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();

        Capture(InputStream in, int cap) {
            this.in = in;
            this.cap = cap;
        }

        @Override
        public void run() {
            byte[] chunk = new byte[8192];
            try (in) {
                int n;
                while ((n = in.read(chunk)) != -1) {
                    synchronized (buffer) {
                        buffer.write(chunk, 0, Math.min(n, Math.max(0, cap - buffer.size())));
                    }
                }
            } catch (IOException ignored) {
                // stream closed because the process was destroyed
            }
        }

        String text() {
            synchronized (buffer) {
                return buffer.toString(StandardCharsets.UTF_8);
            }
        }
    }
}
