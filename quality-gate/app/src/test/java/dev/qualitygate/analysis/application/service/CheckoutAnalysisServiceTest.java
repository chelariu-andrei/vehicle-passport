package dev.qualitygate.analysis.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.analysis.application.port.out.FingerprintPort;
import dev.qualitygate.analysis.application.port.out.MavenRunnerPort;
import dev.qualitygate.analysis.infrastructure.adapter.archunit.ArchUnitAdapter;
import dev.qualitygate.analysis.infrastructure.adapter.checkstyle.CheckstyleAdapter;
import dev.qualitygate.analysis.infrastructure.adapter.spotbugs.SpotbugsAdapter;
import dev.qualitygate.finding.domain.service.Fingerprinter;
import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.CheckoutAnalysis;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.Severity;
import dev.qualitygate.shared.kernel.SpotbugsConfig;
import dev.qualitygate.shared.kernel.ToolConfig;
import dev.qualitygate.shared.kernel.Toolset;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CheckoutAnalysisServiceTest {

    private static final Path FIXTURES = Path.of("src/test/resources/fixtures");
    private static final String PURGE = "server/src/main/java/com/vehiclepassport/server/account/application/"
            + "service/AccountPurgeService.java";
    private static final Toolset TOOLSET = new Toolset("1", Map.of(
            "checkstyle.plugin", "3.6.0", "checkstyle.engine", "14.4.0",
            "pmd.plugin", "3.28.0", "pmd.engine", "7.29.0",
            "spotbugs.plugin", "4.10.5.0", "spotbugs.engine", "4.10.5", "findsecbugs", "1.14.0"));
    private static final Fingerprinter FINGERPRINTER = new Fingerprinter();
    private static final FingerprintPort FINGERPRINTS = FINGERPRINTER::fingerprints;

    @TempDir
    Path tmp;

    private static QualityConfig cfg(boolean architecture) {
        return cfg(architecture, "server");
    }

    private static QualityConfig cfg(boolean architecture, String... modules) {
        return new QualityConfig(25, List.of(modules), Severity.MAJOR, false,
                new ToolConfig(true, "preset:default"), new ToolConfig(false, "preset:default"),
                new SpotbugsConfig(false, false, "medium"), architecture, List.of(), "", "hash");
    }

    private static CheckoutAnalysisService service(FakeRunner runner, Duration timeout) {
        return new CheckoutAnalysisService(List.of(new CheckstyleAdapter(), new ArchUnitAdapter()), () -> runner,
                () -> TOOLSET, FINGERPRINTS, timeout);
    }

    private static CheckoutAnalysisService service(FakeRunner runner) {
        return service(runner, Duration.ofMinutes(20));
    }

    private Path checkout(String name, String fixtureDir) throws IOException {
        Path target = tmp.resolve(name);
        copyTree(FIXTURES.resolve("ci").resolve(fixtureDir), target);
        return target;
    }

    @Test
    void findingsAreRepoRelative_andFingerprintedFromCheckoutLines() throws IOException {
        Path head = checkout("a", "head");

        CheckoutAnalysis result = service(FakeRunner.ok()).analyze(head, cfg(false));

        assertThat(result.buildSucceeded()).isTrue();
        assertThat(result.error()).isNull();
        assertThat(result.findings()).hasSize(27);
        Finding purge = byFile(result, PURGE);
        assertThat(purge.raw().file()).isEqualTo(PURGE);
        assertThat(purge.raw().line()).isEqualTo(35);
        assertThat(purge.fingerprint()).hasSize(64);
        assertThat(purge.snippetStartLine()).isEqualTo(32);
        assertThat(purge.snippet()).hasSize(7);
        assertThat(purge.snippet().get(3)).isEqualTo("        } catch (RuntimeException e) {");
        assertThat(purge.status()).isEqualTo(BaselineStatus.EXISTING);
        assertThat(purge.inDiff()).isFalse();
        assertThat(purge.gating()).isFalse();
        assertThat(result.findings()).allSatisfy(f -> assertThat(f.raw().file()).doesNotContain("\\")
                .doesNotStartWith("/"));
        assertThat(result.kloc()).isEqualTo(1.0);
    }

    @Test
    void fileMissingFromCheckout_findingKept_withoutSnippet() throws IOException {
        Path head = checkout("a", "head");

        CheckoutAnalysis result = service(FakeRunner.ok()).analyze(head, cfg(false));

        Finding missing = result.findings().stream()
                .filter(f -> f.raw().file().endsWith("FuelEntry.java")).findFirst().orElseThrow();
        assertThat(missing.snippet()).isEmpty();
        assertThat(missing.fingerprint()).hasSize(64);
    }

    @Test
    void sameContentInTwoCheckoutDirs_sameFingerprints() throws IOException {
        Path a = checkout("a", "head");
        Path b = checkout("b", "head");

        List<String> fa = fingerprints(service(FakeRunner.ok()).analyze(a, cfg(false)));
        List<String> fb = fingerprints(service(FakeRunner.ok()).analyze(b, cfg(false)));

        assertThat(fa).hasSize(27).isEqualTo(fb).doesNotHaveDuplicates();
    }

    @Test
    void changedFlaggedLine_changesOnlyThatFingerprint() throws IOException {
        CheckoutAnalysis head = service(FakeRunner.ok()).analyze(checkout("a", "head"), cfg(false));
        CheckoutAnalysis base = service(FakeRunner.ok()).analyze(checkout("b", "base"), cfg(false));

        List<String> different = new ArrayList<>(fingerprints(head));
        different.removeAll(fingerprints(base));
        assertThat(different).containsExactly(byFile(head, PURGE).fingerprint());
    }

    @Test
    void crlfCheckout_sameFingerprintsAsLf() throws IOException {
        Path lf = checkout("a", "head");
        Path crlf = checkout("b", "head");
        try (Stream<Path> files = Files.walk(crlf)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                String text = Files.readString(f).replace("\r\n", "\n").replace("\n", "\r\n");
                Files.writeString(f, text);
            }
        }

        assertThat(fingerprints(service(FakeRunner.ok()).analyze(crlf, cfg(false))))
                .isEqualTo(fingerprints(service(FakeRunner.ok()).analyze(lf, cfg(false))));
    }

    @Test
    void runsMavenPerModule_withGeneratedSettings_andConfiguredTimeout() throws IOException {
        Path head = checkout("a", "head");
        FakeRunner runner = FakeRunner.ok();

        service(runner, Duration.ofMinutes(7)).analyze(head, cfg(false));

        assertThat(runner.calls).hasSize(1);
        assertThat(runner.workdirs.get(0)).isEqualTo(head);
        assertThat(runner.timeouts.get(0)).isEqualTo(Duration.ofMinutes(7));
        List<String> argv = runner.calls.get(0);
        assertThat(argv).doesNotContain("mvn").contains("-f", "server/pom.xml");
        assertThat(argv.get(argv.indexOf("-s") + 1)).endsWith("/.qg/settings.xml");
        String settings = Files.readString(head.resolve(".qg/settings.xml"));
        assertThat(settings).contains("qg.plugin.checkstyle.coordinates");
    }

    @Test
    void compileFailure_buildFailedWithLogTail() throws IOException {
        Path head = checkout("a", "head");
        FakeRunner runner = FakeRunner.failing(new MavenRunnerPort.MavenResult(1, false, "COMPILATION ERROR", "full"));

        CheckoutAnalysis result = service(runner).analyze(head, cfg(false));

        assertThat(result.buildSucceeded()).isFalse();
        assertThat(result.error()).contains("server").contains("1");
        assertThat(result.logTail()).isEqualTo("COMPILATION ERROR");
        assertThat(result.findings()).isEmpty();
    }

    @Test
    void timeout_buildFailed() throws IOException {
        Path head = checkout("a", "head");
        FakeRunner runner = FakeRunner.failing(new MavenRunnerPort.MavenResult(-1, true, "last lines", "full"));

        CheckoutAnalysis result = service(runner, Duration.ofMinutes(20)).analyze(head, cfg(false));

        assertThat(result.buildSucceeded()).isFalse();
        assertThat(result.error()).containsIgnoringCase("timed out").contains("20");
        assertThat(result.logTail()).isEqualTo("last lines");
    }

    @Test
    void timeoutEvenWithReports_buildFailed() throws IOException {
        Path head = checkout("a", "head");
        FakeRunner runner = FakeRunner.withReports(new MavenRunnerPort.MavenResult(-1, true, "t", "f"));

        assertThat(service(runner).analyze(head, cfg(false)).buildSucceeded()).isFalse();
    }

    @Test
    void nonZeroExitButReportsPresent_buildSucceeded() throws IOException {
        Path head = checkout("a", "head");
        FakeRunner runner = FakeRunner.withReports(new MavenRunnerPort.MavenResult(1, false, "tests failed", "f"));

        CheckoutAnalysis result = service(runner).analyze(head, cfg(false));

        assertThat(result.buildSucceeded()).isTrue();
        assertThat(result.findings()).hasSize(27);
    }

    @Test
    void malformedReport_buildFailed() throws IOException {
        Path head = checkout("a", "head");
        FakeRunner runner = FakeRunner.ok();
        runner.corruptReports = true;

        CheckoutAnalysis result = service(runner).analyze(head, cfg(false));

        assertThat(result.buildSucceeded()).isFalse();
        assertThat(result.error()).contains("checkstyle");
    }

    @Test
    void architectureReports_countedAsFindingsAndTestFailures() throws IOException {
        Path head = checkout("a", "head");

        CheckoutAnalysis result = service(FakeRunner.ok()).analyze(head, cfg(true));

        assertThat(result.findings()).anyMatch(f -> f.raw().tool().equals("archunit"));
        assertThat(result.testFailures()).isEqualTo(new ArchUnitAdapter().countTestFailures(
                List.of(FIXTURES.resolve("surefire-ArchitectureTest.xml"))));
    }

    @Test
    void klocCountsNonBlankMainLinesOnly() throws IOException {
        Path head = checkout("a", "head");
        Path big = head.resolve("server/src/main/java/Big.java");
        Files.writeString(big, "int x;\n\n  \n".repeat(2500));

        CheckoutAnalysis result = service(FakeRunner.ok()).analyze(head, cfg(false));

        // 3 fixture files x 55 non-blank lines + 2500 in Big.java; src/test is ignored
        assertThat(result.kloc()).isEqualTo((165 + 2500) / 1000.0);
    }

    @Test
    void doesNotModifyTrackedFiles() throws IOException {
        Path head = checkout("a", "head");
        Map<String, String> before = snapshot(head);

        service(FakeRunner.ok()).analyze(head, cfg(false));

        Map<String, String> after = snapshot(head);
        before.forEach((path, content) -> assertThat(after).containsEntry(path, content));
        after.keySet().stream().filter(p -> !before.containsKey(p))
                .forEach(p -> assertThat(p).matches("^(\\.qg/.*|server/target/.*)$"));
        assertThat(after.keySet().stream().filter(p -> p.startsWith(".qg/"))).containsExactly(".qg/settings.xml");
    }

    @Test
    void moduleSymlinkOutsideCheckout_rejected() throws IOException {
        Path head = checkout("a", "head");
        Path outside = tmp.resolve("outside");
        Files.createDirectories(outside.resolve("src/main/java"));
        Files.writeString(outside.resolve("src/main/java/Secret.java"), "int secret;\n");
        deleteTree(head.resolve("server"));
        try {
            Files.createSymbolicLink(head.resolve("server"), outside);
        } catch (IOException | UnsupportedOperationException | SecurityException e) {
            Assumptions.abort("symbolic links are not available: " + e);
        }
        FakeRunner runner = FakeRunner.ok();

        CheckoutAnalysis result = service(runner).analyze(head, cfg(false));

        assertThat(result.buildSucceeded()).isFalse();
        assertThat(result.error()).isEqualTo("module escapes checkout: server");
        assertThat(result.findings()).isEmpty();
        assertThat(runner.calls).isEmpty();
    }

    @Test
    void hugeSourceFile_skippedNotLoaded() throws IOException {
        Path head = checkout("a", "head");
        Path huge = head.resolve("server/src/main/java/Huge.java");
        try (RandomAccessFile f = new RandomAccessFile(huge.toFile(), "rw")) {
            f.setLength(6L * 1024 * 1024);
        }
        Files.writeString(head.resolve("server/src/main/java/Big.java"), "int x;\n".repeat(2000));

        CheckoutAnalysis result = service(FakeRunner.ok()).analyze(head, cfg(false));

        assertThat(result.buildSucceeded()).isTrue();
        assertThat(result.kloc()).isEqualTo((165 + 2000) / 1000.0);
    }

    @Test
    void twoModules_findingsAggregated_testFailuresSummed() throws IOException {
        Path head = checkout("a", "head");
        Files.createDirectories(head.resolve("other/src/main/java"));
        Files.writeString(head.resolve("other/src/main/java/O.java"), "int o;\n".repeat(1500));
        FakeRunner runner = FakeRunner.ok();
        runner.extraTestFailures = 2;

        CheckoutAnalysis result = service(runner).analyze(head, cfg(true, "server", "other"));

        assertThat(runner.calls).hasSize(2);
        assertThat(result.buildSucceeded()).isTrue();
        assertThat(result.findings().stream().filter(f -> f.raw().tool().equals("checkstyle"))).hasSize(54);
        assertThat(result.testFailures()).isEqualTo(4);
        assertThat(result.kloc()).isEqualTo((165 + 1500) / 1000.0);
        assertThat(fingerprints(result)).doesNotHaveDuplicates();
    }

    @Test
    void secondModuleFails_wholeAnalysisFailed_noPartialFindings() throws IOException {
        Path head = checkout("a", "head");
        Files.createDirectories(head.resolve("other"));
        FakeRunner runner = FakeRunner.ok();
        runner.failModule = "other";

        CheckoutAnalysis result = service(runner).analyze(head, cfg(false, "server", "other"));

        assertThat(result.buildSucceeded()).isFalse();
        assertThat(result.error()).contains("other");
        assertThat(result.findings()).isEmpty();
        assertThat(result.logTail()).isEqualTo("BUILD FAILURE");
    }

    @Test
    void enabledAnalyzerWithoutReport_failed_notSilentlyPassed() throws IOException {
        // e.g. the PR's pom skips Checkstyle, or the plugin crashed: no analysis must never look like a clean one
        Path head = checkout("a", "head");
        FakeRunner runner = FakeRunner.ok();
        runner.omit = Set.of("checkstyle");

        CheckoutAnalysis result = service(runner).analyze(head, cfg(true));

        assertThat(result.buildSucceeded()).isFalse();
        assertThat(result.error()).contains("checkstyle").contains("no report").contains("server");
        assertThat(result.findings()).isEmpty();
        assertThat(result.logTail()).isEqualTo("BUILD SUCCESS");
    }

    @Test
    void archunitWithoutSurefireReports_butTestSourcesPresent_failed() throws IOException {
        Path head = checkout("a", "head"); // has server/src/test/java
        FakeRunner runner = FakeRunner.ok();
        runner.omit = Set.of("surefire");

        CheckoutAnalysis result = service(runner).analyze(head, cfg(true));

        assertThat(result.buildSucceeded()).isFalse();
        assertThat(result.error()).contains("archunit").contains("no report");
    }

    @Test
    void archunitWithoutSurefireReports_moduleHasNoTestSources_exempt() throws IOException {
        Path head = checkout("a", "head");
        deleteTree(head.resolve("server/src/test"));
        FakeRunner runner = FakeRunner.ok();
        runner.omit = Set.of("surefire");

        CheckoutAnalysis result = service(runner).analyze(head, cfg(true));

        assertThat(result.buildSucceeded()).isTrue();
        assertThat(result.findings()).hasSize(27).noneMatch(f -> f.raw().tool().equals("archunit"));
    }

    @Test
    void spotbugsWithoutReport_moduleHasSources_failed() throws IOException {
        Path head = checkout("a", "head");
        FakeRunner runner = FakeRunner.ok(); // writes no spotbugsXml.xml

        CheckoutAnalysis result = serviceWithSpotbugs(runner).analyze(head, spotbugsCfg("server"));

        assertThat(result.buildSucceeded()).isFalse();
        assertThat(result.error()).contains("spotbugs").contains("no report");
    }

    @Test
    void committedReports_discardedBeforeMaven_runWritingNoReports_failed() throws IOException {
        // A PR commits clean reports and moves <build><directory> (or skips the plugin in its <configuration>):
        // Maven writes nothing under target/, and the committed reports must never be parsed.
        Path head = checkout("a", "head");
        Path target = head.resolve("server/target");
        plantCleanReports(target);
        FakeRunner runner = FakeRunner.failing(new MavenRunnerPort.MavenResult(0, false, "BUILD SUCCESS", "full"));

        CheckoutAnalysis result = service(runner).analyze(head, cfg(true));

        assertThat(result.buildSucceeded()).isFalse();
        assertThat(result.error()).contains("checkstyle").contains("no report").contains("server");
        assertThat(result.findings()).isEmpty();
        assertThat(runner.targetPresentAtRun).containsExactly(false);
        assertThat(target).doesNotExist();
    }

    @Test
    void committedTargets_removedBeforeEveryModuleRun() throws IOException {
        Path head = checkout("a", "head");
        Files.createDirectories(head.resolve("other/src/main/java"));
        Files.writeString(head.resolve("other/src/main/java/O.java"), "int o;\n");
        plantCleanReports(head.resolve("server/target"));
        plantCleanReports(head.resolve("other/target"));
        FakeRunner runner = FakeRunner.ok();

        CheckoutAnalysis result = service(runner).analyze(head, cfg(true, "server", "other"));

        assertThat(result.buildSucceeded()).isTrue();
        assertThat(runner.targetPresentAtRun).containsExactly(false, false);
        assertThat(result.findings().stream().filter(f -> f.raw().tool().equals("checkstyle"))).hasSize(54);
    }

    @Test
    void targetSymlinkOutOfModule_linkRemoved_outsideFilesUntouched() throws IOException {
        Path head = checkout("a", "head");
        Path outside = Files.createDirectories(tmp.resolve("outside-target"));
        plantCleanReports(outside);
        Path target = head.resolve("server/target");
        try {
            Files.createSymbolicLink(target, outside);
        } catch (IOException | UnsupportedOperationException | SecurityException e) {
            Assumptions.abort("symbolic links are not available: " + e);
        }
        FakeRunner runner = FakeRunner.failing(new MavenRunnerPort.MavenResult(0, false, "BUILD SUCCESS", "full"));

        CheckoutAnalysis result = service(runner).analyze(head, cfg(true));

        assertThat(result.buildSucceeded()).isFalse();
        assertThat(result.error()).contains("no report");
        assertThat(Files.exists(target, java.nio.file.LinkOption.NOFOLLOW_LINKS)).isFalse();
        assertThat(outside.resolve("checkstyle-result.xml")).exists();
        assertThat(outside.resolve("surefire-reports/TEST-Clean.xml")).exists();
    }

    @Test
    void symlinkInsideTarget_removedWithoutFollowing() throws IOException {
        Path head = checkout("a", "head");
        Path outside = Files.createDirectories(tmp.resolve("outside-reports"));
        Files.writeString(outside.resolve("TEST-Clean.xml"), CLEAN_SUREFIRE);
        Files.writeString(outside.resolve("keep.txt"), "victim");
        Path target = Files.createDirectories(head.resolve("server/target"));
        try {
            Files.createSymbolicLink(target.resolve("surefire-reports"), outside);
            Files.createSymbolicLink(target.resolve("checkstyle-result.xml"), outside.resolve("keep.txt"));
        } catch (IOException | UnsupportedOperationException | SecurityException e) {
            Assumptions.abort("symbolic links are not available: " + e);
        }
        FakeRunner runner = FakeRunner.ok();

        CheckoutAnalysis result = service(runner).analyze(head, cfg(true));

        assertThat(result.buildSucceeded()).isTrue();
        assertThat(runner.targetPresentAtRun).containsExactly(false);
        assertThat(outside.resolve("TEST-Clean.xml")).hasContent(CLEAN_SUREFIRE);
        assertThat(outside.resolve("keep.txt")).hasContent("victim");
    }

    @Test
    void windowsJunctionAtTarget_removedWithoutFollowing() throws IOException, InterruptedException {
        Assumptions.assumeTrue(System.getProperty("os.name", "").startsWith("Windows"), "junctions are Windows-only");
        Path head = checkout("a", "head");
        Path outside = Files.createDirectories(tmp.resolve("junction-target"));
        plantCleanReports(outside);
        Path target = head.resolve("server/target");
        Process mklink = new ProcessBuilder("cmd", "/c", "mklink", "/J", target.toString(), outside.toString())
                .redirectErrorStream(true).start();
        mklink.getInputStream().readAllBytes();
        Assumptions.assumeTrue(mklink.waitFor() == 0 && Files.isDirectory(target), "mklink /J failed");
        FakeRunner runner = FakeRunner.failing(new MavenRunnerPort.MavenResult(0, false, "BUILD SUCCESS", "full"));

        CheckoutAnalysis result = service(runner).analyze(head, cfg(true));

        assertThat(result.buildSucceeded()).isFalse();
        assertThat(result.error()).contains("no report");
        assertThat(Files.exists(target, java.nio.file.LinkOption.NOFOLLOW_LINKS)).isFalse();
        assertThat(outside.resolve("checkstyle-result.xml")).exists();
        assertThat(outside.resolve("surefire-reports/TEST-Clean.xml")).exists();
    }

    @Test
    void committedTargetUndeletable_failedWithoutRunningMaven() throws IOException {
        Path head = checkout("a", "head");
        Path target = head.resolve("server/target");
        plantCleanReports(target);
        Path report = target.resolve("checkstyle-result.xml");
        Runnable restore = makeUndeletable(target, report);
        try {
            Assumptions.assumeTrue(!deletable(target, report), "the file system lets this user delete it anyway");
            FakeRunner runner = FakeRunner.ok();

            CheckoutAnalysis result = service(runner).analyze(head, cfg(true));

            assertThat(result.buildSucceeded()).isFalse();
            assertThat(result.error()).contains("Cannot remove").contains("server/target");
            assertThat(result.findings()).isEmpty();
            assertThat(runner.calls).isEmpty();
        } finally {
            restore.run();
        }
    }

    private static final String CLEAN_CHECKSTYLE = "<checkstyle version=\"14.4.0\"></checkstyle>";
    private static final String CLEAN_SUREFIRE = "<testsuite name=\"Clean\" tests=\"1\" failures=\"0\" errors=\"0\">"
            + "<testcase name=\"ok\" classname=\"Clean\"/></testsuite>";

    private static void plantCleanReports(Path target) throws IOException {
        Files.createDirectories(target.resolve("surefire-reports"));
        Files.writeString(target.resolve("checkstyle-result.xml"), CLEAN_CHECKSTYLE);
        Files.writeString(target.resolve("surefire-reports/TEST-Clean.xml"), CLEAN_SUREFIRE);
    }

    /** Read-only DOS attribute on Windows, a non-writable parent directory on POSIX; returns the undo. */
    private static Runnable makeUndeletable(Path dir, Path file) throws IOException {
        if (dir.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Set<java.nio.file.attribute.PosixFilePermission> before = Files.getPosixFilePermissions(dir);
            Files.setPosixFilePermissions(dir, java.nio.file.attribute.PosixFilePermissions.fromString("r-xr-xr-x"));
            return () -> {
                try {
                    Files.setPosixFilePermissions(dir, before);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            };
        }
        Files.setAttribute(file, "dos:readonly", true);
        return () -> {
            try {
                Files.setAttribute(file, "dos:readonly", false);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        };
    }

    /** Probes with a sibling file whether deleting in {@code dir} is really refused (e.g. not when running as root). */
    private static boolean deletable(Path dir, Path file) {
        if (!dir.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            return false; // a read-only file cannot be deleted on Windows
        }
        return Files.isWritable(dir);
    }

    @Test
    void spotbugsWithoutReport_compiledClassesPresent_failed() throws IOException {
        Path head = checkout("a", "head");
        Files.createDirectories(head.resolve("other"));
        FakeRunner runner = FakeRunner.ok();
        runner.classesInModule = "other"; // the build compiles classes, SpotBugs should have read them
        runner.omit = Set.of("checkstyle", "surefire");

        // no Java sources in "other" (Checkstyle and surefire are exempt there), but classes SpotBugs should have read
        CheckoutAnalysis result = serviceWithSpotbugs(runner).analyze(head, spotbugsCfg("other"));

        assertThat(result.buildSucceeded()).isFalse();
        assertThat(result.error()).contains("spotbugs").contains("no report").contains("other");
    }

    @Test
    void moduleWithoutJavaSourcesOrClasses_noReportsNeeded() throws IOException {
        Path head = checkout("a", "head");
        Files.createDirectories(head.resolve("other/src/main/resources"));
        Files.writeString(head.resolve("other/src/main/resources/app.properties"), "a=b\n");
        FakeRunner runner = FakeRunner.ok();
        runner.omitInModule = "other"; // a module with nothing to analyze writes no reports at all

        CheckoutAnalysis result = serviceWithSpotbugs(runner).analyze(head, spotbugsCfg("other"));

        assertThat(result.buildSucceeded()).isTrue();
        assertThat(result.findings()).isEmpty();
    }

    private static QualityConfig spotbugsCfg(String... modules) {
        return new QualityConfig(25, List.of(modules), Severity.MAJOR, false,
                new ToolConfig(true, "preset:default"), new ToolConfig(false, "preset:default"),
                new SpotbugsConfig(true, false, "medium"), true, List.of(), "", "hash");
    }

    private static CheckoutAnalysisService serviceWithSpotbugs(FakeRunner runner) {
        return new CheckoutAnalysisService(List.of(new CheckstyleAdapter(), new ArchUnitAdapter(),
                new SpotbugsAdapter()), () -> runner, () -> TOOLSET, FINGERPRINTS, Duration.ofMinutes(20));
    }

    @Test
    void snippet_atFileStart() throws IOException {
        Finding f = singleFinding(5, 1);

        assertThat(f.snippetStartLine()).isEqualTo(1);
        assertThat(f.snippet()).containsExactly("l1", "l2", "l3", "l4");
    }

    @Test
    void snippet_atFileEnd() throws IOException {
        Finding f = singleFinding(10, 10);

        assertThat(f.snippetStartLine()).isEqualTo(7);
        assertThat(f.snippet()).containsExactly("l7", "l8", "l9", "l10");
    }

    @Test
    void snippet_fileShorterThanSeven() throws IOException {
        Finding f = singleFinding(3, 2);

        assertThat(f.snippetStartLine()).isEqualTo(1);
        assertThat(f.snippet()).containsExactly("l1", "l2", "l3");
    }

    private static QualityConfig repoRefs(String checkstyleRef, String pmdRef) {
        return new QualityConfig(25, List.of("server"), Severity.MAJOR, false,
                new ToolConfig(true, checkstyleRef), new ToolConfig(true, pmdRef),
                new SpotbugsConfig(false, false, "medium"), false, List.of(), "", "hash");
    }

    private static Path argPath(List<String> argv, String prefix) {
        return Path.of(argv.stream().filter(a -> a.startsWith(prefix)).findFirst().orElseThrow()
                .substring(prefix.length()));
    }

    private static Path pmdRulesetsFromSettings(Path checkout) throws IOException {
        String settings = Files.readString(checkout.resolve(".qg/settings.xml"));
        String open = "<qg.plugin.pmd.config.rulesets>";
        int from = settings.indexOf(open) + open.length();
        return Path.of(settings.substring(from, settings.indexOf("</qg.plugin.pmd.config.rulesets>")));
    }

    @Test
    void configRoot_referencedRuleFilesComeFromConfigRoot_notFromAnalyzedCheckout() throws IOException {
        Path head = checkout("head", "head");
        Path base = checkout("base", "base");
        Files.createDirectories(base.resolve("config"));
        Files.writeString(base.resolve("config/checkstyle.xml"), "<module name=\"BASE-CHECKSTYLE\"/>");
        Files.writeString(base.resolve("config/pmd.xml"), "<ruleset name=\"BASE-PMD\"/>");
        Files.createDirectories(head.resolve("config"));
        Files.writeString(head.resolve("config/checkstyle.xml"), ""); // the PR empties its own rules
        Files.writeString(head.resolve("config/pmd.xml"), "");
        FakeRunner runner = FakeRunner.ok();

        CheckoutAnalysis result = service(runner).analyze(head, repoRefs("config/checkstyle.xml", "config/pmd.xml"),
                base);

        assertThat(result.buildSucceeded()).isTrue();
        Path checkstyle = argPath(runner.calls.get(0), "-Dcheckstyle.config.location=");
        assertThat(Files.readString(checkstyle)).isEqualTo("<module name=\"BASE-CHECKSTYLE\"/>");
        assertThat(checkstyle.normalize()).isNotEqualTo(head.resolve("config/checkstyle.xml").toAbsolutePath().normalize());
        Path pmd = pmdRulesetsFromSettings(head);
        assertThat(Files.readString(pmd)).isEqualTo("<ruleset name=\"BASE-PMD\"/>");
        assertThat(Files.readString(head.resolve("config/checkstyle.xml"))).isEmpty(); // tracked file untouched
    }

    @Test
    void configRoot_presetsUnchanged() throws IOException {
        Path head = checkout("head", "head");
        Path base = checkout("base", "base");
        FakeRunner runner = FakeRunner.ok();

        service(runner).analyze(head, repoRefs("preset:default", "preset:default"), base);

        assertThat(runner.calls.get(0)).contains("-Dcheckstyle.config.location=/qg/presets/default/checkstyle.xml");
    }

    @Test
    void configRoot_missingReferencedFile_failsReadably_withoutRunningMaven() throws IOException {
        Path head = checkout("head", "head");
        Path base = checkout("base", "base");
        Files.createDirectories(head.resolve("config"));
        Files.writeString(head.resolve("config/checkstyle.xml"), "<module/>"); // present only in head
        FakeRunner runner = FakeRunner.ok();

        CheckoutAnalysis result = service(runner).analyze(head, repoRefs("config/checkstyle.xml", "preset:default"),
                base);

        assertThat(result.buildSucceeded()).isFalse();
        assertThat(result.error()).isEqualTo(
                "checkstyle.config: file not found in the effective configuration: config/checkstyle.xml");
        assertThat(runner.calls).isEmpty();
    }

    @Test
    void configRoot_refEscapingConfigRoot_rejected() throws IOException {
        Path head = checkout("head", "head");
        Path base = checkout("base", "base");
        Files.writeString(tmp.resolve("outside.xml"), "<module/>");
        FakeRunner runner = FakeRunner.ok();

        CheckoutAnalysis result = service(runner).analyze(head, repoRefs("preset:default", "../outside.xml"), base);

        assertThat(result.buildSucceeded()).isFalse();
        assertThat(result.error()).isEqualTo("pmd.rulesets: path escapes the configuration root: ../outside.xml");
        assertThat(runner.calls).isEmpty();
    }

    @Test
    void configRoot_symlinkOutOfConfigRoot_rejected() throws IOException {
        Path head = checkout("head", "head");
        Path base = checkout("base", "base");
        Path secret = tmp.resolve("secret.xml");
        Files.writeString(secret, "<module/>");
        Files.createDirectories(base.resolve("config"));
        try {
            Files.createSymbolicLink(base.resolve("config/checkstyle.xml"), secret);
        } catch (IOException | UnsupportedOperationException | SecurityException e) {
            Assumptions.abort("symbolic links are not available: " + e);
        }
        FakeRunner runner = FakeRunner.ok();

        CheckoutAnalysis result = service(runner).analyze(head, repoRefs("config/checkstyle.xml", "preset:default"),
                base);

        assertThat(result.buildSucceeded()).isFalse();
        assertThat(result.error()).contains("escapes the configuration root");
        assertThat(runner.calls).isEmpty();
    }

    @Test
    void configRoot_committedSymlinkAtStagingDir_notFollowed() throws IOException {
        Path head = checkout("head", "head");
        Path base = checkout("base", "base");
        Files.createDirectories(base.resolve("config"));
        Files.writeString(base.resolve("config/checkstyle.xml"), "<module name=\"BASE\"/>");
        Path outside = Files.createDirectories(tmp.resolve("victim"));
        Files.createDirectories(head.resolve(".qg"));
        try {
            Files.createSymbolicLink(head.resolve(".qg/effective"), outside);
        } catch (IOException | UnsupportedOperationException | SecurityException e) {
            Assumptions.abort("symbolic links are not available: " + e);
        }
        FakeRunner runner = FakeRunner.ok();

        CheckoutAnalysis result = service(runner).analyze(head, repoRefs("config/checkstyle.xml", "preset:default"),
                base);

        assertThat(result.buildSucceeded()).isTrue();
        try (Stream<Path> s = Files.list(outside)) {
            assertThat(s).isEmpty();
        }
        assertThat(Files.isSymbolicLink(head.resolve(".qg/effective"))).isFalse();
    }

    @Test
    void configRoot_hugeReferencedFile_rejected() throws IOException {
        Path head = checkout("head", "head");
        Path base = checkout("base", "base");
        Files.createDirectories(base.resolve("config"));
        try (RandomAccessFile f = new RandomAccessFile(base.resolve("config/checkstyle.xml").toFile(), "rw")) {
            f.setLength(6L * 1024 * 1024);
        }

        CheckoutAnalysis result = service(FakeRunner.ok()).analyze(head,
                repoRefs("config/checkstyle.xml", "preset:default"), base);

        assertThat(result.buildSucceeded()).isFalse();
        assertThat(result.error()).contains("checkstyle.config").contains("larger than");
    }

    /** One checkstyle error at {@code line} of a {@code lines}-line file. */
    private Finding singleFinding(int lines, int line) throws IOException {
        Path head = tmp.resolve("snip" + lines + "_" + line);
        Path src = head.resolve("server/src/main/java/A.java");
        Files.createDirectories(src.getParent());
        StringBuilder text = new StringBuilder();
        for (int i = 1; i <= lines; i++) {
            text.append('l').append(i).append('\n');
        }
        Files.writeString(src, text.toString());
        FakeRunner runner = FakeRunner.ok();
        runner.checkstyleXml = "<checkstyle version=\"14.4.0\"><file name=\"%ROOT%/server/src/main/java/A.java\">"
                + "<error line=\"" + line + "\" message=\"m\" severity=\"warning\" source=\"a.b.XCheck\"/>"
                + "</file></checkstyle>";

        CheckoutAnalysis result = service(runner).analyze(head, cfg(false));

        assertThat(result.findings()).hasSize(1);
        return result.findings().get(0);
    }

    private static void deleteTree(Path dir) throws IOException {
        try (Stream<Path> files = Files.walk(dir)) {
            for (Path p : files.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.delete(p);
            }
        }
    }

    private static Finding byFile(CheckoutAnalysis result, String file) {
        return result.findings().stream().filter(f -> file.equals(f.raw().file())).findFirst().orElseThrow();
    }

    private static List<String> fingerprints(CheckoutAnalysis result) {
        return result.findings().stream().map(Finding::fingerprint).toList();
    }

    private static Map<String, String> snapshot(Path root) throws IOException {
        Map<String, String> out = new TreeMap<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path f : files.filter(Files::isRegularFile).toList()) {
                out.put(root.relativize(f).toString().replace('\\', '/'), Files.readString(f));
            }
        }
        return out;
    }

    private static void copyTree(Path from, Path to) throws IOException {
        try (Stream<Path> files = Files.walk(from)) {
            for (Path f : files.toList()) {
                Path dest = to.resolve(from.relativize(f).toString());
                if (Files.isDirectory(f)) {
                    Files.createDirectories(dest);
                } else {
                    Files.createDirectories(dest.getParent());
                    Files.copy(f, dest, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    /** Stands in for mvn: drops the report fixtures where the plugins would write them, with absolute paths. */
    private static final class FakeRunner implements MavenRunnerPort {
        final List<List<String>> calls = new ArrayList<>();
        final List<Path> workdirs = new ArrayList<>();
        final List<Duration> timeouts = new ArrayList<>();
        private final MavenResult result;
        private final boolean writeReports;
        boolean corruptReports;
        String failModule;
        String checkstyleXml;
        int extraTestFailures;
        /** Reports not written: "checkstyle" and/or "surefire". */
        Set<String> omit = Set.of();
        /** Module in which no report at all is written. */
        String omitInModule;
        /** Module in whose target/classes the run writes a class file. */
        String classesInModule;
        /** Per call: whether {@code <module>/target} existed when Maven started. */
        final List<Boolean> targetPresentAtRun = new ArrayList<>();

        private FakeRunner(MavenResult result, boolean writeReports) {
            this.result = result;
            this.writeReports = writeReports;
        }

        static FakeRunner ok() {
            return new FakeRunner(new MavenResult(0, false, "BUILD SUCCESS", "full"), true);
        }

        static FakeRunner failing(MavenResult result) {
            return new FakeRunner(result, false);
        }

        static FakeRunner withReports(MavenResult result) {
            return new FakeRunner(result, true);
        }

        @Override
        public MavenResult run(Path workdir, List<String> argv, Duration timeout) {
            calls.add(argv);
            workdirs.add(workdir);
            timeouts.add(timeout);
            String pom = argv.get(argv.indexOf("-f") + 1);
            String module = pom.equals("pom.xml") ? "." : pom.substring(0, pom.length() - "/pom.xml".length());
            targetPresentAtRun.add(Files.exists(workdir.resolve(module).resolve("target"),
                    java.nio.file.LinkOption.NOFOLLOW_LINKS));
            if (module.equals(classesInModule)) {
                try {
                    Path classes = Files.createDirectories(workdir.resolve(module).resolve("target/classes/x"));
                    Files.write(classes.resolve("A.class"), new byte[] {(byte) 0xCA, (byte) 0xFE});
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
            if (module.equals(failModule)) {
                return new MavenResult(1, false, "BUILD FAILURE", "full");
            }
            if (writeReports && !module.equals(omitInModule)) {
                try {
                    writeReports(workdir, module);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
            return result;
        }

        private void writeReports(Path workdir, String module) throws IOException {
            Path target = workdir.resolve(module).resolve("target");
            Files.createDirectories(target.resolve("surefire-reports"));
            Path checkstyle = target.resolve("checkstyle-result.xml");
            if (omit.contains("checkstyle")) {
                // nothing
            } else if (corruptReports) {
                Files.writeString(checkstyle, "<checkstyle", StandardCharsets.UTF_8);
            } else {
                String root = workdir.toAbsolutePath().normalize().toString().replace('\\', '/');
                String template = checkstyleXml != null ? checkstyleXml
                        : Files.readString(FIXTURES.resolve("checkstyle-result.xml"));
                // the report names files by the absolute path of the checkout, as Maven would
                Files.writeString(checkstyle, template.replace("/workspaces/run-1", root).replace("%ROOT%", root));
            }
            if (omit.contains("surefire")) {
                return;
            }
            Files.copy(FIXTURES.resolve("surefire-ArchitectureTest.xml"),
                    target.resolve("surefire-reports/TEST-ArchitectureTest.xml"));
            if (extraTestFailures > 0) {
                StringBuilder xml = new StringBuilder("<testsuite name=\"Extra\">");
                for (int i = 0; i < extraTestFailures; i++) {
                    xml.append("<testcase name=\"t").append(i).append("\" classname=\"X\">")
                            .append("<failure message=\"boom\"/></testcase>");
                }
                Files.writeString(target.resolve("surefire-reports/TEST-Extra.xml"), xml + "</testsuite>");
            }
        }
    }
}
