package dev.qualitygate.github.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.CheckRendering;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateResult;
import dev.qualitygate.shared.kernel.GateSummary;
import dev.qualitygate.shared.kernel.Severity;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class CheckRendererTest {

    private final CheckRenderer renderer = new CheckRenderer();

    @Test
    void threeFindingExample_exactMarkdown() {
        CheckRendering r = renderer.render(CheckFixtures.summary(GateResult.FAILED), CheckFixtures.three(),
                List.of(), true, List.of(), CheckFixtures.FOOTER);

        assertThat(r.title()).isEqualTo("Quality Gate: FAILED");
        assertThat(r.conclusion()).isEqualTo("failure");
        assertThat(r.summary()).isEqualTo(String.join("\n",
                "**Quality Gate: FAILED**",
                "",
                "2 new findings (1 gating, 1 new outside diff)",
                "",
                "| Category | New | Existing | Fixed | Status |",
                "|---|---|---|---|---|",
                "| FORMATTING | - | - | - | not measured |",
                "| CODE_STYLE | - | - | - | not measured |",
                "| BUG | 1 | 1 | 0 | FAIL |",
                "| SECURITY | 1 | 0 | 0 | PASS |",
                "| ARCHITECTURE | - | - | - | not measured |",
                "| TESTING | - | - | - | not measured |",
                "| DEPENDENCY | - | - | - | not measured |",
                "| CONTRACT | - | - | - | not measured |",
                "",
                "**Overall score: 85**",
                "",
                "Baseline: base1 (merge-base of the PR)",
                "",
                "Config changes in this PR apply after merge.",
                "",
                "Full report: artifact quality-gate-report",
                ""));
        assertThat(r.annotations()).hasSize(2);
        assertThat(r.annotations().get(0).level()).isEqualTo("failure");
        assertThat(r.annotations().get(0).path()).isEqualTo("src/A.java");
        assertThat(r.annotations().get(1).level()).isEqualTo("warning");
    }

    @Test
    void prControlledText_cannotBreakTableOrInjectHtml() {
        GateSummary s = new GateSummary(GateResult.ERROR, "h", "b", "n|`<img src=x>`\n# h", null);
        CheckRendering r = renderer.render(s, List.of(), List.of(), false, List.of("boom <script>|\n[x](http://e)"),
                CheckFixtures.FOOTER);
        assertThat(r.summary()).doesNotContain("<img").doesNotContain("<script>").doesNotContain("[x](");
        assertThat(r.summary()).contains("&lt;img src=x&gt;").contains("\\|").contains("\\`");
        assertThat(r.summary()).doesNotContain("\n# h");
    }

    @Test
    void conclusionMapping() {
        assertThat(conclusion(GateResult.PASSED)).isEqualTo("success");
        assertThat(conclusion(GateResult.FAILED)).isEqualTo("failure");
        assertThat(conclusion(GateResult.ERROR)).isEqualTo("failure");
        assertThat(conclusion(GateResult.NO_BASELINE)).isEqualTo("neutral");
        assertThat(conclusion(GateResult.SKIPPED_FORK)).isEqualTo("neutral");
    }

    @Test
    void cappedAt500_noteInSummary() {
        List<Finding> many = new ArrayList<>();
        for (int i = 0; i < 600; i++) {
            many.add(CheckFixtures.finding("n" + i, Category.BUG, Severity.MAJOR, "src/F" + i + ".java", 1, "m",
                    BaselineStatus.NEW, true, false));
        }
        CheckRendering r = renderer.render(CheckFixtures.summary(GateResult.PASSED), many, List.of(), false,
                List.of(), CheckFixtures.FOOTER);
        assertThat(r.annotations()).hasSize(500);
        assertThat(r.summary()).contains("Showing 500 of 600 annotations");
    }

    private String conclusion(GateResult g) {
        return renderer.render(new GateSummary(g, "h", "b", "", null), List.of(), List.of(), false, List.of(), "f")
                .conclusion();
    }
}
