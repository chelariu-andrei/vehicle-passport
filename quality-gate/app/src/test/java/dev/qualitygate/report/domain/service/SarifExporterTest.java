package dev.qualitygate.report.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.github.domain.service.CheckFixtures;
import dev.qualitygate.shared.kernel.GateResult;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SarifExporterTest {

    @SuppressWarnings("unchecked")
    @Test
    void exportsNewAndExisting_withPartialFingerprintsRulesAndRepoRelativeLocations() {
        Map<String, Object> sarif = new SarifExporter().export(CheckFixtures.three(),
                CheckFixtures.summary(GateResult.FAILED));

        assertThat(sarif.get("version")).isEqualTo("2.1.0");
        Map<String, Object> run = ((List<Map<String, Object>>) sarif.get("runs")).get(0);
        List<Map<String, Object>> results = (List<Map<String, Object>>) run.get("results");
        assertThat(results).hasSize(3);
        Map<String, Object> first = results.get(0);
        assertThat(first.get("ruleId")).isEqualTo("spotbugs/RULE_f1");
        assertThat(first.get("level")).isEqualTo("error");
        assertThat((Map<String, Object>) first.get("partialFingerprints"))
                .containsEntry("qualityGate/v1", "f1");
        Map<String, Object> phys = (Map<String, Object>) ((Map<String, Object>) ((List<?>) first.get("locations"))
                .get(0)).get("physicalLocation");
        assertThat(((Map<String, Object>) phys.get("artifactLocation")).get("uri")).isEqualTo("src/A.java");
        assertThat(((Map<String, Object>) phys.get("region")).get("startLine")).isEqualTo(10);
        assertThat(results.get(1).get("level")).isEqualTo("note");
        assertThat(results.get(2).get("level")).isEqualTo("warning");
        Map<String, Object> driver = (Map<String, Object>) ((Map<String, Object>) run.get("tool")).get("driver");
        assertThat((List<?>) driver.get("rules")).hasSize(3);
    }
}
