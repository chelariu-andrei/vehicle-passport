package dev.qualitygate.ci.domain.model;

import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateSummary;
import java.util.List;

/**
 * Everything the CI outputs render. {@code findings} are the head findings, classified; {@code fixed} are base
 * findings gone from head. {@code errors} are readable messages (never stack traces), empty when none.
 */
public record CiGateReport(
        GateSummary summary,
        List<Finding> findings,
        List<Finding> fixed,
        boolean configChangedInPr,
        boolean bootstrap,
        String toolsetVersion,
        int testFailures,
        List<String> errors) {

    public CiGateReport {
        findings = List.copyOf(findings);
        fixed = List.copyOf(fixed);
        errors = List.copyOf(errors);
    }
}
