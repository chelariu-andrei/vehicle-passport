package dev.qualitygate.finding.domain.service;

import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.PrDiff;
import dev.qualitygate.shared.kernel.Severity;
import java.util.List;

/** Hybrid diff scope: sets {@code inDiff} and {@code gating} (spec section 8). */
public final class DiffScope {

    public List<Finding> apply(List<Finding> findings, PrDiff diff, Severity failOn) {
        return findings.stream().map(f -> scoped(f, diff, failOn)).toList();
    }

    private static Finding scoped(Finding f, PrDiff diff, Severity failOn) {
        boolean inDiff = false;
        boolean gating = false;
        if (diff != null) {
            var raw = f.raw();
            inDiff = raw.file() != null && raw.line() != null
                    && diff.touches(raw.file(), raw.line(), raw.endLine() == null ? raw.line() : raw.endLine());
            gating = f.status() == BaselineStatus.NEW
                    && raw.severity().atLeast(failOn)
                    && (inDiff || raw.category() == Category.ARCHITECTURE || raw.category() == Category.SECURITY);
        }
        return new Finding(f.id(), f.fingerprint(), f.raw(), f.snippet(), f.snippetStartLine(), f.status(),
                inDiff, gating, f.firstSeenSha(), f.firstSeenAt(), f.autoFixable(), f.remediation());
    }
}
