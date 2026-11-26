package dev.qualitygate.analysis.infrastructure.process;

import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.analysis.application.port.out.MavenRunnerPort.MavenResult;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class LocalProcessMavenRunnerTest {

    private static final Path WORKDIR = Path.of("work");

    @Test
    void env_isWhitelisted_noGithubOrTokenVariables() {
        Map<String, String> parent = new LinkedHashMap<>();
        parent.put("GITHUB_TOKEN", "secret");
        parent.put("ACTIONS_RUNTIME_TOKEN", "secret");
        parent.put("RUNNER_TEMP", "/tmp");
        parent.put("PATH", "/bin");
        parent.put("JAVA_HOME", "/jdk");
        parent.put("MAVEN_OPTS", "-Xmx1g");
        FakeLauncher launcher = new FakeLauncher(new FakeProcess("ok", 0, true));

        new LocalProcessMavenRunner(parent, launcher).run(WORKDIR, List.of("verify"), Duration.ofSeconds(5));

        assertThat(launcher.builder.environment().keySet())
                .containsExactlyInAnyOrder("PATH", "JAVA_HOME", "MAVEN_OPTS", "HOME", "LANG");
        assertThat(launcher.builder.environment()).containsEntry("MAVEN_OPTS", "-Xmx1g");
    }

    @Test
    void env_passesParentHomeAndLangWhenPresent() {
        Map<String, String> parent = Map.of("HOME", "/home/x", "LANG", "de_DE.UTF-8");
        FakeLauncher launcher = new FakeLauncher(new FakeProcess("ok", 0, true));

        new LocalProcessMavenRunner(parent, launcher).run(WORKDIR, List.of("verify"), Duration.ofSeconds(5));

        assertThat(launcher.builder.environment())
                .containsEntry("HOME", "/home/x")
                .containsEntry("LANG", "de_DE.UTF-8");
    }

    @Test
    void argv_isMvnPlusGivenArgs_inWorkdir() {
        FakeLauncher launcher = new FakeLauncher(new FakeProcess("ok", 0, true));

        MavenResult r = new LocalProcessMavenRunner(Map.of(), launcher)
                .run(WORKDIR, List.of("-B", "verify"), Duration.ofSeconds(5));

        List<String> cmd = launcher.builder.command();
        assertThat(cmd.get(0)).matches("mvn(\\.cmd)?");
        assertThat(cmd.subList(1, cmd.size())).containsExactly("-B", "verify");
        assertThat(launcher.builder.directory().toPath()).isEqualTo(WORKDIR);
        assertThat(launcher.builder.redirectErrorStream()).isTrue();
        assertThat(r.exitCode()).isZero();
        assertThat(r.timedOut()).isFalse();
    }

    @Test
    void timeout_destroysProcessTree_andFlagsTimedOut() {
        List<String> events = new ArrayList<>();
        FakeProcess process = new FakeProcess("partial", -1, false);
        process.events = events;
        process.descendantHandles = List.of(handle("child", events), handle("grandchild", events));
        FakeLauncher launcher = new FakeLauncher(process);

        MavenResult r = new LocalProcessMavenRunner(Map.of(), launcher)
                .run(WORKDIR, List.of("verify"), Duration.ofMillis(10));

        assertThat(r.timedOut()).isTrue();
        assertThat(events).containsExactly("child", "grandchild", "process");
        assertThat(r.fullLog()).contains("partial");
    }

    @Test
    void logTail_isLast100Lines() {
        String out = String.join("\n", IntStream.rangeClosed(1, 250).mapToObj(i -> "line" + i).toList());
        FakeLauncher launcher = new FakeLauncher(new FakeProcess(out, 1, true));

        MavenResult r = new LocalProcessMavenRunner(Map.of(), launcher)
                .run(WORKDIR, List.of("verify"), Duration.ofSeconds(5));

        String[] tail = r.logTail100().split("\n");
        assertThat(tail).hasSize(100);
        assertThat(tail[0]).isEqualTo("line151");
        assertThat(tail[99]).isEqualTo("line250");
        assertThat(r.fullLog().split("\n")).hasSize(250);
        assertThat(r.exitCode()).isEqualTo(1);
    }

    @Test
    void hugeOutput_fullLogBounded_tailIntact() {
        FakeProcess p = new FakeProcess("", 0, true);
        p.stream = new LineGenerator(12L * 1024 * 1024, "line");
        MavenResult r = new LocalProcessMavenRunner(Map.of(), new FakeLauncher(p))
                .run(WORKDIR, List.of("verify"), Duration.ofSeconds(5));

        assertThat(r.fullLog().length()).isLessThan(4 * 1024 * 1024 + 200);
        assertThat(r.fullLog()).contains("bytes truncated");
        assertThat(r.logTail100().split("\n")).hasSize(100);
        assertThat(r.logTail100()).endsWith("line");
        assertThat(r.fullLog()).endsWith("line");
    }

    @Test
    void singleHugeLineWithoutNewline_truncated_noOom() {
        FakeProcess p = new FakeProcess("", 0, true);
        p.stream = new LineGenerator(20L * 1024 * 1024, null);
        MavenResult r = new LocalProcessMavenRunner(Map.of(), new FakeLauncher(p))
                .run(WORKDIR, List.of("verify"), Duration.ofSeconds(5));

        assertThat(r.fullLog().length()).isLessThanOrEqualTo(64 * 1024);
        assertThat(r.logTail100().length()).isLessThanOrEqualTo(64 * 1024);
    }

    @Test
    void fewerThan100Lines_tailHasAll_noPhantomEmptyLine() {
        FakeLauncher launcher = new FakeLauncher(new FakeProcess("a\nb\nc\n", 0, true));
        MavenResult r = new LocalProcessMavenRunner(Map.of(), launcher)
                .run(WORKDIR, List.of("verify"), Duration.ofSeconds(5));
        assertThat(r.logTail100()).isEqualTo("a\nb\nc");
        assertThat(r.fullLog()).isEqualTo("a\nb\nc");
    }

    @Test
    void noParentHome_usesFreshPerRunDirectory_deletedAfterRun() throws Exception {
        FakeLauncher launcher = new FakeLauncher(new FakeProcess("ok", 0, true));
        new LocalProcessMavenRunner(Map.of(), launcher).run(WORKDIR, List.of("verify"), Duration.ofSeconds(5));
        new LocalProcessMavenRunner(Map.of(), launcher).run(WORKDIR, List.of("verify"), Duration.ofSeconds(5));

        assertThat(launcher.homes).hasSize(2);
        assertThat(launcher.homes.get(0)).isNotEqualTo(launcher.homes.get(1));
        assertThat(launcher.homes).allSatisfy(h -> assertThat(Files.exists(Path.of(h))).isFalse());
        assertThat(launcher.homeExistedAtStart).containsOnly(true);
        assertThat(launcher.homes.get(0)).isNotEqualTo(System.getProperty("java.io.tmpdir"));
    }

    @Test
    void env_posixKeysAreCaseSensitive_noDuplicateCaseKeys() {
        Map<String, String> parent = new LinkedHashMap<>();
        parent.put("PATH", "/bin");
        parent.put("Path", "/other");
        FakeLauncher launcher = new FakeLauncher(new FakeProcess("ok", 0, true));
        new LocalProcessMavenRunner(parent, launcher).run(WORKDIR, List.of("v"), Duration.ofSeconds(5));
        assertThat(launcher.builder.environment().keySet().stream().filter(k -> k.equalsIgnoreCase("path")))
                .hasSize(1);
    }

    private static final class LineGenerator extends InputStream {
        private final long total;
        private final String lastLine;
        private long pos;
        private long n;
        private byte[] cur = new byte[0];
        private int ci;

        LineGenerator(long total, String lastLine) {
            this.total = total;
            this.lastLine = lastLine;
        }

        @Override
        public int read() {
            if (cur == null) {
                return -1;
            }
            if (ci >= cur.length) {
                if (pos >= total) {
                    if (lastLine == null) {
                        cur = null;
                        return -1;
                    }
                    cur = lastLine.getBytes(StandardCharsets.UTF_8);
                    ci = 0;
                    pos = Long.MIN_VALUE;
                    return read();
                }
                if (pos == Long.MIN_VALUE) {
                    cur = null;
                    return -1;
                }
                cur = lastLine == null
                        ? new byte[] {'x'}
                        : ("filler line number " + (n++) + "\n").getBytes(StandardCharsets.UTF_8);
                ci = 0;
                pos += cur.length;
            }
            return cur[ci++];
        }
    }

    private static ProcessHandle handle(String name, List<String> events) {
        return (ProcessHandle) Proxy.newProxyInstance(
                ProcessHandle.class.getClassLoader(), new Class<?>[] {ProcessHandle.class}, (p, m, a) -> {
                    switch (m.getName()) {
                        case "destroyForcibly", "destroy" -> {
                            events.add(name);
                            return true;
                        }
                        case "descendants" -> {
                            return Stream.empty();
                        }
                        case "parent" -> {
                            return java.util.Optional.empty();
                        }
                        default -> {
                            return m.getReturnType() == boolean.class ? (Object) false : null;
                        }
                    }
                });
    }

    private static final class FakeLauncher implements ProcessLauncher {
        final Process process;
        ProcessBuilder builder;
        final List<String> homes = new ArrayList<>();
        final List<Boolean> homeExistedAtStart = new ArrayList<>();

        FakeLauncher(Process process) {
            this.process = process;
        }

        @Override
        public Process start(ProcessBuilder b) {
            this.builder = b;
            String h = b.environment().get("HOME");
            homes.add(h);
            homeExistedAtStart.add(Files.isDirectory(Path.of(h)));
            return process;
        }
    }

    private static final class FakeProcess extends Process {
        final String output;
        final int exit;
        final boolean finishes;
        List<String> events = new ArrayList<>();
        List<ProcessHandle> descendantHandles = List.of();
        InputStream stream;

        FakeProcess(String output, int exit, boolean finishes) {
            this.output = output;
            this.exit = exit;
            this.finishes = finishes;
        }

        @Override
        public OutputStream getOutputStream() {
            return OutputStream.nullOutputStream();
        }

        @Override
        public InputStream getInputStream() {
            return stream != null ? stream : new ByteArrayInputStream(output.getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public InputStream getErrorStream() {
            return InputStream.nullInputStream();
        }

        @Override
        public int waitFor() {
            return exit;
        }

        @Override
        public boolean waitFor(long timeout, TimeUnit unit) {
            return finishes;
        }

        @Override
        public int exitValue() {
            return exit;
        }

        @Override
        public void destroy() {
            events.add("process");
        }

        @Override
        public Process destroyForcibly() {
            events.add("process");
            return this;
        }

        @Override
        public Stream<ProcessHandle> descendants() {
            return descendantHandles.stream();
        }
    }
}
