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
        CheckRenderer renderer = new CheckRenderer();
        SarifExporter sarif = new SarifExporter();
        return new FileGateOutput(
                new dev.qualitygate.ci.application.port.out.ReportRenderPort() {
                    @Override
                    public dev.qualitygate.shared.kernel.CheckRendering renderCheck(
                            dev.qualitygate.shared.kernel.GateSummary summary,
                            List<dev.qualitygate.shared.kernel.Finding> findings,
                            List<dev.qualitygate.shared.kernel.Finding> fixed, boolean configChanged,
                            List<String> errors, String footerNote) {
                        return renderer.render(summary, findings, fixed, configChanged, errors, footerNote);
                    }

                    @Override
                    public java.util.Map<String, Object> sarif(List<dev.qualitygate.shared.kernel.Finding> findings,
                                                               dev.qualitygate.shared.kernel.GateSummary summary) {
                        return sarif.export(findings, summary);
                    }
                },
                new PrintStream(stdout, true, StandardCharsets.UTF_8));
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
        assertThat(Files.readString(tmp.resolve("o/summary.md"))).isEqualTo(expected);
    }

    @Test
    void bootstrapAndErrors_inSummary_escaped() throws Exception {
        output().write(report(), args(tmp.resolve("o"), false));
        String md = Files.readString(tmp.resolve("o/summary.md"));
        assertThat(md).contains("Full report: artifact quality-gate-report")
                .contains("bootstrap: analyzer built from PR head").contains("config: bad &lt;x&gt;");
    }
}
