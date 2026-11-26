package dev.qualitygate.finding.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.finding.domain.model.Evaluation;
import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.ChangedFile;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateResult;
import dev.qualitygate.shared.kernel.PrDiff;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.Severity;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EvaluationServiceTest {

    private static final Set<Category> MEASURED = Set.of(Category.CODE_STYLE);

    private final EvaluationService service = new EvaluationService();

    private static Finding f(String fp, Severity sev, int line) {
        RawFinding raw = new RawFinding("t", "R", null, Category.CODE_STYLE, sev, "A.java", line, line, "m",
                Map.of());
        return new Finding(UUID.randomUUID(), fp, raw, List.of(), line, BaselineStatus.NEW, false, false,
                null, null, false, null);
    }

    private static PrDiff diff() {
        return new PrDiff(List.of(new ChangedFile("A.java", null, "@@ -1,2 +1,3 @@\n a\n+b\n c")));
    }

    @Test
    void prWithNewMajorInDiff_failed() {
        Evaluation e = service.evaluate(List.of(f("n", Severity.MAJOR, 2), f("e", Severity.MAJOR, 50)),
                List.of(f("e", Severity.MAJOR, 50)), diff(), Severity.MAJOR, 1, MEASURED);
        assertThat(e.gate()).isEqualTo(GateResult.FAILED);
        assertThat(e.classified()).extracting(Finding::status)
                .containsExactly(BaselineStatus.NEW, BaselineStatus.EXISTING);
        assertThat(e.classified().get(0).gating()).isTrue();
        assertThat(e.classified().get(1).gating()).isFalse();
    }

    @Test
    void noBaseline_noBaselineGate_allExisting() {
        Evaluation e = service.evaluate(List.of(f("n", Severity.BLOCKER, 2)), null, diff(), Severity.MAJOR, 1,
                MEASURED);
        assertThat(e.gate()).isEqualTo(GateResult.NO_BASELINE);
        assertThat(e.classified()).allSatisfy(x -> {
            assertThat(x.status()).isEqualTo(BaselineStatus.EXISTING);
            assertThat(x.gating()).isFalse();
        });
        assertThat(e.fixed()).isEmpty();
    }

    @Test
    void pushRun_passedNothingGating() {
        Evaluation e = service.evaluate(List.of(f("n", Severity.BLOCKER, 2)), List.of(), null, Severity.MAJOR, 1,
                MEASURED);
        assertThat(e.gate()).isEqualTo(GateResult.PASSED);
        assertThat(e.classified().get(0).status()).isEqualTo(BaselineStatus.NEW);
        assertThat(e.classified().get(0).gating()).isFalse();
    }

    @Test
    void fixedFindingsListed() {
        Finding gone = f("gone", Severity.MAJOR, 9);
        Evaluation e = service.evaluate(List.of(), List.of(gone), diff(), Severity.MAJOR, 1, MEASURED);
        assertThat(e.fixed()).containsExactly(gone);
        assertThat(e.gate()).isEqualTo(GateResult.PASSED);
        assertThat(e.scores().overall()).isEqualTo(100);
    }
}
