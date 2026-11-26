package dev.qualitygate.ci.application.service;

import static dev.qualitygate.ci.application.service.CiFakes.BASE;
import static dev.qualitygate.ci.application.service.CiFakes.DIFF_A_LINE_2;
import static dev.qualitygate.ci.application.service.CiFakes.HEAD;
import static dev.qualitygate.ci.application.service.CiFakes.config;
import static dev.qualitygate.ci.application.service.CiFakes.finding;
import static dev.qualitygate.ci.application.service.CiFakes.fingerprinted;
import static dev.qualitygate.ci.application.service.CiFakes.ok;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import dev.qualitygate.ci.application.port.in.CiArgs;
import dev.qualitygate.ci.application.port.in.ExitCode;
import dev.qualitygate.ci.application.port.out.CheckoutFilesPort;
import dev.qualitygate.ci.application.service.CiFakes.AnalyzeCall;
import dev.qualitygate.ci.application.service.CiFakes.FakeAnalysis;
import dev.qualitygate.ci.application.service.CiFakes.FakeConfig;
import dev.qualitygate.ci.application.service.CiFakes.FakeFiles;
import dev.qualitygate.ci.application.service.CiFakes.RecordingOutput;
import dev.qualitygate.ci.application.service.CiFakes.TestError;
import dev.qualitygate.ci.domain.model.CiGateReport;
import dev.qualitygate.ci.infrastructure.feature.ConfigFeatureAdapter;
import dev.qualitygate.config.application.service.ConfigService;
import dev.qualitygate.config.infrastructure.yaml.YamlConfigParser;
import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.CheckoutAnalysis;
import dev.qualitygate.shared.kernel.ConfigResult;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateResult;
import dev.qualitygate.shared.kernel.PairAnalysis;
import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.Severity;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CiGateServiceTest {

    private final FakeConfig config = new FakeConfig().both(config("h1"));
    private final FakeAnalysis analysis = new FakeAnalysis();
    private final FakeFiles files = new FakeFiles().diff(DIFF_A_LINE_2);
    private final RecordingOutput output = new RecordingOutput();
    private final List<String> stderr = new ArrayList<>();

    private CiGateService service() {
        return new CiGateService(config, analysis, CiFakes.realEvaluation(), files, output, stderr::add);
    }

    private static void assertNoStackTrace(CiGateReport report) {
        assertThat(report.errors()).isNotEmpty().allSatisfy(e -> {
            assertThat(e).doesNotContain("\tat ").doesNotContain("at dev.qualitygate").doesNotContain("Caused by");
        });
    }

    @Test
    void newMajorCheckstyleInDiff_failed_exit1() {
        analysis.put(BASE, ok()).put(HEAD, ok(finding("n", Category.CODE_STYLE, Severity.MAJOR, "server/A.java", 2)));

        ExitCode exit = service().run(CiFakes.pr());

        assertThat(exit).isEqualTo(ExitCode.FAILED);
        assertThat(exit.code()).isEqualTo(1);
        CiGateReport r = output.only();
        assertThat(r.summary().gate()).isEqualTo(GateResult.FAILED);
        assertThat(r.summary().headSha()).isEqualTo("headsha");
        assertThat(r.summary().baseSha()).isEqualTo("basesha");
        assertThat(r.findings()).singleElement().satisfies(f -> {
            assertThat(f.status()).isEqualTo(BaselineStatus.NEW);
            assertThat(f.inDiff()).isTrue();
            assertThat(f.gating()).isTrue();
        });
        assertThat(r.toolsetVersion()).isEqualTo("7");
        assertThat(r.errors()).isEmpty();
    }

    @Test
    void newCodeStyleOutsideDiff_passes() {
        analysis.put(BASE, ok())
                .put(HEAD, ok(finding("n", Category.CODE_STYLE, Severity.BLOCKER, "server/A.java", 50)));

        assertThat(service().run(CiFakes.pr())).isEqualTo(ExitCode.PASSED);

        assertThat(output.only().findings()).singleElement().satisfies(f -> {
            assertThat(f.status()).isEqualTo(BaselineStatus.NEW);
            assertThat(f.inDiff()).isFalse();
            assertThat(f.gating()).isFalse();
        });
    }

    @Test
    void newArchUnitOutsideDiff_fails() {
        analysis.put(BASE, ok())
                .put(HEAD, ok(finding("n", Category.ARCHITECTURE, Severity.MAJOR, "server/Other.java", 50)));

        assertThat(service().run(CiFakes.pr())).isEqualTo(ExitCode.FAILED);
        assertThat(output.only().findings()).singleElement().satisfies(f -> {
            assertThat(f.inDiff()).isFalse();
            assertThat(f.gating()).isTrue();
        });
    }

    /** A CONTRACT finding as the pair analysis returns it: fingerprinted, EXISTING, not in diff, not gating. */
    private static Finding contract(String fingerprint, Severity severity) {
        return finding(fingerprint, Category.CONTRACT, severity, "contracts/openapi.yaml", 1);
    }

    private static PairAnalysis compared(List<String> notes, Finding... findings) {
        return new PairAnalysis(true, null, List.of(findings), notes, Set.of(Category.CONTRACT));
    }

    @Test
    void pairFindingsGateAndAppearAsNew() {
        analysis.put(BASE, ok()).put(HEAD, ok());
        analysis.pair = compared(List.of(), contract("breaking", Severity.CRITICAL));

        ExitCode exit = service().run(CiFakes.pr());

        assertThat(exit).isEqualTo(ExitCode.FAILED);
        CiGateReport r = output.only();
        assertThat(r.summary().gate()).isEqualTo(GateResult.FAILED);
        assertThat(r.findings()).singleElement().satisfies(f -> {
            assertThat(f.raw().category()).isEqualTo(Category.CONTRACT);
            assertThat(f.status()).isEqualTo(BaselineStatus.NEW);
            assertThat(f.gating()).as("CONTRACT gates even though the spec is not in the diff").isTrue();
        });
        assertThat(r.summary().scores().measured()).contains(Category.CONTRACT);
        assertThat(analysis.pairCalls).singleElement().satisfies(c -> {
            assertThat(c.base()).isEqualTo(BASE);
            assertThat(c.head()).isEqualTo(HEAD);
        });
    }

    @Test
    void minorPairFindingBelowFailOnPasses() {
        analysis.put(BASE, ok()).put(HEAD, ok());
        analysis.pair = compared(List.of(), contract("warn", Severity.MINOR));

        assertThat(service().run(CiFakes.pr())).isEqualTo(ExitCode.PASSED);
        assertThat(output.only().findings()).singleElement()
                .satisfies(f -> assertThat(f.status()).isEqualTo(BaselineStatus.NEW));
    }

    @Test
    void pairFindingsJoinTheAnalysisFindings() {
        analysis.put(BASE, ok(finding("old", Category.CODE_STYLE, Severity.MAJOR, "server/A.java", 50)))
                .put(HEAD, ok(finding("old", Category.CODE_STYLE, Severity.MAJOR, "server/A.java", 50)));
        analysis.pair = compared(List.of(), contract("breaking", Severity.CRITICAL));

        service().run(CiFakes.pr());

        assertThat(output.only().findings()).extracting(Finding::fingerprint, Finding::status)
                .containsExactlyInAnyOrder(tuple("old", BaselineStatus.EXISTING),
                        tuple("breaking", BaselineStatus.NEW));
    }

    @Test
    void pairComparesTheTreesBeforeTheHeadBuildCanTouchThem() {
        analysis.put(BASE, ok()).put(HEAD, ok());

        service().run(CiFakes.pr());

        assertThat(analysis.order).containsExactly("analyze:" + BASE, "pair", "analyze:" + HEAD);
    }

    @Test
    void noBaselineSkipsPairAnalyzers() {
        analysis.put(BASE, CheckoutAnalysis.failed("base broke", ""))
                .put(HEAD, ok(finding("n", Category.SECURITY, Severity.BLOCKER, "server/A.java", 2)));
        analysis.pair = compared(List.of(), contract("breaking", Severity.CRITICAL));

        ExitCode exit = service().run(CiFakes.pr());

        assertThat(exit).isEqualTo(ExitCode.NO_BASELINE);
        assertThat(analysis.pairCalls).isEmpty();
        assertThat(output.only().findings()).extracting(f -> f.raw().category()).doesNotContain(Category.CONTRACT);
        assertThat(output.only().summary().scores().measured()).doesNotContain(Category.CONTRACT);
    }

    @Test
    void pushModeSkipsPairAnalyzers() {
        analysis.put(HEAD, ok());
        analysis.pair = compared(List.of(), contract("breaking", Severity.CRITICAL));

        assertThat(service().run(CiFakes.push())).isEqualTo(ExitCode.PASSED);

        assertThat(analysis.pairCalls).isEmpty();
        assertThat(output.only().findings()).isEmpty();
    }

    @Test
    void skippedComparisonIsANoteAndMeasuresNothing() {
        analysis.put(BASE, ok()).put(HEAD, ok());
        analysis.pair = new PairAnalysis(true, null, List.of(), List.of("contract check skipped: spec is new"),
                Set.of());

        assertThat(service().run(CiFakes.pr())).isEqualTo(ExitCode.PASSED);

        CiGateReport r = output.only();
        assertThat(r.summary().baseNote()).contains("basesha").contains("contract check skipped: spec is new");
        assertThat(r.summary().scores().measured()).doesNotContain(Category.CONTRACT);
        assertThat(r.errors()).isEmpty();
    }

    @Test
    void failedPairAnalysisIsAnErrorNotAPass() {
        analysis.put(BASE, ok()).put(HEAD, ok());
        analysis.pair = PairAnalysis.failed("oasdiff exited with code 102: bad spec");

        ExitCode exit = service().run(CiFakes.pr());

        assertThat(exit).isEqualTo(ExitCode.ERROR);
        CiGateReport r = output.only();
        assertThat(r.summary().gate()).isEqualTo(GateResult.ERROR);
        assertThat(r.errors()).singleElement().asString().contains("contract analysis failed").contains("code 102");
        assertNoStackTrace(r);
    }

    @Test
    void headBuildFailureWinsOverPairFailure() {
        analysis.put(BASE, ok()).put(HEAD, CheckoutAnalysis.failed("head broke", "TAIL"));
        analysis.pair = PairAnalysis.failed("pair broke");

        service().run(CiFakes.pr());

        assertThat(output.only().errors()).anySatisfy(e -> assertThat(e).contains("head broke"));
    }

    private static final String RENAME_DIFF = """
            diff --git a/server/Old.java b/server/New.java
            similarity index 100%
            rename from server/Old.java
            rename to server/New.java
            """;

    @Test
    void renamedFile_existingFindingStaysExisting() {
        List<String> content = List.of("class X {", "  int  bad ;", "}");
        Finding inBase = fingerprinted("server/Old.java", 2, content);
        Finding inHead = fingerprinted("server/New.java", 2, content);
        assertThat(inBase.fingerprint()).isNotEqualTo(inHead.fingerprint()); // the path is part of the identity
        analysis.put(BASE, ok(inBase)).put(HEAD, ok(inHead));
        files.diff(RENAME_DIFF).file(BASE, "server/Old.java", content).file(HEAD, "server/New.java", content);

        assertThat(service().run(CiFakes.pr())).isEqualTo(ExitCode.PASSED);

        CiGateReport r = output.only();
        assertThat(r.findings()).singleElement().satisfies(f -> {
            assertThat(f.status()).isEqualTo(BaselineStatus.EXISTING);
            assertThat(f.fingerprint()).isEqualTo(inHead.fingerprint());
        });
        assertThat(r.fixed()).isEmpty();
    }

    @Test
    void renamedFile_fingerprintUsesBaseContentAtOldPath() {
        List<String> baseContent = List.of("class X {", "  int old ;", "}");
        List<String> headContent = List.of("class X {", "  int changed ;", "}");
        Finding inBase = fingerprinted("server/Old.java", 2, baseContent);
        Finding inHead = fingerprinted("server/New.java", 2, headContent);
        analysis.put(BASE, ok(inBase)).put(HEAD, ok(inHead));
        files.diff(RENAME_DIFF).file(BASE, "server/Old.java", baseContent).file(HEAD, "server/New.java", headContent);

        service().run(CiFakes.pr());

        CiGateReport r = output.only();
        assertThat(r.findings()).singleElement().extracting(Finding::status).isEqualTo(BaselineStatus.NEW);
        assertThat(r.fixed()).singleElement().satisfies(f -> {
            assertThat(f.raw().file()).isEqualTo("server/New.java");
            assertThat(f.fingerprint()).isNotEqualTo(inBase.fingerprint());
        });
    }

    @Test
    void renamedFile_baseContentReadBeforeHeadAnalysis() {
        // /work/base is writable by the head's Maven run: every base read must happen before the head is analyzed
        List<String> content = List.of("class X {", "  int  bad ;", "}");
        analysis.put(BASE, ok(fingerprinted("server/Old.java", 2, content)))
                .put(HEAD, ok(fingerprinted("server/New.java", 2, content)));
        files.diff(RENAME_DIFF).file(BASE, "server/Old.java", content);
        List<String> reads = new ArrayList<>();
        CheckoutFilesPort recording = new CheckoutFilesPort() {
            @Override
            public List<String> lines(Path checkout, String file) {
                reads.add(checkout + "|" + file + " after " + analysis.calls.stream()
                        .map(c -> c.checkout().getFileName().toString()).toList());
                return files.lines(checkout, file);
            }

            @Override
            public String readDiff(Path file) {
                return files.readDiff(file);
            }
        };

        assertThat(new CiGateService(config, analysis, CiFakes.realEvaluation(), recording, output, stderr::add)
                .run(CiFakes.pr())).isEqualTo(ExitCode.PASSED);

        assertThat(reads).containsExactly(BASE + "|server/Old.java after [base]");
        assertThat(output.only().findings()).singleElement().extracting(Finding::status)
                .isEqualTo(BaselineStatus.EXISTING);
    }

    @Test
    void baseBuildFails_noBaseline_exit3_headFindingsListedAsExisting() {
        analysis.put(BASE, CheckoutAnalysis.failed("Maven exited with code 1 in module server", "BASE TAIL"))
                .put(HEAD, ok(finding("n", Category.SECURITY, Severity.BLOCKER, "server/A.java", 2)));

        ExitCode exit = service().run(CiFakes.pr());

        assertThat(exit).isEqualTo(ExitCode.NO_BASELINE);
        assertThat(exit.code()).isEqualTo(3);
        CiGateReport r = output.only();
        assertThat(r.summary().gate()).isEqualTo(GateResult.NO_BASELINE);
        assertThat(r.summary().baseNote()).contains("basesha").contains("Maven exited with code 1");
        assertThat(r.findings()).singleElement().satisfies(f -> {
            assertThat(f.status()).isEqualTo(BaselineStatus.EXISTING);
            assertThat(f.gating()).isFalse();
        });
        assertThat(analysis.calls).extracting(AnalyzeCall::checkout).containsExactly(BASE, HEAD);
    }

    @Test
    void baseAndHeadBuildFail_error() {
        analysis.put(BASE, CheckoutAnalysis.failed("base broke", "BASE TAIL"))
                .put(HEAD, CheckoutAnalysis.failed("head broke", "HEAD TAIL"));

        assertThat(service().run(CiFakes.pr())).isEqualTo(ExitCode.ERROR);
        assertThat(output.only().errors()).anySatisfy(e -> assertThat(e).contains("head broke"));
    }

    @Test
    void headBuildFails_error_exit2_withLogTail() {
        analysis.put(BASE, ok())
                .put(HEAD, CheckoutAnalysis.failed("Maven exited with code 1 in module server and produced no reports",
                        "[ERROR] COMPILATION ERROR : A.java:[3,1] ';' expected"));

        ExitCode exit = service().run(CiFakes.pr());

        assertThat(exit).isEqualTo(ExitCode.ERROR);
        assertThat(exit.code()).isEqualTo(2);
        CiGateReport r = output.only();
        assertThat(r.summary().gate()).isEqualTo(GateResult.ERROR);
        assertThat(r.errors()).anySatisfy(e -> assertThat(e).contains("Maven exited with code 1"));
        assertThat(r.errors()).anySatisfy(e -> assertThat(e).contains("COMPILATION ERROR : A.java:[3,1]"));
        assertThat(r.findings()).isEmpty();
    }

    @Test
    void baseConfigInvalid_error_listsProblems_noStackTrace(@TempDir Path base) throws IOException {
        Files.createDirectories(base.resolve("server"));
        Files.writeString(base.resolve("server/pom.xml"), "<project/>");
        Files.writeString(base.resolve(".quality.yml"), """
                quality:
                  java:
                    modules: [server]
                  checkstyle:
                    config: config/missing-checkstyle.xml
                """);
        CiArgs args = new CiArgs(HEAD, Optional.of(base), base, CiArgs.Mode.PULL_REQUEST, CiFakes.OUT,
                Optional.of(CiFakes.DIFF), false, false, false, "h", "b");
        CiGateService svc = new CiGateService(new ConfigFeatureAdapter(new ConfigService(new YamlConfigParser())),
                analysis, CiFakes.realEvaluation(), files, output);

        ExitCode exit = svc.run(args);

        assertThat(exit).isEqualTo(ExitCode.ERROR);
        CiGateReport r = output.only();
        assertThat(r.summary().gate()).isEqualTo(GateResult.ERROR);
        assertThat(r.errors()).anySatisfy(e ->
                assertThat(e).contains("checkstyle.config: file not found: config/missing-checkstyle.xml"));
        assertNoStackTrace(r);
        assertThat(analysis.calls).isEmpty();
    }

    @Test
    void headConfigDisablesCheckstyle_baseConfigUsed_andConfigChangedNoted() {
        QualityConfig baseCfg = config("base-hash", true, false);
        QualityConfig headCfg = config("head-hash", false, false);
        config.put(BASE, new ConfigResult.Ok(baseCfg)).put(HEAD, new ConfigResult.Ok(headCfg));
        analysis.put(BASE, ok()).put(HEAD, ok(finding("n", Category.CODE_STYLE, Severity.MAJOR, "server/A.java", 2)));

        assertThat(service().run(CiFakes.pr())).isEqualTo(ExitCode.FAILED);

        assertThat(analysis.calls).hasSize(2).allSatisfy(c -> assertThat(c.cfg()).isSameAs(baseCfg));
        assertThat(output.only().configChangedInPr()).isTrue();
    }

    @Test
    void headConfigUnchanged_configChangedFalse() {
        analysis.put(BASE, ok()).put(HEAD, ok());

        service().run(CiFakes.pr());

        assertThat(output.only().configChangedInPr()).isFalse();
    }

    @Test
    void headConfigInvalid_countsAsChanged_baseConfigStillUsed() {
        config.put(HEAD, new ConfigResult.Invalid(List.of("invalid YAML: x")));
        analysis.put(BASE, ok()).put(HEAD, ok());

        assertThat(service().run(CiFakes.pr())).isEqualTo(ExitCode.PASSED);
        assertThat(output.only().configChangedInPr()).isTrue();
    }

    @Test
    void forkWithoutAllowForks_skippedFork_exit4() {
        ExitCode exit = service().run(CiFakes.pr(true));

        assertThat(exit).isEqualTo(ExitCode.SKIPPED_FORK);
        assertThat(exit.code()).isEqualTo(4);
        assertThat(output.only().summary().gate()).isEqualTo(GateResult.SKIPPED_FORK);
        assertThat(analysis.calls).isEmpty();
    }

    @Test
    void forkWithAllowForks_runs() {
        config.both(config("h1", true, true));
        analysis.put(BASE, ok()).put(HEAD, ok(finding("n", Category.CODE_STYLE, Severity.MAJOR, "server/A.java", 2)));

        assertThat(service().run(CiFakes.pr(true))).isEqualTo(ExitCode.FAILED);
        assertThat(analysis.calls).hasSize(2);
    }

    @Test
    void pushMode_neverFails_exit0_noGatingFlags() {
        analysis.put(HEAD, ok(finding("a", Category.ARCHITECTURE, Severity.BLOCKER, "server/A.java", 2),
                finding("s", Category.CODE_STYLE, Severity.BLOCKER, "server/A.java", 3)));

        ExitCode exit = service().run(CiFakes.push());

        assertThat(exit).isEqualTo(ExitCode.PASSED);
        assertThat(exit.code()).isZero();
        CiGateReport r = output.only();
        assertThat(r.summary().gate()).isEqualTo(GateResult.PASSED);
        assertThat(r.findings()).hasSize(2).allSatisfy(f -> {
            assertThat(f.gating()).isFalse();
            assertThat(f.inDiff()).isFalse();
        });
        assertThat(r.configChangedInPr()).isFalse();
        assertThat(analysis.calls).extracting(AnalyzeCall::checkout).containsExactly(HEAD);
    }

    @Test
    void pullRequestWithoutBase_error() {
        CiArgs noBase = new CiArgs(HEAD, Optional.empty(), HEAD, CiArgs.Mode.PULL_REQUEST, CiFakes.OUT,
                Optional.of(CiFakes.DIFF), false, false, false, "h", "");

        assertThat(service().run(noBase)).isEqualTo(ExitCode.ERROR);

        CiGateReport r = output.only();
        assertThat(r.errors()).anySatisfy(e -> assertThat(e).contains("--base"));
        assertThat(analysis.calls).isEmpty();
    }

    @Test
    void pullRequestWithoutDiff_error() {
        CiArgs noDiff = new CiArgs(HEAD, Optional.of(BASE), BASE, CiArgs.Mode.PULL_REQUEST, CiFakes.OUT,
                Optional.empty(), false, false, false, "h", "b");

        assertThat(service().run(noDiff)).isEqualTo(ExitCode.ERROR);
        assertThat(output.only().errors()).anySatisfy(e -> assertThat(e).contains("--diff"));
        assertThat(analysis.calls).isEmpty();
    }

    @Test
    void unexpectedException_errorReport_readableMessage_noStackTrace() {
        analysis.failWith = new IllegalStateException("disk on fire");

        assertThat(service().run(CiFakes.pr())).isEqualTo(ExitCode.ERROR);

        CiGateReport r = output.only();
        assertThat(r.summary().gate()).isEqualTo(GateResult.ERROR);
        assertThat(r.errors()).anySatisfy(e -> assertThat(e).contains("disk on fire"));
        assertNoStackTrace(r);
    }

    @Test
    void bootstrapFlag_passesThroughToReport() {
        analysis.put(BASE, ok()).put(HEAD, ok());
        CiArgs a = CiFakes.pr();
        CiArgs bootstrap = new CiArgs(a.head(), a.base(), a.configFrom(), a.mode(), a.out(), a.diff(), a.fork(), true,
                a.githubAnnotations(), a.headSha(), a.baseSha());

        assertThat(service().run(bootstrap)).isEqualTo(ExitCode.PASSED);
        assertThat(output.only().bootstrap()).isTrue();
    }

    @Test
    void writeCalledOnEveryOutcome() {
        List<Consumer<CiGateServiceTest>> scenarios = List.of(
                t -> t.analysis.put(BASE, ok()).put(HEAD, ok()),
                t -> t.analysis.put(BASE, ok()).put(HEAD,
                        ok(finding("n", Category.CODE_STYLE, Severity.MAJOR, "server/A.java", 2))),
                t -> t.analysis.put(BASE, CheckoutAnalysis.failed("x", "")).put(HEAD, ok()),
                t -> t.analysis.put(BASE, ok()).put(HEAD, CheckoutAnalysis.failed("x", "")),
                t -> t.config.put(BASE, new ConfigResult.Invalid(List.of("bad"))),
                t -> t.analysis.failWith = new RuntimeException("boom"),
                t -> t.config.results.clear(), // the config port itself throws
                t -> t.files.texts.clear()); // the diff cannot be read
        List<ExitCode> expected = List.of(ExitCode.PASSED, ExitCode.FAILED, ExitCode.NO_BASELINE, ExitCode.ERROR,
                ExitCode.ERROR, ExitCode.ERROR, ExitCode.ERROR, ExitCode.ERROR);
        for (int i = 0; i < scenarios.size(); i++) {
            CiGateServiceTest t = new CiGateServiceTest();
            scenarios.get(i).accept(t);
            assertThat(t.service().run(CiFakes.pr())).as("scenario %d", i).isEqualTo(expected.get(i));
            assertThat(t.output.reports).as("scenario %d", i).hasSize(1);
            assertThat(t.output.reports.get(0).summary().gate()).as("scenario %d", i)
                    .isEqualTo(GateResult.valueOf(expected.get(i).name()));
        }
        CiGateServiceTest fork = new CiGateServiceTest();
        assertThat(fork.service().run(CiFakes.pr(true))).isEqualTo(ExitCode.SKIPPED_FORK);
        assertThat(fork.output.reports).hasSize(1);
        CiGateServiceTest push = new CiGateServiceTest();
        push.analysis.put(HEAD, CheckoutAnalysis.failed("x", ""));
        assertThat(push.service().run(CiFakes.push())).isEqualTo(ExitCode.ERROR);
        assertThat(push.output.reports).hasSize(1);
        CiGateServiceTest noBase = new CiGateServiceTest();
        noBase.service().run(new CiArgs(HEAD, Optional.empty(), HEAD, CiArgs.Mode.PULL_REQUEST, CiFakes.OUT,
                Optional.of(CiFakes.DIFF), false, false, false, "h", ""));
        assertThat(noBase.output.reports).hasSize(1);
    }

    @Test
    void outputFailure_exitError_writtenOnce() {
        analysis.put(BASE, ok()).put(HEAD, ok());
        int[] writes = {0};
        CiGateService svc = new CiGateService(config, analysis, CiFakes.realEvaluation(), files, (r, a) -> {
            writes[0]++;
            throw new IllegalStateException("cannot write report.json");
        });

        assertThat(svc.run(CiFakes.pr())).isEqualTo(ExitCode.ERROR);
        assertThat(writes[0]).isEqualTo(1);
    }

    // --- review round 1 ---

    @Test
    void baseAndHead_bothAnalyzedWithConfigFromAsConfigRoot() {
        analysis.put(BASE, ok()).put(HEAD, ok());

        service().run(CiFakes.pr());

        assertThat(analysis.calls).extracting(AnalyzeCall::configRoot).containsExactly(BASE, BASE);
    }

    @Test
    void pushMode_configRootIsConfigFrom() {
        analysis.put(HEAD, ok());

        service().run(CiFakes.push());

        assertThat(analysis.calls).extracting(AnalyzeCall::configRoot).containsExactly(HEAD);
    }

    @Test
    void garbageDiff_error_beforeAnalysis() {
        files.diff("this is not a diff\nat all\n");

        assertThat(service().run(CiFakes.pr())).isEqualTo(ExitCode.ERROR);

        assertThat(output.only().errors()).anySatisfy(e -> assertThat(e).contains("not a git unified diff"));
        assertThat(analysis.calls).isEmpty();
    }

    @Test
    void emptyDiffWithNewFindings_error() {
        files.diff("");
        analysis.put(BASE, ok())
                .put(HEAD, ok(finding("n", Category.CODE_STYLE, Severity.MAJOR, "server/A.java", 2)));

        assertThat(service().run(CiFakes.pr())).isEqualTo(ExitCode.ERROR);

        CiGateReport r = output.only();
        assertThat(r.summary().gate()).isEqualTo(GateResult.ERROR);
        assertThat(r.errors()).anySatisfy(e -> assertThat(e).contains("diff is empty").contains("1 new finding"));
    }

    @Test
    void emptyDiffNoNewFindings_passes() {
        files.diff("");
        Finding same = finding("e", Category.CODE_STYLE, Severity.MAJOR, "server/A.java", 2);
        analysis.put(BASE, ok(same)).put(HEAD, ok(same));

        assertThat(service().run(CiFakes.pr())).isEqualTo(ExitCode.PASSED);
        assertThat(output.only().findings()).extracting(Finding::status).containsExactly(BaselineStatus.EXISTING);
    }

    @Test
    void jvmError_errorReport_writtenOnce() {
        analysis.errorWith = new TestError("stack blown");

        assertThat(service().run(CiFakes.pr())).isEqualTo(ExitCode.ERROR);

        CiGateReport r = output.only();
        assertThat(r.summary().gate()).isEqualTo(GateResult.ERROR);
        assertThat(r.errors()).anySatisfy(e -> assertThat(e).contains("TestError").contains("stack blown"));
        assertNoStackTrace(r);
    }

    @Test
    void outputFailure_causeLoggedSanitized_withEarlierGateErrors() {
        analysis.put(BASE, ok()).put(HEAD, CheckoutAnalysis.failed("head broke\n::error::forged", "tail"));
        CiGateService svc = new CiGateService(config, analysis, CiFakes.realEvaluation(), files, (r, a) -> {
            throw new IllegalStateException("x\n::set-output name=a::b");
        }, stderr::add);

        assertThat(svc.run(CiFakes.pr())).isEqualTo(ExitCode.ERROR);

        assertThat(stderr).anySatisfy(l -> assertThat(l).contains("IllegalStateException").contains("set-output"));
        assertThat(stderr).anySatisfy(l -> assertThat(l).contains("head broke"));
        assertThat(stderr).allSatisfy(l -> assertThat(l).doesNotContain("\n").doesNotContain("\r")
                .doesNotContain("::"));
    }

    @Test
    void pullRequestBaseEqualsHead_error() {
        CiArgs same = CiFakes.pr(HEAD, Path.of("work", "x", "..", "head"), BASE, false);

        assertThat(service().run(same)).isEqualTo(ExitCode.ERROR);
        assertThat(output.only().errors()).anySatisfy(e -> assertThat(e).contains("same directory"));
        assertThat(analysis.calls).isEmpty();
    }

    @Test
    void pullRequestBaseEqualsHead_viaSymlink_error(@TempDir Path tmp) throws IOException {
        Path head = Files.createDirectories(tmp.resolve("head"));
        Path link = tmp.resolve("base-link");
        try {
            Files.createSymbolicLink(link, head);
        } catch (IOException | UnsupportedOperationException | SecurityException e) {
            org.junit.jupiter.api.Assumptions.abort("symbolic links are not available: " + e);
        }

        assertThat(service().run(CiFakes.pr(head, link, link, false))).isEqualTo(ExitCode.ERROR);
        assertThat(output.only().errors()).anySatisfy(e -> assertThat(e).contains("same directory"));
    }

    @Test
    void pullRequestNestedCheckouts_error() {
        CiArgs nested = CiFakes.pr(HEAD, HEAD.resolve("base"), HEAD.resolve("base"), false);

        assertThat(service().run(nested)).isEqualTo(ExitCode.ERROR);
        assertThat(output.only().errors()).anySatisfy(e -> assertThat(e).contains("inside"));
        assertThat(analysis.calls).isEmpty();
    }

    @Test
    void pullRequestConfigFromHeadWithoutBootstrap_error() {
        assertThat(service().run(CiFakes.pr(HEAD, BASE, Path.of("work", ".", "head"), false)))
                .isEqualTo(ExitCode.ERROR);

        assertThat(output.only().errors()).anySatisfy(e -> assertThat(e).contains("--config-from").contains("--bootstrap"));
        assertThat(config.loaded).isEmpty();
        assertThat(analysis.calls).isEmpty();
    }

    @Test
    void pullRequestConfigFromHeadWithBootstrap_runs() {
        analysis.put(BASE, ok()).put(HEAD, ok());

        assertThat(service().run(CiFakes.pr(HEAD, BASE, HEAD, true))).isEqualTo(ExitCode.PASSED);
        CiGateReport r = output.only();
        assertThat(r.bootstrap()).isTrue();
        assertThat(r.configChangedInPr()).isFalse();
        assertThat(analysis.calls).extracting(AnalyzeCall::configRoot).containsExactly(HEAD, HEAD);
    }

    @Test
    void headConfigDiffers_comparesNormalizedPaths() {
        analysis.put(BASE, ok()).put(HEAD, ok());
        // config-from spelled differently from --head but the same directory: not a different config
        config.put(Path.of("work", "x", "..", "base"), new ConfigResult.Ok(config("h1")));

        service().run(CiFakes.pr(HEAD, BASE, Path.of("work", "x", "..", "base"), false));

        assertThat(config.loaded).hasSize(2);
        assertThat(output.only().configChangedInPr()).isFalse();
    }

    @Test
    void forkSkip_doesNotParseHeadConfig() {
        service().run(CiFakes.pr(true));

        assertThat(config.loaded).containsExactly(BASE);
        assertThat(output.only().configChangedInPr()).isFalse();
    }
}
