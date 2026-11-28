package dev.qualitygate.ci.infrastructure.output;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.qualitygate.ci.application.port.in.CiArgs;
import dev.qualitygate.ci.domain.model.CiGateReport;
import dev.qualitygate.github.domain.service.CheckFixtures;
import dev.qualitygate.github.domain.service.CheckRenderer;
import dev.qualitygate.report.domain.service.SarifExporter;
import dev.qualitygate.shared.kernel.GateResult;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileGateOutputTest {

    @TempDir
    Path tmp;

    private final ByteArrayOutputStream stdout = new ByteArrayOutputStream();

    private CiArgs args(Path out, boolean annotations) {
        return new CiArgs(tmp, Optional.empty(), tmp, CiArgs.Mode.PULL_REQUEST, out, Optional.empty(), false, true,
                annotations, "head1", "base1");
    }

    private FileGateOutput output() {
        return new FileGateOutput(renderPort(), new PrintStream(stdout, true, StandardCharsets.UTF_8));
    }

    private dev.qualitygate.ci.application.port.out.ReportRenderPort renderPort() {
        CheckRenderer renderer = new CheckRenderer();
        SarifExporter sarif = new SarifExporter();
        return new dev.qualitygate.ci.application.port.out.ReportRenderPort() {
            @Override
            public dev.qualitygate.shared.kernel.CheckRendering renderCheck(
                    dev.qualitygate.shared.kernel.GateSummary summary,
                    List<dev.qualitygate.shared.kernel.Finding> findings,
                    List<dev.qualitygate.shared.kernel.Finding> fixed, boolean configChanged,
                    List<String> errors, String footerNote) {
                return renderer.render(summary, findings, fixed, configChanged, errors, footerNote);
            }

            @Override
            public String renderDiagram(dev.qualitygate.shared.kernel.GateSummary summary,
                                        List<dev.qualitygate.shared.kernel.Finding> findings,
                                        List<dev.qualitygate.shared.kernel.Finding> fixed, List<String> errors,
                                        String diagramNote) {
                return new dev.qualitygate.github.domain.service.PipelineDiagram()
                        .render(summary, findings, fixed, errors, diagramNote);
            }

            @Override
            public java.util.Map<String, Object> sarif(List<dev.qualitygate.shared.kernel.Finding> findings,
                                                       dev.qualitygate.shared.kernel.GateSummary summary) {
                return sarif.export(findings, summary);
            }
        };
    }

    private CiGateReport report() {
        return new CiGateReport(CheckFixtures.summary(GateResult.FAILED), CheckFixtures.three(), List.of(), true,
                true, "tools-1", 0, List.of("config: bad <x>"));
    }

    @Test
    void writesAllFiles_andSarifHasPartialFingerprint() throws Exception {
        Path out = tmp.resolve("out/nested");
        output().write(report(), args(out, true));

        for (String f : List.of("report.json", "report.sarif", "summary.md", "check/create.json",
                "check/update-1.json", "check/final.json")) {
            assertThat(out.resolve(f)).exists();
        }
        assertThat(out.resolve("logs")).isDirectory();
        assertThat(out.resolve("check/update-2.json")).doesNotExist();
        ObjectMapper m = new ObjectMapper();
        JsonNode sarif = m.readTree(out.resolve("report.sarif").toFile());
        assertThat(sarif.at("/runs/0/results/0/partialFingerprints/qualityGate~1v1").asText()).isEqualTo("f1");
        JsonNode json = m.readTree(out.resolve("report.json").toFile());
        assertThat(json.at("/summary/gate").asText()).isEqualTo("FAILED");
        assertThat(json.at("/findings")).hasSize(3);
        assertThat(json.at("/findings/0/evidence/k").asText()).isEqualTo("v");
        assertThat(json.at("/toolsetVersion").asText()).isEqualTo("tools-1");
        assertThat(m.readTree(out.resolve("check/final.json").toFile()).get("conclusion").asText())
                .isEqualTo("failure");
        assertThat(stdout.toString(StandardCharsets.UTF_8).lines().toList()).hasSize(2)
                .allMatch(l -> l.startsWith("::error ") || l.startsWith("::warning "));
    }

    @Test
    void noAnnotationsFlag_stdoutEmpty() {
        output().write(report(), args(tmp.resolve("o"), false));
        assertThat(stdout.toString(StandardCharsets.UTF_8)).isEmpty();
    }

    @Test
    void summaryMarkdown_matchesAppCheckSummary() throws Exception {
        output().write(new CiGateReport(CheckFixtures.summary(GateResult.FAILED), CheckFixtures.three(), List.of(),
                true, false, "t", 0, List.of()), args(tmp.resolve("o"), false));

        String expected = new CheckRenderer().render(CheckFixtures.summary(GateResult.FAILED), CheckFixtures.three(),
                List.of(), true, List.of(), CheckFixtures.FOOTER).summary();
        String actual = Files.readString(tmp.resolve("o/summary.md"));
        assertThat(actual).startsWith("### Pipeline of this run").contains("```mermaid").endsWith(expected);
        // The Check run shows the same text, diagram first.
        assertThat(Files.readString(tmp.resolve("o/check/final.json"))).contains("Pipeline of this run")
                .contains("mermaid");
    }

    @Test
    void bootstrapAndErrors_inSummary_escaped() throws Exception {
        output().write(report(), args(tmp.resolve("o"), false));
        String md = Files.readString(tmp.resolve("o/summary.md"));
        assertThat(md).contains("Full report: artifact quality-gate-report")
                .contains("bootstrap: analyzer built from PR head").contains("config: bad &lt;x&gt;");
    }

    private static final java.nio.charset.CharsetDecoder STRICT = StandardCharsets.UTF_8.newDecoder();

    private CiGateReport reportOf(List<dev.qualitygate.shared.kernel.Finding> findings, List<String> errors) {
        return new CiGateReport(CheckFixtures.summary(GateResult.FAILED), findings, List.of(), false, false, "t", 0,
                errors);
    }

    @Test
    void astralTextCutMidPair_andLoneSurrogates_stillWriteValidUtf8() throws Exception {
        var f = CheckFixtures.finding("s", dev.qualitygate.shared.kernel.Category.BUG,
                dev.qualitygate.shared.kernel.Severity.MAJOR, "a\uD800.java", 1,
                "a" + CheckFixtures.astral(1500) + "\uDC00", dev.qualitygate.shared.kernel.BaselineStatus.NEW,
                true, true);
        Path out = tmp.resolve("o");
        output().write(reportOf(List.of(f), List.of(CheckFixtures.astral(400) + "a\uD83D")), args(out, true));

        try (var files = Files.walk(out)) {
            for (Path p : files.filter(Files::isRegularFile).toList()) {
                STRICT.reset();
                STRICT.decode(java.nio.ByteBuffer.wrap(Files.readAllBytes(p))); // throws when not valid UTF-8
            }
        }
        assertThat(out.resolve("check/final.json")).exists();
    }

    @Test
    void staleCheckFilesFromPreviousRun_areGone() throws Exception {
        Path out = tmp.resolve("o");
        List<dev.qualitygate.shared.kernel.Finding> many = new java.util.ArrayList<>();
        for (int i = 0; i < 500; i++) {
            many.add(CheckFixtures.finding("n" + i, dev.qualitygate.shared.kernel.Category.BUG,
                    dev.qualitygate.shared.kernel.Severity.MAJOR, "src/F" + i + ".java", 1, "m",
                    dev.qualitygate.shared.kernel.BaselineStatus.NEW, true, false));
        }
        output().write(reportOf(many, List.of("old error")), args(out, false));
        assertThat(out.resolve("check/update-10.json")).exists();
        assertThat(out.resolve("logs/errors.txt")).exists();

        output().write(reportOf(CheckFixtures.three(), List.of()), args(out, false));

        assertThat(out.resolve("check/update-2.json")).doesNotExist();
        assertThat(out.resolve("check/update-10.json")).doesNotExist();
        assertThat(out.resolve("check/final.json")).exists();
        assertThat(out.resolve("logs/errors.txt")).doesNotExist();
        try (var s = Files.list(out)) {
            assertThat(s.map(p -> p.getFileName().toString())).noneMatch(n -> n.startsWith("check.tmp-"));
        }
    }

    @Test
    void failureWhileWritingCheckSet_leavesNoCheckDirectory() throws Exception {
        Path out = tmp.resolve("o");
        output().write(report(), args(out, false)); // a previous complete run
        assertThat(out.resolve("check/final.json")).exists();

        FileGateOutput failing = new FileGateOutput(renderPort(), new PrintStream(stdout, true),
                () -> {
                    throw new IllegalStateException("boom");
                });
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> failing.write(report(), args(out, false)))
                .isInstanceOf(IllegalStateException.class);

        assertThat(out.resolve("check")).doesNotExist();
        try (var s = Files.list(out)) {
            assertThat(s.map(p -> p.getFileName().toString())).noneMatch(n -> n.startsWith("check"));
        }
    }

    @Test
    void blankHeadSha_failsWithReadableMessage_andWritesNothing() {
        CiArgs noSha = new CiArgs(tmp, Optional.empty(), tmp, CiArgs.Mode.PULL_REQUEST, tmp.resolve("o"),
                Optional.empty(), false, false, false, "", "");
        var blank = new CiGateReport(new dev.qualitygate.shared.kernel.GateSummary(GateResult.PASSED, "", "", "",
                null), List.of(), List.of(), false, false, "t", 0, List.of());
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> output().write(blank, noSha))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("head sha");
        assertThat(tmp.resolve("o/check")).doesNotExist();
    }

    @Test
    void sameInput_isByteIdentical_andMatchesGolden() throws Exception {
        Path a = tmp.resolve("a");
        Path b = tmp.resolve("b");
        output().write(report(), args(a, false));
        output().write(report(), args(b, false));
        for (String f : List.of("report.json", "report.sarif", "summary.md", "check/create.json",
                "check/final.json")) {
            assertThat(Files.readAllBytes(a.resolve(f))).isEqualTo(Files.readAllBytes(b.resolve(f)));
            assertThat(Files.readString(a.resolve(f))).doesNotContain("\r");
        }
        for (String f : List.of("report.json", "report.sarif", "check/create.json")) {
            Path golden = Path.of("src/test/resources/golden/ci/" + f.replace('/', '_'));
            if (System.getProperty("golden.update") != null) {
                Files.createDirectories(golden.getParent());
                Files.write(golden, Files.readAllBytes(a.resolve(f)));
            }
            assertThat(Files.readString(a.resolve(f)))
                    .isEqualTo(Files.readString(golden).replace("\r\n", "\n"));
        }
    }
}
