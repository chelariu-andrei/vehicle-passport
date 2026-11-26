package dev.qualitygate.ci.infrastructure.output;

import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.github.domain.service.CheckFixtures;
import dev.qualitygate.github.domain.service.CheckRenderer;
import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.CheckRendering;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateResult;
import dev.qualitygate.shared.kernel.Severity;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CheckRunPayloadsTest {

    private static CheckRendering render(int n, GateResult gate) {
        List<Finding> fs = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            fs.add(CheckFixtures.finding("n" + i, Category.BUG, Severity.MAJOR, "src/F" + i + ".java", 1, "m",
                    BaselineStatus.NEW, true, false));
        }
        return new CheckRenderer().render(CheckFixtures.summary(gate), fs, List.of(), false, List.of(), "f");
    }

    @SuppressWarnings("unchecked")
    private static List<Object> annotations(Map<String, Object> payload) {
        return (List<Object>) ((Map<String, Object>) payload.get("output")).get("annotations");
    }

    @SuppressWarnings("unchecked")
    @Test
    void batchesOf50_cap500_noteWhenCapped() {
        CheckRendering r = render(120, GateResult.FAILED);
        Map<String, Map<String, Object>> p = CheckRunPayloads.payloads(r, "head1");

        assertThat(p.keySet()).containsExactly("create.json", "update-1.json", "update-2.json", "update-3.json",
                "final.json");
        assertThat(p.get("create.json")).containsEntry("name", "Quality Gate (CI)").containsEntry("head_sha", "head1")
                .containsEntry("status", "in_progress").doesNotContainKey("conclusion");
        assertThat(annotations(p.get("update-1.json"))).hasSize(50);
        assertThat(annotations(p.get("update-2.json"))).hasSize(50);
        assertThat(annotations(p.get("update-3.json"))).hasSize(20);
        for (String k : List.of("update-1.json", "update-2.json", "update-3.json", "final.json")) {
            Map<String, Object> out = (Map<String, Object>) p.get(k).get("output");
            assertThat(out.get("title")).isEqualTo("Quality Gate: FAILED");
            assertThat(out.get("summary")).isEqualTo(r.summary());
        }
        assertThat(p.get("final.json")).containsEntry("conclusion", "failure").containsEntry("status", "completed");
        assertThat(p.get("update-1.json")).doesNotContainKey("conclusion");

        Map<String, Map<String, Object>> big = CheckRunPayloads.payloads(render(600, GateResult.FAILED), "h");
        int total = big.entrySet().stream().filter(e -> e.getKey().startsWith("update-"))
                .mapToInt(e -> annotations(e.getValue()).size()).sum();
        assertThat(total).isEqualTo(500);
        assertThat(big).hasSize(12);
        assertThat(((Map<String, Object>) big.get("final.json").get("output")).get("summary").toString())
                .contains("Showing 500 of 600 annotations");
    }

    @Test
    void conclusionMapping() {
        assertThat(CheckRunPayloads.payloads(render(0, GateResult.PASSED), "h").get("final.json"))
                .containsEntry("conclusion", "success");
        assertThat(CheckRunPayloads.payloads(render(0, GateResult.ERROR), "h").get("final.json"))
                .containsEntry("conclusion", "failure");
        assertThat(CheckRunPayloads.payloads(render(0, GateResult.NO_BASELINE), "h").get("final.json"))
                .containsEntry("conclusion", "neutral");
        assertThat(CheckRunPayloads.payloads(render(0, GateResult.SKIPPED_FORK), "h").get("final.json"))
                .containsEntry("conclusion", "neutral");
    }
}
