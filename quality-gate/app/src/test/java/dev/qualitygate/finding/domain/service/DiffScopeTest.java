package dev.qualitygate.finding.domain.service;

import static dev.qualitygate.finding.domain.service.TestFindings.finding;
import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.ChangedFile;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.PrDiff;
import dev.qualitygate.shared.kernel.Severity;
import java.util.List;
import org.junit.jupiter.api.Test;

class DiffScopeTest {

    private static final String PATCH = "@@ -10,3 +10,4 @@\n a\n b\n+c\n d";

    private final DiffScope scope = new DiffScope();

    private static PrDiff pr(String patch) {
        return new PrDiff(List.of(new ChangedFile("A.java", null, patch)));
    }

    private static Finding asNew(Finding f) {
        return new Finding(f.id(), f.fingerprint(), f.raw(), f.snippet(), f.snippetStartLine(),
                BaselineStatus.NEW, false, false, null, null, false, null);
    }

    @Test
    void hunkParsing_addedLinesOnly() {
        PrDiff d = pr(PATCH);
        assertThat(d.touches("A.java", 12, 12)).isTrue();
        assertThat(d.touches("A.java", 11, 11)).isFalse();
        assertThat(d.touches("A.java", 10, 11)).isFalse();
        assertThat(d.touches("A.java", 11, 13)).isTrue();
        assertThat(d.touches("B.java", 12, 12)).isFalse();
    }

    @Test
    void nullPatch_wholeFileTouched() {
        assertThat(pr(null).touches("A.java", 999, 999)).isTrue();
    }

    @Test
    void codeStyleNewOutsideDiff_notGating() {
        Finding f = asNew(finding("a", Category.CODE_STYLE, Severity.MAJOR, "A.java", 100));
        Finding out = scope.apply(List.of(f), pr(PATCH), Severity.MAJOR).get(0);
        assertThat(out.inDiff()).isFalse();
        assertThat(out.gating()).isFalse();
    }

    @Test
    void codeStyleNewInDiff_gating() {
        Finding f = asNew(finding("a", Category.CODE_STYLE, Severity.MAJOR, "A.java", 12));
        Finding out = scope.apply(List.of(f), pr(PATCH), Severity.MAJOR).get(0);
        assertThat(out.inDiff()).isTrue();
        assertThat(out.gating()).isTrue();
    }

    @Test
    void architectureNewOutsideDiff_gating() {
        Finding f = asNew(finding("a", Category.ARCHITECTURE, Severity.MAJOR, "A.java", 100));
        assertThat(scope.apply(List.of(f), pr(PATCH), Severity.MAJOR).get(0).gating()).isTrue();
    }

    @Test
    void securityMinorOutsideDiff_notGating_whenFailOnMajor() {
        Finding f = asNew(finding("a", Category.SECURITY, Severity.MINOR, "A.java", 100));
        assertThat(scope.apply(List.of(f), pr(PATCH), Severity.MAJOR).get(0).gating()).isFalse();
    }

    @Test
    void existingFinding_neverGating() {
        Finding n = asNew(finding("a", Category.SECURITY, Severity.BLOCKER, "A.java", 12));
        Finding f = new Finding(n.id(), n.fingerprint(), n.raw(), n.snippet(), 0, BaselineStatus.EXISTING,
                false, false, null, null, false, null);
        assertThat(scope.apply(List.of(f), pr(PATCH), Severity.MAJOR).get(0).gating()).isFalse();
    }

    @Test
    void pushRun_nothingGates() {
        Finding f = asNew(finding("a", Category.SECURITY, Severity.BLOCKER, "A.java", 12));
        Finding out = scope.apply(List.of(f), null, Severity.MAJOR).get(0);
        assertThat(out.gating()).isFalse();
        assertThat(out.inDiff()).isFalse();
    }

    @Test
    void dependencyAndContractGateOutsideDiff() {
        for (Category c : List.of(Category.DEPENDENCY, Category.CONTRACT)) {
            Finding f = asNew(finding("a", c, Severity.MAJOR, "pom.xml", 100));
            assertThat(scope.apply(List.of(f), pr(PATCH), Severity.MAJOR).get(0).gating()).as(c.name()).isTrue();
        }
    }

    @Test
    void formattingNewOutsideDiff_notGating() {
        Finding f = asNew(finding("a", Category.FORMATTING, Severity.MAJOR, "A.java", 100));
        assertThat(scope.apply(List.of(f), pr(PATCH), Severity.MAJOR).get(0).gating()).isFalse();
    }

    @Test
    void fileLevelFindingIsInDiffWhenItsFileChanged() {
        Finding changed = asNew(finding("a", Category.FORMATTING, Severity.MINOR, "A.java", 1));
        Finding unchanged = asNew(finding("b", Category.FORMATTING, Severity.MINOR, "B.java", 1));
        List<Finding> noLine = List.of(changed, unchanged).stream().map(f -> new Finding(f.id(), f.fingerprint(),
                new dev.qualitygate.shared.kernel.RawFinding("t", "R", null, Category.FORMATTING, Severity.MINOR,
                        f.raw().file(), null, null, "m", java.util.Map.of()), f.snippet(), 0, f.status(), false,
                false, null, null, false, null)).toList();
        List<Finding> out = scope.apply(noLine, pr(PATCH), Severity.MINOR);
        assertThat(out.get(0).inDiff()).isTrue();
        assertThat(out.get(0).gating()).isTrue();
        assertThat(out.get(1).inDiff()).isFalse();
        assertThat(out.get(1).gating()).isFalse();
    }
}
