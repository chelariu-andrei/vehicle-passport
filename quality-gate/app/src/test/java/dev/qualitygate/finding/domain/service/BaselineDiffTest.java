package dev.qualitygate.finding.domain.service;

import static dev.qualitygate.finding.domain.service.TestFindings.finding;
import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.ChangedFile;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.PrDiff;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.Severity;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BaselineDiffTest {

    private final BaselineDiff diff = new BaselineDiff();

    @Test
    void classify_setsNewAndExisting() {
        Finding a = finding("a", Category.BUG, Severity.MAJOR);
        Finding b = finding("b", Category.BUG, Severity.MAJOR);
        List<Finding> out = diff.classify(List.of(a, b), Set.of("a"));
        assertThat(out).extracting(Finding::status)
                .containsExactly(BaselineStatus.EXISTING, BaselineStatus.NEW);
    }

    @Test
    void fixed_isBaseNotInHead() {
        Finding a = finding("a", Category.BUG, Severity.MAJOR);
        Finding b = finding("b", Category.BUG, Severity.MAJOR);
        assertThat(diff.fixed(List.of(a, b), Set.of("a"))).containsExactly(b);
    }

    @Test
    void renamedFile_findingStaysExisting() {
        PrDiff pr = new PrDiff(List.of(new ChangedFile("New.java", "Old.java", "@@ -1 +1 @@\n-x\n+x")));
        List<String> lines = List.of("int x = 1;");
        Fingerprinter fp = new Fingerprinter();
        // caller re-fingerprints base findings with the head path
        String basePath = pr.renames().getOrDefault("Old.java", "Old.java");
        RawFinding remapped = new RawFinding("t", "R", null, Category.BUG, Severity.MAJOR, basePath, 1, 1,
                "m", Map.of());
        String baseFp = fp.fingerprints(List.of(remapped), p -> lines).get(0);
        RawFinding headRaw = new RawFinding("t", "R", null, Category.BUG, Severity.MAJOR, "New.java", 1, 1,
                "m", Map.of());
        String headFp = fp.fingerprints(List.of(headRaw), p -> lines).get(0);
        assertThat(pr.renames()).containsEntry("Old.java", "New.java");
        List<Finding> out = diff.classify(List.of(finding(headFp, Category.BUG, Severity.MAJOR, "New.java", 1)),
                Set.of(baseFp));
        assertThat(out.get(0).status()).isEqualTo(BaselineStatus.EXISTING);
    }
}
