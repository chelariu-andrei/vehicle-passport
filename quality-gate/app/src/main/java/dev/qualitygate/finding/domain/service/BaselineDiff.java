package dev.qualitygate.finding.domain.service;

import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.Finding;
import java.util.List;
import java.util.Set;

/** NEW/EXISTING classification and "fixed" computation by fingerprint. */
public final class BaselineDiff {

    /** Marks each head finding NEW or EXISTING; {@code baseFingerprints} must already follow renames. */
    public List<Finding> classify(List<Finding> head, Set<String> baseFingerprints) {
        return head.stream()
                .map(f -> withStatus(f, baseFingerprints.contains(f.fingerprint())
                        ? BaselineStatus.EXISTING : BaselineStatus.NEW))
                .toList();
    }

    /** Findings present in base but not in head. */
    public List<Finding> fixed(List<Finding> base, Set<String> headFingerprints) {
        return base.stream().filter(f -> !headFingerprints.contains(f.fingerprint())).toList();
    }

    static Finding withStatus(Finding f, BaselineStatus status) {
        return new Finding(f.id(), f.fingerprint(), f.raw(), f.snippet(), f.snippetStartLine(), status,
                f.inDiff(), f.gating(), f.firstSeenSha(), f.firstSeenAt(), f.autoFixable(), f.remediation());
    }
}
