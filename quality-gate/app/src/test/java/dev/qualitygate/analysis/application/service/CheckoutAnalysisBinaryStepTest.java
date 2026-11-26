package dev.qualitygate.analysis.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.analysis.application.port.out.AnalyzerPort;
import dev.qualitygate.analysis.application.port.out.BinaryToolPort;
import dev.qualitygate.analysis.application.port.out.BinaryToolPort.ToolResult;
import dev.qualitygate.analysis.application.port.out.MavenRunnerPort;
import dev.qualitygate.analysis.application.port.out.MavenRunnerPort.MavenResult;
import dev.qualitygate.analysis.infrastructure.adapter.archunit.ArchUnitAdapter;
import dev.qualitygate.analysis.infrastructure.adapter.checkstyle.CheckstyleAdapter;
import dev.qualitygate.analysis.infrastructure.adapter.dependencies.OsvAdapter;
import dev.qualitygate.analysis.infrastructure.adapter.formatting.FormattingAdapter;
import dev.qualitygate.finding.domain.service.Fingerprinter;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.CheckoutAnalysis;
import dev.qualitygate.shared.kernel.ContractConfig;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.FormattingConfig;
import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.Severity;
import dev.qualitygate.shared.kernel.SpotbugsConfig;
import dev.qualitygate.shared.kernel.ToolConfig;
import dev.qualitygate.shared.kernel.Toolset;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The binary-tool step that runs after Maven (formatting), and the measured categories derived from analyzers. */
class CheckoutAnalysisBinaryStepTest {

    private static final Toolset TOOLSET = new Toolset("2", Map.of(
            "checkstyle.plugin", "3.6.0", "checkstyle.engine", "14.4.0",
            "pmd.plugin", "3.28.0", "pmd.engine", "7.29.0",
            "spotbugs.plugin", "4.10.5.0", "spotbugs.engine", "4.10.5", "findsecbugs", "1.14.0",
            "cyclonedx.plugin", "2.9.3"));
    private static final MavenRunnerPort MAVEN = (workdir, argv, timeout) ->
            new MavenResult(0, false, "BUILD SUCCESS", "full");

    @TempDir
    Path checkout;

    private static QualityConfig cfg(boolean formatting, boolean architecture, boolean checkstyle) {
        return new QualityConfig(25, List.of("server"), Severity.MAJOR, false,
                new ToolConfig(checkstyle, "preset:default"), new ToolConfig(false, "preset:default"),
                new SpotbugsConfig(false, false, "medium"), architecture, new FormattingConfig(formatting, "aosp"),
                new ToolConfig(false, ""), ContractConfig.OFF, List.of(), "", "hash");
    }

    private static CheckoutAnalysisService service(BinaryToolPort tool, AnalyzerPort... analyzers) {
        return new CheckoutAnalysisService(List.of(analyzers), () -> MAVEN, () -> tool, () -> TOOLSET,
                new Fingerprinter()::fingerprints, Duration.ofMinutes(1));
    }

    private void source(String rel, String content) throws IOException {
        Path p = checkout.resolve("server").resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, content);
    }

    /** Records the call and answers like google-java-format would. */
    private static final class FakeGjf implements BinaryToolPort {
        final List<List<String>> argvs = new ArrayList<>();
        final List<Path> workdirs = new ArrayList<>();
        final List<String> argsFileContent = new ArrayList<>();
        private final Function<List<String>, ToolResult> answer;

        FakeGjf(ToolResult fixed) {
            this.answer = argv -> fixed;
        }

        @Override
        public ToolResult run(Path workdir, List<String> argv, Duration timeout) {
            argvs.add(argv);
            workdirs.add(workdir);
            String last = argv.get(argv.size() - 1);
            try {
                argsFileContent.add(last.startsWith("@") ? Files.readString(workdir.resolve(last.substring(1))) : "");
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            return answer.apply(argv);
        }
    }

    @Test
    void formattingStep_runsAfterMavenInTheModule_andBecomesOneFindingPerFile() throws IOException {
        source("src/main/java/a/B.java", "class B {}\n");
        source("src/main/java/a/C.java", "class C {}\n");
        source("pom.xml", "<project/>");
        FakeGjf gjf = new FakeGjf(new ToolResult(1, false, "src/main/java/a/B.java\n", ""));

        CheckoutAnalysis result = service(gjf, new FormattingAdapter()).analyze(checkout, cfg(true, false, false));

        assertThat(result.buildSucceeded()).as(result.error()).isTrue();
        assertThat(result.findings()).hasSize(1);
        Finding f = result.findings().get(0);
        assertThat(f.raw().rule()).isEqualTo("NotFormatted");
        assertThat(f.raw().category()).isEqualTo(Category.FORMATTING);
        assertThat(f.raw().file()).isEqualTo("server/src/main/java/a/B.java");
        assertThat(f.raw().line()).isNull();
        assertThat(f.autoFixable()).isTrue();
        assertThat(f.fingerprint()).hasSize(64);
        assertThat(gjf.workdirs).containsExactly(checkout.toAbsolutePath().normalize().resolve("server"));
        assertThat(gjf.argvs.get(0)).containsExactly("gjf", "--aosp", "--dry-run", "--set-exit-if-changed",
                "@target/qg/formatting.txt.args");
        assertThat(gjf.argsFileContent.get(0)).isEqualTo("src/main/java/a/B.java\nsrc/main/java/a/C.java\n");
    }

    @Test
    void cleanModule_hasNoFindings() throws IOException {
        source("src/main/java/a/B.java", "class B {}\n");
        FakeGjf gjf = new FakeGjf(new ToolResult(0, false, "", ""));

        CheckoutAnalysis result = service(gjf, new FormattingAdapter()).analyze(checkout, cfg(true, false, false));

        assertThat(result.buildSucceeded()).as(result.error()).isTrue();
        assertThat(result.findings()).isEmpty();
    }

    @Test
    void disabledFormatting_neverRunsTheTool() throws IOException {
        source("src/main/java/a/B.java", "class B {}\n");
        FakeGjf gjf = new FakeGjf(new ToolResult(1, false, "src/main/java/a/B.java\n", ""));

        CheckoutAnalysis result = service(gjf, new FormattingAdapter()).analyze(checkout, cfg(false, false, false));

        assertThat(result.buildSucceeded()).isTrue();
        assertThat(gjf.argvs).isEmpty();
    }

    @Test
    void moduleWithoutJavaSources_isNotAnError() throws IOException {
        source("pom.xml", "<project/>");
        FakeGjf gjf = new FakeGjf(new ToolResult(0, false, "", ""));

        CheckoutAnalysis result = service(gjf, new FormattingAdapter()).analyze(checkout, cfg(true, false, false));

        assertThat(result.buildSucceeded()).as(result.error()).isTrue();
        assertThat(gjf.argvs).isEmpty();
    }

    @Test
    void crashedTool_failsClosed() throws IOException {
        source("src/main/java/a/B.java", "class B {}\n");

        CheckoutAnalysis result = service(new FakeGjf(new ToolResult(2, false, "", "boom")),
                new FormattingAdapter()).analyze(checkout, cfg(true, false, false));

        assertThat(result.buildSucceeded()).isFalse();
        assertThat(result.error()).contains("formatting exited with code 2").contains("boom");
    }

    @Test
    void unparsableSource_stderrFailsClosed_evenWithExitCodeOne() throws IOException {
        source("src/main/java/a/B.java", "class B {");

        CheckoutAnalysis result = service(
                new FakeGjf(new ToolResult(1, false, "", "src/main/java/a/B.java:1:10: error: reached end of file")),
                new FormattingAdapter()).analyze(checkout, cfg(true, false, false));

        assertThat(result.buildSucceeded()).isFalse();
        assertThat(result.error()).contains("formatting reported errors").contains("reached end of file");
    }

    @Test
    void timedOutTool_failsClosed() throws IOException {
        source("src/main/java/a/B.java", "class B {}\n");

        CheckoutAnalysis result = service(new FakeGjf(new ToolResult(-1, true, "", "")),
                new FormattingAdapter()).analyze(checkout, cfg(true, false, false));

        assertThat(result.buildSucceeded()).isFalse();
        assertThat(result.error()).contains("formatting timed out");
    }

    @Test
    void measuredCategories_areDerivedFromTheEnabledAnalyzers() {
        CheckoutAnalysisService svc = service(new FakeGjf(new ToolResult(0, false, "", "")),
                new ArchUnitAdapter(), new CheckstyleAdapter(), new FormattingAdapter());

        assertThat(svc.measuredCategories(cfg(false, true, false))).containsExactlyInAnyOrder(Category.ARCHITECTURE);
        assertThat(svc.measuredCategories(cfg(true, true, false)))
                .containsExactlyInAnyOrder(Category.ARCHITECTURE, Category.FORMATTING);
        assertThat(svc.measuredCategories(cfg(false, false, true))).containsExactlyInAnyOrder(Category.CODE_STYLE);
        assertThat(svc.measuredCategories(cfg(false, false, false))).isEmpty();
    }

    private static QualityConfig dependenciesCfg() {
        return new QualityConfig(25, List.of("server"), Severity.MAJOR, false, new ToolConfig(false, ""),
                new ToolConfig(false, ""), new SpotbugsConfig(false, false, "medium"), false, FormattingConfig.OFF,
                new ToolConfig(true, ""), ContractConfig.OFF, List.of(), "", "hash");
    }

    /** osv-scanner writes its report with --output-file; its (empty) standard output must not replace it. */
    @Test
    void dependencyStep_keepsTheReportTheToolWroteItself() throws IOException {
        source("pom.xml", "<project/>");
        Path osv = Path.of("src/test/resources/fixtures/osv/osv.json");
        BinaryToolPort tool = (workdir, argv, timeout) -> {
            try {
                Path out = workdir.resolve("target/qg/osv.json");
                Files.createDirectories(out.getParent());
                Files.copy(osv, out);
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            return new ToolResult(1, false, "", "Scanned 1 file and found 1 package");
        };

        CheckoutAnalysis result = service(tool, new OsvAdapter()).analyze(checkout, dependenciesCfg());

        assertThat(result.buildSucceeded()).as(result.error()).isTrue();
        assertThat(result.findings()).hasSize(6).allSatisfy(f -> {
            assertThat(f.raw().category()).isEqualTo(Category.DEPENDENCY);
            assertThat(f.raw().file()).isEqualTo("server/pom.xml");
        });
        assertThat(result.findings()).extracting(Finding::fingerprint).doesNotHaveDuplicates();
    }

    @Test
    void dependencyStep_otherExitCodeFailsClosed() throws IOException {
        source("pom.xml", "<project/>");
        CheckoutAnalysis result = service(
                (workdir, argv, timeout) -> new ToolResult(128, false, "", "no packages found"), new OsvAdapter())
                .analyze(checkout, dependenciesCfg());

        assertThat(result.buildSucceeded()).isFalse();
        assertThat(result.error()).contains("osv exited with code 128").contains("no packages found");
    }

    @Test
    void dependencyStep_noReportAtAllFailsClosed() throws IOException {
        source("pom.xml", "<project/>");
        CheckoutAnalysis result = service((workdir, argv, timeout) -> new ToolResult(0, false, "", ""),
                new OsvAdapter()).analyze(checkout, dependenciesCfg());

        // exit 0 with an empty standard output: the empty report is not valid JSON, so it is never "clean"
        assertThat(result.buildSucceeded()).isFalse();
        assertThat(result.error()).contains("osv report");
    }

    @Test
    void dependencyStep_runsOsvOnTheSbomInTheModule() throws IOException {
        source("pom.xml", "<project/>");
        List<List<String>> argvs = new ArrayList<>();
        service((workdir, argv, timeout) -> {
            argvs.add(argv);
            try {
                Files.createDirectories(workdir.resolve("target/qg"));
                Files.writeString(workdir.resolve("target/qg/osv.json"), "{\"results\": []}");
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            return new ToolResult(0, false, "", "");
        }, new OsvAdapter()).analyze(checkout, dependenciesCfg());

        assertThat(argvs).containsExactly(List.of("osv-scanner", "scan", "-L", "target/bom.json", "--format",
                "json", "--output-file", "target/qg/osv.json"));
    }
}
