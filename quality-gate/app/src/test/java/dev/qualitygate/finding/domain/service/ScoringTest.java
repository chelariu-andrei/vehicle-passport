package dev.qualitygate.finding.domain.service;

import static dev.qualitygate.finding.domain.service.TestFindings.finding;
import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.Scores;
import dev.qualitygate.shared.kernel.Severity;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ScoringTest {

    private final Scoring scoring = new Scoring();

    @Test
    void scoring_exampleValues() {
        var all = List.of(
                finding("a", Category.CODE_STYLE, Severity.MAJOR),
                finding("b", Category.CODE_STYLE, Severity.MINOR),
                finding("c", Category.CODE_STYLE, Severity.MINOR));
        Scores s = scoring.score(all, 2.0, Set.of(Category.CODE_STYLE, Category.BUG));
        assertThat(s.byCategory()).containsEntry(Category.CODE_STYLE, 85).containsEntry(Category.BUG, 100);
        assertThat(s.byCategory()).doesNotContainKey(Category.SECURITY);
        assertThat(s.overall()).isEqualTo(93);
        assertThat(s.measured()).containsExactlyInAnyOrder(Category.CODE_STYLE, Category.BUG);
    }

    @Test
    void kloc_belowOne_clampedToOne() {
        var all = List.of(finding("a", Category.BUG, Severity.MAJOR));
        assertThat(scoring.score(all, 0.2, Set.of(Category.BUG)).byCategory()).containsEntry(Category.BUG, 80);
    }

    @Test
    void score_neverBelowZero() {
        var all = List.of(finding("a", Category.BUG, Severity.BLOCKER),
                finding("b", Category.BUG, Severity.BLOCKER));
        assertThat(scoring.score(all, 1, Set.of(Category.BUG)).byCategory()).containsEntry(Category.BUG, 0);
    }

    @Test
    void infoAndUnmeasuredCategoryFindings_ignored() {
        var all = List.of(finding("a", Category.BUG, Severity.INFO),
                finding("b", Category.SECURITY, Severity.BLOCKER));
        Scores s = scoring.score(all, 1, Set.of(Category.BUG));
        assertThat(s.byCategory()).containsOnlyKeys(Category.BUG).containsEntry(Category.BUG, 100);
    }
}
