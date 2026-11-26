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
    private static final Path FULL_FIXTURE = Path.of("src/test/resources/fixtures/ci/full-maven").toAbsolutePath();
    private static final Path WORK =Path.of("target/ci-image-it").toAbsolutePath();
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

    /** The pinned slice 2 binaries are in the image at the pinned versions, root-owned, and the SBOM plugin is seeded. */
    @ParameterizedTest(name = "java {0}")
    @MethodSource("javaVersions")
    void slice2ToolsPresent(int java) throws IOException {
        Properties pins = toolsetProperties();
        Result versions = docker("run", "--rm", "--entrypoint", "sh", image(java), "-c",
                "gjf --version && osv-scanner --version && oasdiff --version");
        assertThat(versions.exit()).as(versions.output()).isZero();
        assertThat(versions.output()).contains("Version " + pins.getProperty("gjf"))
                .contains("osv-scanner version: " + pins.getProperty("osv"))
                .contains("oasdiff version " + pins.getProperty("oasdiff"));

        Result owner = docker("run", "--rm", "--entrypoint", "sh", image(java), "-c",
                "stat -c '%U %a %n' /usr/local/bin/gjf /usr/local/bin/osv-scanner /usr/local/bin/oasdiff"
                        + " /opt/qg-tools/google-java-format.jar");
        assertThat(owner.exit()).as(owner.output()).isZero();
        assertThat(owner.stdout().strip().lines()).hasSize(4).allSatisfy(line -> assertThat(line)
                .matches("root (755|644) .*"));

        Result plugin = docker("run", "--rm", "--entrypoint", "test", image(java), "-d",
                "/opt/qg-m2/org/cyclonedx/cyclonedx-maven-plugin/" + pins.getProperty("cyclonedx.plugin"));
        assertThat(plugin.exit()).as(plugin.output()).isZero();
    }

    /** gjf in the image runs with the image's own JRE: lists the unformatted file, exit 1, nothing on stderr. */
    @ParameterizedTest(name = "java {0}")
    @MethodSource("javaVersions")
    void gjfListsUnformattedFiles(int java) throws IOException {
        Path dir = fresh("gjf-" + java);
        Files.writeString(dir.resolve("Good.java"), "public class Good {\n    int x;\n}\n");
        Files.writeString(dir.resolve("Bad.java"), "public class  Bad{int x;}\n");
        openUp(dir);

        Result both = docker("run", "--rm", mount(dir, "/w"), "-w", "/w", "--entrypoint", "gjf", image(java),
                "--aosp", "--dry-run", "--set-exit-if-changed", "Good.java", "Bad.java");
        assertThat(both.exit()).as(both.output()).isEqualTo(1);
        assertThat(both.stdout().strip()).isEqualTo("Bad.java");
        assertThat(both.stderr()).isBlank();

        Result good = docker("run", "--rm", mount(dir, "/w"), "-w", "/w", "--entrypoint", "gjf", image(java),
                "--aosp", "--dry-run", "--set-exit-if-changed", "Good.java");
        assertThat(good.exit()).as(good.output()).isZero();
        assertThat(good.stdout()).isBlank();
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

    /** Formatting enabled: the unformatted file is one NotFormatted finding, the formatted one none, FORMATTING measured. */
    @ParameterizedTest(name = "java {0}")
    @MethodSource("javaVersions")
    void formattingFindingEndToEnd(int java) throws IOException {
        Path dir = fresh("formatting-" + java);
        Path head = copy(FIXTURE.resolve("head"), dir.resolve("head"));
        Path out = Files.createDirectories(dir.resolve("out"));
        Files.writeString(head.resolve(".quality.yml"), """
                quality:
                  java:
                    version: 21
                  checkstyle:
                    enabled: false
                  pmd:
                    enabled: false
                  spotbugs:
                    enabled: false
                  architecture:
                    enabled: false
                  formatting:
                    enabled: true
                    style: aosp
                """);
        // Calc.java as `gjf --aosp` prints it (the fixture's own copy is not formatted that way).
        Files.writeString(head.resolve("src/main/java/tiny/Calc.java"), """
                package tiny;

                /** CiImageIT fixture. */
                public final class Calc {

                    private Calc() {}

                    public static int twice(int x) {
                        return x * 2;
                    }

                    public static int Thrice(int x) {
                        return x * 3;
                    }
                }
                """);
        Files.writeString(head.resolve("src/main/java/tiny/Messy.java"),
                "package tiny;\npublic final class  Messy{private Messy(){}\n  static int one(){return 1;}}\n");
        openUp(dir);

        Result r = docker("run", "--rm", "--network", "none", mount(head, "/work/head"), mount(out, "/out"),
                image(java), "--mode", "push", "--head-sha", HEAD_SHA, "--head", "/work/head", "--out", "/out/report");
        assertThat(r.exit()).as(r.output()).isZero();

        JsonNode report = JSON.readTree(out.resolve("report/report.json").toFile());
        List<JsonNode> findings = StreamSupport.stream(report.path("findings").spliterator(), false).toList();
        assertThat(findings).as(report.toString()).hasSize(1);
        JsonNode f = findings.get(0);
        assertThat(f.path("rule").asText()).isEqualTo("NotFormatted");
        assertThat(f.path("category").asText()).isEqualTo("FORMATTING");
        assertThat(f.path("severity").asText()).isEqualTo("MINOR");
        assertThat(f.path("file").asText()).isEqualTo("src/main/java/tiny/Messy.java");
        assertThat(f.path("line").isNull()).isTrue();
        assertThat(f.path("autoFixable").asBoolean()).isTrue();
        assertThat(report.path("summary").path("scores").path("measured").toString()).contains("FORMATTING");
    }

    private static final String SPEC = """
            openapi: 3.0.3
            info:
              title: CiImageIT
              version: "1"
            paths:
              %s:
                get:
                  operationId: ping
                  responses:
                    "200":
                      description: ok
            """;

    private static final String SPEC_DIFF = """
            diff --git a/contracts/openapi.yaml b/contracts/openapi.yaml
            index 1111111..2222222 100644
            --- a/contracts/openapi.yaml
            +++ b/contracts/openapi.yaml
            @@ -6 +6 @@ paths:
            -  /ping:
            +  /pong:
            """;

    /** Contracts only (no other analyzer), config from the base. */
    private static final String CONTRACTS_ONLY = """
            quality:
              java:
                version: 21
              checkstyle:
                enabled: false
              pmd:
                enabled: false
              spotbugs:
                enabled: false
              architecture:
                enabled: false
              contracts:
                enabled: true
                openapi: contracts/openapi.yaml
            """;

    private Result contractRun(int java, Path dir, String baseSpec, String headSpec) throws IOException {
        Path base = copy(FIXTURE.resolve("base"), dir.resolve("base"));
        Path head = copy(FIXTURE.resolve("head"), dir.resolve("head"));
        Path out = Files.createDirectories(dir.resolve("out"));
        for (Path tree : List.of(base, head)) {
            Files.writeString(tree.resolve(".quality.yml"), CONTRACTS_ONLY);
        }
        if (baseSpec != null) {
            Files.createDirectories(base.resolve("contracts"));
            Files.writeString(base.resolve("contracts/openapi.yaml"), baseSpec);
        }
        if (headSpec != null) {
            Files.createDirectories(head.resolve("contracts"));
            Files.writeString(head.resolve("contracts/openapi.yaml"), headSpec);
        }
        Path diff = Files.writeString(dir.resolve("pr.diff"), SPEC_DIFF);
        openUp(dir);
        return docker("run", "--rm", "--network", "none", mount(base, "/work/base"), mount(head, "/work/head"),
                mount(diff, "/work/pr.diff"), mount(out, "/out"), image(java), "--mode", "pull_request",
                "--head", "/work/head", "--base", "/work/base", "--diff", "/work/pr.diff", "--out", "/out/report",
                "--head-sha", HEAD_SHA, "--base-sha", BASE_SHA);
    }

    /** A renamed path is an oasdiff ERR: one CRITICAL NEW CONTRACT finding on the spec, the gate FAILS. */
    @ParameterizedTest(name = "java {0}")
    @MethodSource("javaVersions")
    void contractBreakingChangeEndToEnd(int java) throws IOException {
        Path dir = fresh("contract-breaking-" + java);
        Result r = contractRun(java, dir, SPEC.formatted("/ping"), SPEC.formatted("/pong"));

        assertThat(r.exit()).as(r.output()).isEqualTo(1);
        JsonNode report = JSON.readTree(dir.resolve("out/report/report.json").toFile());
        assertThat(report.path("summary").path("gate").asText()).isEqualTo("FAILED");
        List<JsonNode> findings = StreamSupport.stream(report.path("findings").spliterator(), false).toList();
        assertThat(findings).as(report.toString()).hasSize(1);
        JsonNode f = findings.get(0);
        assertThat(f.path("category").asText()).isEqualTo("CONTRACT");
        assertThat(f.path("severity").asText()).isEqualTo("CRITICAL");
        assertThat(f.path("status").asText()).isEqualTo("NEW");
        assertThat(f.path("file").asText()).isEqualTo("contracts/openapi.yaml");
        assertThat(f.path("rule").asText()).isEqualTo("api-path-removed-without-deprecation");
        assertThat(report.path("summary").path("scores").path("measured").toString()).contains("CONTRACT");
    }

    /** A new spec has nothing to be compared with: skipped with a note, no finding, CONTRACT not measured. */
    @ParameterizedTest(name = "java {0}")
    @MethodSource("javaVersions")
    void contractNewSpecIsSkippedWithNote(int java) throws IOException {
        Path dir = fresh("contract-new-" + java);
        Result r = contractRun(java, dir, null, SPEC.formatted("/pong"));

        assertThat(r.exit()).as(r.output()).isZero();
        JsonNode report = JSON.readTree(dir.resolve("out/report/report.json").toFile());
        assertThat(report.path("summary").path("gate").asText()).isEqualTo("PASSED");
        assertThat(report.path("findings")).isEmpty();
        assertThat(report.path("summary").path("baseNote").asText()).contains("does not exist in the base");
        assertThat(report.path("summary").path("scores").path("measured").toString()).doesNotContain("CONTRACT");
    }

    /**
     * Dependencies enabled, fixture pinned to a known vulnerable version: osv-scanner reports it as DEPENDENCY findings
     * on the module's pom.xml. Needs the network (Maven Central and osv.dev); skipped when osv.dev is unreachable.
     */
    @ParameterizedTest(name = "java {0}")
    @MethodSource("javaVersions")
    void dependencyFindingEndToEnd(int java) throws IOException {
        assumeTrue(osvReachable(), "osv.dev not reachable; skipping the dependency analyzer test");
        Path dir = fresh("dependencies-" + java);
        Path head = copy(FIXTURE.resolve("head"), dir.resolve("head"));
        Path out = Files.createDirectories(dir.resolve("out"));
        Path pom = head.resolve("pom.xml");
        Files.writeString(pom, Files.readString(pom).replace("</project>", """
                  <dependencies>
                    <dependency>
                      <groupId>org.apache.logging.log4j</groupId>
                      <artifactId>log4j-core</artifactId>
                      <version>2.14.1</version>
                    </dependency>
                  </dependencies>
                </project>
                """));
        Files.writeString(head.resolve(".quality.yml"), """
                quality:
                  java:
                    version: 21
                  checkstyle:
                    enabled: false
                  pmd:
                    enabled: false
                  spotbugs:
                    enabled: false
                  architecture:
                    enabled: false
                  dependencies:
                    enabled: true
                """);
        openUp(dir);

        Result r = docker("run", "--rm", mount(head, "/work/head"), mount(out, "/out"), image(java), "--mode", "push",
                "--head-sha", HEAD_SHA, "--head", "/work/head", "--out", "/out/report");
        assertThat(r.exit()).as(r.output()).isZero();

        JsonNode report = JSON.readTree(out.resolve("report/report.json").toFile());
        List<JsonNode> findings = StreamSupport.stream(report.path("findings").spliterator(), false).toList();
        assertThat(findings).as(report.toString()).isNotEmpty().allSatisfy(f -> {
            assertThat(f.path("category").asText()).isEqualTo("DEPENDENCY");
            assertThat(f.path("file").asText()).isEqualTo("pom.xml");
            assertThat(f.path("line").isNull()).isTrue();
            assertThat(f.path("message").asText()).startsWith("org.apache.logging.log4j:log4j-")
                    .contains(":2.14.1 is affected by "); // log4j-core and its transitive log4j-api
        });
        assertThat(findings).extracting(f -> f.path("severity").asText()).contains("CRITICAL");
        assertThat(findings).extracting(f -> f.path("fingerprint").asText()).doesNotHaveDuplicates();
        assertThat(report.path("summary").path("scores").path("measured").toString()).contains("DEPENDENCY");
    }

    private static boolean osvReachable() {
        try {
            java.net.HttpURLConnection c = (java.net.HttpURLConnection) java.net.URI.create("https://api.osv.dev/")
                    .toURL().openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(5000);
            c.getResponseCode();
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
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

    /** Every report the four analyzers must write, relative to the module ({@code AnalyzerPort.reportGlobs}). */
    private static final List<String> FULL_REPORTS = List.of("target/checkstyle-result.xml", "target/pmd.xml",
            "target/spotbugsXml.xml", "target/surefire-reports/TEST-full.GreeterTest.xml");

    /**
     * All four analyzers enabled on a clean module (one main class, one JUnit test), base and head both analyzed: each
     * tool really writes its report in the built image (the "enabled analyzer without report fails" rule does not
     * break a clean module), and the analyzed repository's poisoned {@code .mvn/} is never read.
     */
    @ParameterizedTest(name = "java {0}")
    @MethodSource("javaVersions")
    void allFourAnalyzersWriteReports_onCleanModule(int java) throws IOException {
        Path dir = fresh("full-" + java);
        Path base = copy(FULL_FIXTURE, dir.resolve("base"));
        Path head = copy(FULL_FIXTURE, dir.resolve("head"));
        Path out = Files.createDirectories(dir.resolve("out"));
        Path m2 = Files.createDirectories(dir.resolve("m2"));
        Path diff = Files.writeString(dir.resolve("pr.diff"), ""); // identical trees
        openUp(dir);

        Result r = runFull(java, base, head, diff, out, m2);

        assertThat(r.exit()).as(r.output()).isZero();
        JsonNode report = JSON.readTree(out.resolve("report.json").toFile());
        assertThat(report.path("summary").path("gate").asText()).isEqualTo("PASSED");
        assertThat(report.path("errors")).as(report.toString()).isEmpty();
        assertThat(report.path("testFailures").asInt()).isZero();
        for (Path tree : List.of(base, head)) {
            for (String rel : FULL_REPORTS) {
                assertThat(tree.resolve(rel)).as("%s in %s", rel, tree).isNotEmptyFile();
            }
            assertThat(read(tree.resolve(FULL_REPORTS.get(3)))).contains("tests=\"1\"").contains("greets");
            assertThat(read(tree.resolve("target/spotbugsXml.xml"))).contains("full.Greeter");
            assertThat(read(tree.resolve("target/pmd.xml"))).contains("<pmd");
        }
    }

    /**
     * N1: reports committed under {@code target/} are discarded before Maven runs. The PR moves the build output
     * (variant 1) or skips surefire in the plugin configuration (variant 2), so the run itself writes no report there;
     * the committed clean fakes must not be parsed, and the analysis fails closed instead of passing.
     */
    @ParameterizedTest(name = "java {0}")
    @MethodSource("javaVersions")
    void committedFakeReports_discarded_failClosed(int java) throws IOException {
        Path dir = fresh("planted-" + java);
        Path m2 = Files.createDirectories(dir.resolve("m2"));
        Path diff = Files.writeString(dir.resolve("pr.diff"), "");

        Path base1 = copy(FULL_FIXTURE, dir.resolve("base1"));
        Path head1 = copy(FULL_FIXTURE, dir.resolve("head1"));
        plantFakeReports(base1);
        plantFakeReports(head1);
        addBuild(head1, "<directory>${project.basedir}/elsewhere</directory>");
        Path out1 = Files.createDirectories(dir.resolve("out1"));

        Path base2 = copy(FULL_FIXTURE, dir.resolve("base2"));
        Path head2 = copy(FULL_FIXTURE, dir.resolve("head2"));
        plantFakeReports(head2);
        addBuild(head2, "<plugins><plugin><artifactId>maven-surefire-plugin</artifactId>"
                + "<configuration><skip>true</skip></configuration></plugin></plugins>");
        Path out2 = Files.createDirectories(dir.resolve("out2"));
        openUp(dir);

        Result moved = runFull(java, base1, head1, diff, out1, m2);
        assertThat(moved.exit()).as(moved.output()).isEqualTo(2);
        JsonNode report1 = JSON.readTree(out1.resolve("report.json").toFile());
        assertThat(report1.path("summary").path("gate").asText()).isEqualTo("ERROR");
        assertThat(report1.path("errors").toString()).contains("no report");
        assertThat(head1.resolve("target")).doesNotExist(); // the committed fakes were deleted, not parsed
        assertThat(head1.resolve("elsewhere/checkstyle-result.xml")).isNotEmptyFile(); // the real run went there
        assertThat(base1.resolve("target/checkstyle-result.xml")).content().doesNotContain(FAKE_MARKER);

        Result skipped = runFull(java, base2, head2, diff, out2, m2);
        assertThat(skipped.exit()).as(skipped.output()).isEqualTo(2);
        JsonNode report2 = JSON.readTree(out2.resolve("report.json").toFile());
        assertThat(report2.path("summary").path("gate").asText()).isEqualTo("ERROR");
        assertThat(report2.path("errors").toString()).contains("archunit").contains("no report");
        assertThat(head2.resolve("target/surefire-reports")).doesNotExist();
        assertThat(head2.resolve("target/checkstyle-result.xml")).content().doesNotContain(FAKE_MARKER);
    }

    /**
     * The wrapper's {@code -XX:+DisableAttachMechanism} is in effect in the image: a same-uid {@code jcmd} (what PR
     * code could run) cannot attach to the running CLI. Positive control: re-enabled through QG_JAVA_OPTS, it can.
     */
    @ParameterizedTest(name = "java {0}")
    @MethodSource("javaVersions")
    void cliJvmRefusesAttach(int java) throws IOException {
        Path dir = fresh("attach-" + java);
        Path head = copy(FIXTURE.resolve("head"), dir.resolve("head"));
        Path out = Files.createDirectories(dir.resolve("out"));
        openUp(dir);
        // $! is the CLI JVM itself (the wrapper execs java). Attach only once the JVM is up (3 s), while Maven runs.
        String probe = "quality-gate --mode push --head-sha " + HEAD_SHA + " --head /work/head --out /out/%1$s"
                + " > /out/%1$s.log 2>&1 & pid=$!; sleep 3;"
                + " tr '\\0' ' ' < /proc/$pid/cmdline > /out/%1$s.cmdline;"
                + " jcmd $pid VM.version > /out/%1$s.jcmd 2>&1; echo $? > /out/%1$s.jcmdrc; wait $pid";

        Result off = docker("run", "--rm", "--network", "none", mount(head, "/work/head"), mount(out, "/out"),
                "--entrypoint", "bash", image(java), "-c", probe.formatted("off"));
        assertThat(off.exit()).as(read(out.resolve("off.log"))).isZero();
        assertThat(read(out.resolve("off.cmdline"))).contains("-XX:+DisableAttachMechanism", "quarkus-run.jar");
        assertThat(read(out.resolve("off.jcmdrc")).strip()).as(read(out.resolve("off.jcmd"))).isNotEqualTo("0");
        assertThat(read(out.resolve("off.jcmd"))).doesNotContain("JDK 25");

        Result on = docker("run", "--rm", "--network", "none", mount(head, "/work/head"), mount(out, "/out"),
                "-e", "QG_JAVA_OPTS=-XX:-DisableAttachMechanism", "--entrypoint", "bash", image(java), "-c",
                probe.formatted("on"));
        assertThat(on.exit()).as(read(out.resolve("on.log"))).isZero();
        assertThat(read(out.resolve("on.jcmdrc")).strip()).as(read(out.resolve("on.jcmd"))).isEqualTo("0");
        assertThat(read(out.resolve("on.jcmd"))).contains("JDK 25");
    }

    private static final String FAKE_MARKER = "qg-committed-fake";

    /** Clean, parseable fake reports for all four analyzers, committed under {@code target/}. */
    private static void plantFakeReports(Path tree) throws IOException {
        Path target = Files.createDirectories(tree.resolve("target/surefire-reports"));
        Files.writeString(tree.resolve(FULL_REPORTS.get(0)),
                "<checkstyle version=\"14.4.0\"><!--" + FAKE_MARKER + "--></checkstyle>");
        Files.writeString(tree.resolve(FULL_REPORTS.get(1)), "<pmd version=\"7.29.0\"><!--" + FAKE_MARKER + "--></pmd>");
        Files.writeString(tree.resolve(FULL_REPORTS.get(2)),
                "<BugCollection version=\"4.10.5\"><!--" + FAKE_MARKER + "--></BugCollection>");
        Files.writeString(target.resolve("TEST-full.GreeterTest.xml"), "<testsuite name=\"full.GreeterTest\" tests=\"1\""
                + " failures=\"0\" errors=\"0\"><!--" + FAKE_MARKER + "--><testcase name=\"greets\""
                + " classname=\"full.GreeterTest\"/></testsuite>");
    }

    private static void addBuild(Path tree, String buildContent) throws IOException {
        Path pom = tree.resolve("pom.xml");
        Files.writeString(pom, read(pom).replace("</project>", "  <build>" + buildContent + "</build>\n</project>"));
    }

    /**
     * pull_request run of the full fixture. Not {@code --network none}: JUnit and the surefire JUnit Platform provider
     * are not in the image's seed repository and are resolved into the mounted QG_M2_REPO (as the workflow's cache).
     */
    private static Result runFull(int java, Path base, Path head, Path diff, Path out, Path m2) {
        return docker("run", "--rm", "--user", ARBITRARY_USER, mount(base, "/work/base"), mount(head, "/work/head"),
                mount(diff, "/work/pr.diff"), mount(out, "/out"), mount(m2, "/cache/m2"), "-e", "QG_M2_REPO=/cache/m2",
                image(java), "--mode", "pull_request", "--head", "/work/head", "--base", "/work/base",
                "--diff", "/work/pr.diff", "--out", "/out", "--head-sha", HEAD_SHA, "--base-sha", BASE_SHA);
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
        return toolsetProperties().getProperty("toolset.version");
    }

    private static Properties toolsetProperties() throws IOException {
        Properties p = new Properties();
        try (InputStream in = CiImageIT.class.getResourceAsStream("/toolset.properties")) {
            p.load(in);
        }
        return p;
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
