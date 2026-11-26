package dev.qualitygate.analysis.infrastructure.process;

import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.analysis.application.port.out.BinaryToolPort.ToolResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Runs real child processes: the test JVM's own {@code java} launching a one-file program. */
class BinaryToolRunnerTest {

    private static final String PROGRAM = """
            public class Tool {
                public static void main(String[] args) throws Exception {
                    switch (args[0]) {
                        case "exit" -> {
                            System.out.println("to-stdout");
                            System.err.println("to-stderr");
                            System.exit(Integer.parseInt(args[1]));
                        }
                        case "env" -> System.out.println(String.join(",", new java.util.TreeSet<>(System.getenv().keySet())));
                        case "cwd" -> System.out.println(new java.io.File(".").getCanonicalPath());
                        case "sleep" -> Thread.sleep(60_000);
                        default -> throw new IllegalArgumentException(args[0]);
                    }
                }
            }
            """;

    @TempDir
    Path dir;

    private static String java() {
        return Path.of(System.getProperty("java.home"), "bin", "java").toString();
    }

    private ToolResult run(Map<String, String> env, Duration timeout, String... args) throws IOException {
        Files.writeString(dir.resolve("Tool.java"), PROGRAM);
        List<String> argv = new java.util.ArrayList<>(List.of(java(), "Tool.java"));
        argv.addAll(List.of(args));
        return new BinaryToolRunner(env, ProcessBuilder::start).run(dir, argv, timeout);
    }

    @Test
    void keepsStdoutAndStderrApart_andReportsTheExitCode() throws IOException {
        ToolResult r = run(System.getenv(), Duration.ofSeconds(60), "exit", "1");

        assertThat(r.exitCode()).isEqualTo(1);
        assertThat(r.timedOut()).isFalse();
        assertThat(r.stdout().strip()).isEqualTo("to-stdout");
        assertThat(r.stderr().strip()).isEqualTo("to-stderr");
    }

    @Test
    void runsInTheWorkdir() throws IOException {
        ToolResult r = run(System.getenv(), Duration.ofSeconds(60), "cwd");

        assertThat(Path.of(r.stdout().strip()).toRealPath()).isEqualTo(dir.toRealPath());
    }

    @Test
    void environmentIsWhitelisted() throws IOException {
        Map<String, String> parent = new LinkedHashMap<>(System.getenv());
        parent.put("GITHUB_TOKEN", "secret");
        parent.put("ACTIONS_RUNTIME_TOKEN", "secret");

        ToolResult r = run(parent, Duration.ofSeconds(60), "env");

        assertThat(r.exitCode()).as(r.stderr()).isZero();
        assertThat(r.stdout()).doesNotContain("GITHUB_TOKEN").doesNotContain("ACTIONS_RUNTIME_TOKEN");
    }

    @Test
    void timeoutDestroysTheProcess() throws IOException {
        long start = System.nanoTime();

        ToolResult r = run(System.getenv(), Duration.ofSeconds(3), "sleep");

        assertThat(r.timedOut()).isTrue();
        assertThat(r.exitCode()).isEqualTo(-1);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(30));
    }
}
