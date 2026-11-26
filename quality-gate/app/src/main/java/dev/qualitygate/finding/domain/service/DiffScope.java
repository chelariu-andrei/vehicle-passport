package dev.qualitygate.finding.domain.service;

import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.PrDiff;
import dev.qualitygate.shared.kernel.Severity;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** Hybrid diff scope: sets {@code inDiff} and {@code gating} (spec section 8). */
public final class DiffScope {

    /** Findings of these categories are never on a diff line by nature, so they gate wherever they appear. */
    private static final Set<Category> GATES_OUTSIDE_DIFF = EnumSet.of(Category.ARCHITECTURE, Category.SECURITY,
            Category.DEPENDENCY, Category.CONTRACT);

    public List<Finding> apply(List<Finding> findings, PrDiff diff, Severity failOn) {
        return findings.stream().map(f -> scoped(f, diff, failOn)).toList();
    }

    private static Finding scoped(Finding f, PrDiff diff, Severity failOn) {
        boolean inDiff = false;
        boolean gating = false;
        if (diff != null) {
            var raw = f.raw();
            inDiff = raw.file() != null && (raw.line() == null
                    // a file-level finding (no line, e.g. an unformatted file) is in the diff when its file is
                    ? diff.files().stream().anyMatch(c -> c.path().equals(raw.file()))
                    : diff.touches(raw.file(), raw.line(), raw.endLine() == null ? raw.line() : raw.endLine()));
            gating = f.status() == BaselineStatus.NEW
                    && raw.severity().atLeast(failOn)
                    && (inDiff || GATES_OUTSIDE_DIFF.contains(raw.category()));
        }
        return new Finding(f.id(), f.fingerprint(), f.raw(), f.snippet(), f.snippetStartLine(), f.status(),
                inDiff, gating, f.firstSeenSha(), f.firstSeenAt(), f.autoFixable(), f.remediation());
    }
}
