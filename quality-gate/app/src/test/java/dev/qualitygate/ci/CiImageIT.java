package dev.qualitygate.ci;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Builds the runner image's {@code ci} target ({@code runner/Dockerfile --target ci}) for each requested Java version
 * and runs the packaged {@code quality-gate} CLI in it. Runs only with {@code -Pdocker-tests}; skipped when no
 * Docker daemon answers. Java versions come from {@code -Dqg.ci-image.java=21,25} (default both images).
 */
@Tag("docker")
class CiImageIT {

    /** The Docker build context: {@code quality-gate/} (failsafe runs with {@code quality-gate/app} as cwd). */
    private static final Path CONTEXT = Path.of("..").toAbsolutePath().normalize();
    private static final Path FIXTURE = Path.of("src/test/resources/fixtures/ci/tiny-maven").toAbsolutePath();
    private static final Path WORK = Path.of("target/ci-image-it").toAbsolutePath();
    private static final String ARBITRARY_USER = "1001:1001";
    private static final String HEAD_SHA = "1".repeat(40);
    private static final String BASE_SHA = "2".repeat(40);
    private static final ObjectMapper JSON = new ObjectMapper();

    private static String toolsetVersion;

    static Stream<Integer> javaVersions() {
        return Arrays.stream(System.getProperty("qg.ci-image.java", "21,25").split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).map(Integer::valueOf);
    }

    @BeforeAll
    static void buildImages() throws IOException {
        assumeTrue(dockerAvailable(), "Docker daemon not available; skipping CiImageIT");
        toolsetVersion = toolsetVersion();
        Files.createDirectories(WORK);
        for (int java : javaVersions().toList()) {
            Path log = WORK.resolve("build-" + java + ".log");
            long start = System.nanoTime();
            Result r = exec(List.of("docker", "build", "-f", CONTEXT.resolve("runner/Dockerfile").toString(),
                    "--target", "ci", "--build-arg", "JAVA_VERSION=" + java,
                    "--build-arg", "TOOLSET_VERSION=" + toolsetVersion, "-t", image(java), CONTEXT.toString()),
                    Duration.ofMinutes(40), log);
            System.out.printf("CiImageIT: docker build %s exited %d after %ds (log %s)%n", image(java), r.exit(),
                    TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start), log);
            assertThat(r.exit()).as("docker build of %s failed:%n%s", image(java), r.tail()).isZero();
        }
    }

    @ParameterizedTest(name = "java {0}")
    @MethodSource("javaVersions")
    void cliStartsAndPrintsToolsetVersion(int java) {
        Result version = docker("run", "--rm", image(java), "quality-gate", "--version");
        assertThat(version.exit()).as(version.output()).isZero();
        assertThat(version.stdout().strip()).isEqualTo("toolset.version=" + toolsetVersion);

        // The entry point is the wrapper itself, so `docker run <image> <args>` works without naming it.
        Result direct = docker("run", "--rm", image(java), "--version");
        assertThat(direct.stdout().strip()).isEqualTo("toolset.version=" + toolsetVersion);

        // The JVM really starts the ci @QuarkusMain: CiArgs rejects the missing --head with exit 2 (ERROR).
        Result started = docker("run", "--rm", image(java), "--mode", "push", "--out", "/tmp/out");
        assertThat(started.exit()).as(started.output()).isEqualTo(2);
        assertThat(started.stderr()).contains("--head is required");
    }

    @ParameterizedTest(name = "java {0}")
    @MethodSource("javaVersions")
    void bundledJre25_andMavenJdkMatchesRequested(int java) {
        Result jre = docker("run", "--rm", "--entrypoint", "/opt/qg-jre/bin/java", image(java), "-version");
        assertThat(jre.exit()).isZero();
        assertThat(jre.stderr()).containsPattern("version \"25[.\"]");

        Result wrapper = docker("run", "--rm", "--entrypoint", "cat", image(java), "/usr/local/bin/quality-gate");
        assertThat(wrapper.stdout()).contains("/opt/qg-jre/bin/java").doesNotContain("\r");

        Result mvn = docker("run", "--rm", "--entrypoint", "mvn", image(java), "-v");
        assertThat(mvn.exit()).as(mvn.output()).isZero();
        assertThat(mvn.stdout()).containsPattern("Java version: " + java + "[.\\s]");

        // JAVA_HOME (what Maven and the analysed build use) stays the image's JDK, not the CLI's JRE.
        Result home = docker("run", "--rm", "--entrypoint", "sh", image(java), "-c", "echo $JAVA_HOME; java -version");
        assertThat(home.stdout()).doesNotContain("qg-jre");
        assertThat(home.stderr()).containsPattern("version \"" + java + "[.\"]");
    }

    @ParameterizedTest(name = "java {0}")
    @MethodSource("javaVersions")
    void gitIsNotRequired(int java) throws IOException {
        Path dir = fresh("nogit-" + java);
        Path head = copy(FIXTURE.resolve("head"), dir.resolve("head"));
        Path out = Files.createDirectories(dir.resolve("out"));
        openUp(dir);
        // A poisoned `git` first on PATH (inherited by Maven too) records any call and fails.
        String script = "mkdir -p /tmp/nogit && printf '#!/bin/sh\\ntouch /out/git-called\\nexit 1\\n' > /tmp/nogit/git"
                + " && chmod +x /tmp/nogit/git && export PATH=/tmp/nogit:$PATH"
                + " && quality-gate --mode push --head-sha " + HEAD_SHA + " --head /work/head --out /out/report";
        Result r = docker("run", "--rm", "--network", "none", mount(head, "/work/head"), mount(out, "/out"),
                "--entrypoint", "sh", image(java), "-c", script);
        assertThat(r.exit()).as(r.output()).isZero();
        assertThat(out.resolve("git-called")).doesNotExist();
        assertThat(gate(out.resolve("report/report.json"))).isEqualTo("PASSED");
    }

    @ParameterizedTest(name = "java {0}")
    @MethodSource("javaVersions")
    void runsAsArbitraryUid(int java) throws IOException {
        Path dir = fresh("uid-" + java);
        Path head = copy(FIXTURE.resolve("head"), dir.resolve("head"));
        Path out = Files.createDirectories(dir.resolve("out"));
        Path m2 = Files.createDirectories(dir.resolve("m2"));
        openUp(dir);

        // No passwd entry and HOME=/ (not writable): the wrapper falls back to a private HOME and Maven repository.
        Result bare = docker("run", "--rm", "--network", "none", "--user", ARBITRARY_USER, mount(head, "/work/head"),
                mount(out, "/out"), image(java), "--mode", "push", "--head-sha", HEAD_SHA, "--head", "/work/head",
                "--out", "/out/bare");
        assertThat(bare.exit()).as(bare.output()).isZero();
        assertThat(gate(out.resolve("bare/report.json"))).isEqualTo("PASSED");

        // A mounted, writable Maven cache (the workflow's actions/cache directory) is used as the local repository.
        Result cached = docker("run", "--rm", "--network", "none", "--user", ARBITRARY_USER,
                mount(head, "/work/head"), mount(out, "/out"), mount(m2, "/cache/m2"), "-e", "QG_M2_REPO=/cache/m2",
                image(java), "--mode", "push", "--head-sha", HEAD_SHA, "--head", "/work/head", "--out", "/out/cached");
        assertThat(cached.exit()).as(cached.output()).isZero();
        assertThat(gate(out.resolve("cached/report.json"))).isEqualTo("PASSED");

        // QG_M2_REPO is really used: a repository the uid cannot write is refused up front (exit 2, readable).
        Result readOnly = docker("run", "--rm", "--user", ARBITRARY_USER, "-e", "QG_M2_REPO=/opt/qg-m2", image(java),
                "--mode", "push", "--head", "/work/head", "--out", "/tmp/out");
        assertThat(readOnly.exit()).isEqualTo(2);
        assertThat(readOnly.stderr()).contains("Maven repository /opt/qg-m2 is not writable for uid 1001");
    }

    @ParameterizedTest(name = "java {0}")
    @MethodSource("javaVersions")
    void wrapperUsesFreshPrivateHome_andRejectsWhitespaceRepo(int java) {
        // A pre-planted symlink at the old predictable fallback path must not be followed: the wrapper makes a new
        // mktemp -d HOME (owned by the uid, mode 0700). CiArgs then rejects the missing --head (exit 2).
        String script = "mkdir /tmp/victim && ln -s /tmp/victim /tmp/qg-home-1001 && ln -s /tmp/victim /tmp/qg-home-;"
                + " quality-gate --mode push --out /tmp/o >/dev/null 2>&1; echo rc=$?;"
                + " echo victim=$(ls -A /tmp/victim | wc -l);"
                + " for d in /tmp/qg-home-?*; do [ -L \"$d\" ] || stat -c 'home=%U:%a' \"$d\"; done";
        Result planted = docker("run", "--rm", "--user", ARBITRARY_USER, "--entrypoint", "sh", image(java), "-c",
                script);
        assertThat(planted.stdout()).as(planted.output())
                .contains("rc=2", "victim=0").containsPattern("home=(1001|UNKNOWN):700");

        Result spaced = docker("run", "--rm", "--user", ARBITRARY_USER, "-e", "QG_M2_REPO=/tmp/a b", image(java),
                "--mode", "push", "--head", "/work/head", "--out", "/tmp/out");
        assertThat(spaced.exit()).isEqualTo(2);
        assertThat(spaced.stderr()).contains("must not contain whitespace");
    }

    @ParameterizedTest(name = "java {0}")
    @MethodSource("javaVersions")
    void startsWithoutDatabaseOrHttp(int java) throws IOException {
        Path dir = fresh("nodb-" + java);
        Path head = copy(FIXTURE.resolve("head"), dir.resolve("head"));
        Path out = Files.createDirectories(dir.resolve("out"));
        openUp(dir);
        // While the CLI runs, tries every 0.1 s to connect to the configured HTTP port (127.0.0.1:8787, from
        // application.properties) and records each success; afterwards lists every file created during the run that
        // is a database file or the default data directory. (/proc/net/tcp is not reliable under Docker Desktop.)
        String probe = "touch /tmp/marker; quality-gate --mode push --head-sha " + HEAD_SHA
                + " --head /work/head --out /out/%1$s > /out/%1$s.log 2>&1 &"
                + " pid=$!; n=0; while kill -0 $pid 2>/dev/null; do"
                + " if (exec 3<>/dev/tcp/127.0.0.1/8787) 2>/dev/null; then echo open >> /out/%1$s.listen; fi;"
                + " n=$((n+1)); sleep 0.1; done;"
                + " wait $pid; rc=$?; echo $n > /out/%1$s.polls;"
                + " find / \\( -path /proc -o -path /sys -o -path /dev \\) -prune -o -newer /tmp/marker"
                + " \\( -name '*.db' -o -name '*.db-journal' -o -name '*.sqlite' -o -path '*/data' \\)"
                + " -print > /out/%1$s.files;"
                + " exit $rc";

        Result ci = docker("run", "--rm", mount(head, "/work/head"), mount(out, "/out"), "--entrypoint", "bash",
                image(java), "-c", probe.formatted("ci"));
        assertThat(ci.exit()).as(read(out.resolve("ci.log"))).isZero();
        assertThat(Integer.parseInt(read(out.resolve("ci.polls")).strip())).as("probe polls").isGreaterThan(5);
        assertThat(read(out.resolve("ci.listen"))).as("connections to the HTTP port").isBlank();
        assertThat(read(out.resolve("ci.files"))).as("database files").isBlank();
        assertThat(read(out.resolve("ci.log"))).doesNotContain("Listening on: http").contains("Profile ci activated");

        // Positive control: the same probe connects when the ci profile's runtime override is undone, which also
        // shows quarkus.http.host-enabled is a runtime property of the packaged jar.
        Result control = docker("run", "--rm", mount(head, "/work/head"), mount(out, "/out"),
                "-e", "QG_JAVA_OPTS=-Dquarkus.http.host-enabled=true", "--entrypoint", "bash", image(java), "-c",
                probe.formatted("on"));
        assertThat(control.exit()).as(read(out.resolve("on.log"))).isZero();
        assertThat(read(out.resolve("on.listen"))).as("control connects to the HTTP port").contains("open");
    }

    @ParameterizedTest(name = "java {0}")
    @MethodSource("javaVersions")
    void analyzesTinyFixture(int java) throws IOException {
        Path dir = fresh("tiny-" + java);
        Path base = copy(FIXTURE.resolve("base"), dir.resolve("base"));
        Path head = copy(FIXTURE.resolve("head"), dir.resolve("head"));
        Path out = Files.createDirectories(dir.resolve("out"));
        Path diff = Files.copy(FIXTURE.resolve("pr.diff"), dir.resolve("pr.diff"));
        openUp(dir);

        Result r = docker("run", "--rm", "--network", "none", "--user", ARBITRARY_USER,
                mount(base, "/work/base"), mount(head, "/work/head"), mount(diff, "/work/pr.diff"), mount(out, "/out"),
                image(java), "--mode", "pull_request", "--head", "/work/head", "--base", "/work/base",
                "--diff", "/work/pr.diff", "--out", "/out", "--head-sha", HEAD_SHA, "--base-sha", BASE_SHA);

        assertThat(r.exit()).as(r.output()).isEqualTo(1);
        JsonNode report = JSON.readTree(out.resolve("report.json").toFile());
        assertThat(report.path("summary").path("gate").asText()).isEqualTo("FAILED");
        assertThat(report.path("toolsetVersion").asText()).isEqualTo(toolsetVersion);
        List<JsonNode> fresh = StreamSupport.stream(report.path("findings").spliterator(), false)
                .filter(f -> f.path("status").asText().equals("NEW")).toList();
        assertThat(fresh).hasSize(1);
        assertThat(fresh.getFirst().path("rule").asText()).contains("MethodName");
        assertThat(fresh.getFirst().path("file").asText()).isEqualTo("src/main/java/tiny/Calc.java");
        assertThat(fresh.getFirst().path("gating").asBoolean()).isTrue();
        assertThat(out.resolve("report.sarif")).isNotEmptyFile();
        assertThat(out.resolve("summary.md")).isNotEmptyFile();
    }

    // --- helpers ---

    private static String image(int java) {
        return "qg-runner-ci-it:" + java + "-" + toolsetVersion;
    }

    private static String gate(Path reportJson) throws IOException {
        return JSON.readTree(reportJson.toFile()).path("summary").path("gate").asText();
    }

    private static String mount(Path source, String target) {
        return "--mount=type=bind,source=" + source + ",target=" + target;
    }

    /**
     * A new directory per call: on a Linux host, files the container wrote as another uid in an earlier run may not
     * be deletable by the host user, so earlier directories are never reused.
     */
    private static Path fresh(String name) throws IOException {
        return Files.createDirectories(WORK.resolve(name + "-" + System.nanoTime()));
    }

    /**
     * Makes everything under {@code dir} readable and writable for every uid, because the container runs as uid
     * 1001 (or the image's 10001) while the host user owns the mount sources. No-op without POSIX permissions
     * (Windows, where Docker Desktop bind mounts are writable for any container uid).
     */
    private static void openUp(Path dir) throws IOException {
        if (!dir.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            return;
        }
        Set<PosixFilePermission> rwx = PosixFilePermissions.fromString("rwxrwxrwx");
        Set<PosixFilePermission> rw = PosixFilePermissions.fromString("rw-rw-rw-");
        try (Stream<Path> s = Files.walk(dir)) {
            for (Path p : s.toList()) {
                Files.setPosixFilePermissions(p, Files.isDirectory(p) ? rwx : rw);
            }
        }
    }

    private static Path copy(Path from, Path to) throws IOException {
        try (Stream<Path> s = Files.walk(from)) {
            for (Path p : s.toList()) {
                Path target = to.resolve(from.relativize(p).toString());
                if (Files.isDirectory(p)) {
                    Files.createDirectories(target);
                } else {
                    Files.copy(p, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
        return to;
    }

    private static String read(Path p) {
        try {
            return Files.exists(p) ? Files.readString(p) : "";
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String toolsetVersion() throws IOException {
        Properties p = new Properties();
        try (InputStream in = CiImageIT.class.getResourceAsStream("/toolset.properties")) {
            p.load(in);
        }
        return p.getProperty("toolset.version");
    }

    private static boolean dockerAvailable() {
        try {
            return exec(List.of("docker", "version", "--format", "{{.Server.Version}}"), Duration.ofSeconds(30), null)
                    .exit() == 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static Result docker(String... args) {
        List<String> cmd = new ArrayList<>();
        cmd.add("docker");
        cmd.addAll(List.of(args));
        return exec(cmd, Duration.ofMinutes(10), null);
    }

    /** Runs a command; stdout and stderr go to temporary files (or {@code log} for both) so pipes never block. */
    private static Result exec(List<String> cmd, Duration timeout, Path log) {
        try {
            Path stdout = log != null ? log : Files.createTempFile("ci-image-it", ".out");
            Path stderr = log != null ? log : Files.createTempFile("ci-image-it", ".err");
            ProcessBuilder pb = new ProcessBuilder(cmd).redirectOutput(stdout.toFile());
            if (log != null) {
                pb.redirectErrorStream(true);
            } else {
                pb.redirectError(stderr.toFile());
            }
            Process p = pb.start();
            if (!p.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                p.destroyForcibly();
                return new Result(-1, read(stdout), log != null ? "" : read(stderr) + "\n[timed out]");
            }
            Result r = new Result(p.exitValue(), read(stdout), log != null ? "" : read(stderr));
            if (log == null) {
                Files.deleteIfExists(stdout);
                Files.deleteIfExists(stderr);
            }
            return r;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private record Result(int exit, String stdout, String stderr) {
        String output() {
            return "exit " + exit + "\n--- stdout ---\n" + tail(stdout) + "\n--- stderr ---\n" + tail(stderr);
        }

        String tail() {
            return tail(stdout);
        }

        private static String tail(String s) {
            String[] lines = s.split("\n");
            return String.join("\n", Arrays.copyOfRange(lines, Math.max(0, lines.length - 60), lines.length));
        }
    }
}
