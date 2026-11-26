package dev.qualitygate.github.domain.service;

import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateResult;
import dev.qualitygate.shared.kernel.GateSummary;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.Scores;
import dev.qualitygate.shared.kernel.Severity;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Shared fixture: the three-finding example used by the renderer, exporter and output tests. */
public final class CheckFixtures {

    public static final String FOOTER = "Full report: artifact quality-gate-report";

    private CheckFixtures() {
    }

    public static Finding finding(String fp, Category cat, Severity sev, String file, Integer line, String msg,
                                  BaselineStatus status, boolean inDiff, boolean gating) {
        RawFinding raw = new RawFinding("spotbugs", "RULE_" + fp, "https://rules/" + fp, cat, sev, file, line, line,
                msg, Map.of("k", "v"));
        return new Finding(null, fp, raw, List.of("code"), line == null ? 0 : line, status, inDiff, gating, "", null,
                false, null);
    }

    public static Finding withRemediation(Finding f, String remediation) {
        return new Finding(f.id(), f.fingerprint(), f.raw(), f.snippet(), f.snippetStartLine(), f.status(),
                f.inDiff(), f.gating(), f.firstSeenSha(), f.firstSeenAt(), f.autoFixable(), remediation);
    }

    public static String astral(int count) {
        return "😀".repeat(count);
    }

    public static List<Finding> three() {
        return List.of(
                finding("f1", Category.BUG, Severity.CRITICAL, "src/A.java", 10, "bad bug", BaselineStatus.NEW,
                        true, true),
                finding("f2", Category.SECURITY, Severity.MINOR, "src/B.java", 5, "meh", BaselineStatus.NEW,
                        false, false),
                finding("f3", Category.BUG, Severity.MAJOR, "src/C.java", 7, "old", BaselineStatus.EXISTING,
                        false, false));
    }

    public static GateSummary summary(GateResult gate) {
        Scores scores = new Scores(Map.of(Category.BUG, 80, Category.SECURITY, 90), 85,
                Set.of(Category.BUG, Category.SECURITY));
        return new GateSummary(gate, "head1", "base1", "merge-base of the PR", scores);
    }
}
