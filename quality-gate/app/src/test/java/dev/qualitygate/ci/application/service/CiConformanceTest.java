package dev.qualitygate.ci.application.service;

import static dev.qualitygate.ci.application.service.CiFakes.BASE;
import static dev.qualitygate.ci.application.service.CiFakes.DIFF_A_LINE_2;
import static dev.qualitygate.ci.application.service.CiFakes.HEAD;
import static dev.qualitygate.ci.application.service.CiFakes.config;
import static dev.qualitygate.ci.application.service.CiFakes.finding;
import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.ci.application.service.CiFakes.FakeAnalysis;
import dev.qualitygate.ci.application.service.CiFakes.FakeConfig;
import dev.qualitygate.ci.application.service.CiFakes.FakeFiles;
import dev.qualitygate.ci.application.service.CiFakes.RecordingOutput;
import dev.qualitygate.ci.domain.model.CiGateReport;
import dev.qualitygate.ci.domain.service.UnifiedDiffParser;
import dev.qualitygate.finding.application.port.in.EvaluateFindingsUseCase;
import dev.qualitygate.finding.application.service.EvaluationService;
import dev.qualitygate.shared.kernel.Evaluation;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.CheckoutAnalysis;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.Severity;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The CI gate must classify exactly as the slice-1 evaluation pipeline does. When slice-1 Task 13 lands, run the
 * same fixtures through {@code Orchestrator} as well.
 */
class CiConformanceTest {

    private static final Set<Category> MEASURED_BY_DEFAULT_CONFIG =
            Set.of(Category.CODE_STYLE, Category.BUG, Category.SECURITY, Category.ARCHITECTURE);

    record Row(String fingerprint, Severity severity, Object status, boolean inDiff, boolean gating) {
        static Row of(Finding f) {
            return new Row(f.fingerprint(), f.raw().severity(), f.status(), f.inDiff(), f.gating());
        }
    }

    @Test
    void sameInputs_sameResultAsEvaluateFindingsUseCase() {
        List<Finding> base = List.of(
                finding("existing", Category.CODE_STYLE, Severity.MAJOR, "server/A.java", 40),
                finding("fixed", Category.BUG, Severity.CRITICAL, "server/B.java", 7));
        List<Finding> head = List.of(
                finding("existing", Category.CODE_STYLE, Severity.MAJOR, "server/A.java", 41),
                finding("new-in-diff", Category.CODE_STYLE, Severity.MAJOR, "server/A.java", 2),
                finding("new-outside", Category.CODE_STYLE, Severity.BLOCKER, "server/C.java", 9),
                finding("new-arch", Category.ARCHITECTURE, Severity.MAJOR, "server/C.java", 12),
                finding("new-minor", Category.BUG, Severity.MINOR, "server/A.java", 2),
                finding("new-security", Category.SECURITY, Severity.CRITICAL, "server/D.java", 1));
        QualityConfig cfg = config("h");

        EvaluateFindingsUseCase direct = new EvaluationService();
        Evaluation expected = direct.evaluate(head, base, UnifiedDiffParser.parse(DIFF_A_LINE_2), cfg.failOn(), 1.0,
                MEASURED_BY_DEFAULT_CONFIG);

        FakeAnalysis analysis = new FakeAnalysis()
                .put(BASE, new CheckoutAnalysis(true, null, null, base, 0, 1.0))
                .put(HEAD, new CheckoutAnalysis(true, null, null, head, 0, 1.0));
        RecordingOutput output = new RecordingOutput();
        new CiGateService(new FakeConfig().both(cfg), analysis, CiFakes.realEvaluation(),
                new FakeFiles().diff(DIFF_A_LINE_2), output).run(CiFakes.pr());
        CiGateReport actual = output.only();

        assertThat(actual.findings()).extracting(Row::of)
                .containsExactlyElementsOf(expected.classified().stream().map(Row::of).toList());
        assertThat(actual.fixed()).extracting(Finding::fingerprint)
                .containsExactlyElementsOf(expected.fixed().stream().map(Finding::fingerprint).toList());
        assertThat(actual.summary().gate()).isEqualTo(expected.gate());
        assertThat(actual.summary().scores()).isEqualTo(expected.scores());
    }
}
