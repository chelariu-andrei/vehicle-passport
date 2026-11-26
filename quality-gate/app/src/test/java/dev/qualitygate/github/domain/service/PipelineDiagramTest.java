package dev.qualitygate.github.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateResult;
import dev.qualitygate.shared.kernel.GateSummary;
import dev.qualitygate.shared.kernel.Severity;
import java.util.List;
import org.junit.jupiter.api.Test;

class PipelineDiagramTest {

    private final PipelineDiagram diagram = new PipelineDiagram();

    @Test
    void failedRunShowsCountsGateAndCategoryStatus() {
        String md = diagram.render(CheckFixtures.summary(GateResult.FAILED), CheckFixtures.three(), List.of(),
                List.of(), "note");

        assertThat(md).contains("```mermaid", "flowchart LR", "Gate: FAILED", "score 85",
                "2 new, 1 existing, 0 fixed", "1 gating, 1 outside the diff", "BUG: FAIL", "SECURITY: PASS",
                "CODE_STYLE: not measured", "note");
        assertThat(md).contains("| yes | CRITICAL | BUG | src/A.java:10 |");
    }

    @Test
    void notEvaluatedRunHasNoCategoryBlock() {
        GateSummary s = new GateSummary(GateResult.ERROR, "abcdef1234", null, "build failed", null);

        String md = diagram.render(s, List.of(), List.of(), List.of("boom"), "");

        assertThat(md).contains("Gate: ERROR", "not evaluated", "abcdef1", ":::fail", "Errors: 1")
                .doesNotContain("subgraph");
    }

    @Test
    void prControlledTextCannotBreakTheDiagramOrTable() {
        Finding evil = CheckFixtures.finding("e", Category.BUG, Severity.MAJOR, "src/X.java", 3,
                "```\n| x | y |\n@user <script>", BaselineStatus.NEW, true, true);

        String md = diagram.render(CheckFixtures.summary(GateResult.FAILED), List.of(evil), List.of(), List.of(), "");

        long fences = md.lines().filter(l -> l.startsWith("```")).count();
        assertThat(fences).isEqualTo(2);
        assertThat(md).doesNotContain("<script>").doesNotContain("@user");
    }

    @Test
    void shaThatIsNotHexIsNotInterpolated() {
        GateSummary s = new GateSummary(GateResult.PASSED, "x\"]:::ok\n  evil", "base", "n",
                CheckFixtures.summary(GateResult.PASSED).scores());

        String md = diagram.render(s, List.of(), List.of(), List.of(), "");

        assertThat(md).doesNotContain("evil").contains("unknown");
    }
}
