package dev.qualitygate.finding.domain.service;

import static dev.qualitygate.finding.domain.service.TestFindings.finding;
import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateResult;
import dev.qualitygate.shared.kernel.Severity;
import java.util.List;
import org.junit.jupiter.api.Test;

class GateTest {

    private final Gate gate = new Gate();

    private static Finding gating(boolean g) {
        Finding f = finding("a", Category.BUG, Severity.MAJOR);
        return new Finding(f.id(), f.fingerprint(), f.raw(), f.snippet(), 0, BaselineStatus.NEW, true, g,
                null, null, false, null);
    }

    @Test
    void anyGatingFinding_failed() {
        assertThat(gate.evaluate(List.of(gating(false), gating(true)))).isEqualTo(GateResult.FAILED);
    }

    @Test
    void noGatingFinding_passed() {
        assertThat(gate.evaluate(List.of(gating(false)))).isEqualTo(GateResult.PASSED);
        assertThat(gate.evaluate(List.of())).isEqualTo(GateResult.PASSED);
    }
}
