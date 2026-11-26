package dev.qualitygate.finding.domain.service;

import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateResult;
import java.util.List;

public final class Gate {

    /** FAILED if any finding is gating, else PASSED. ERROR/NO_BASELINE are decided by the caller. */
    public GateResult evaluate(List<Finding> findings) {
        return findings.stream().anyMatch(Finding::gating) ? GateResult.FAILED : GateResult.PASSED;
    }
}
