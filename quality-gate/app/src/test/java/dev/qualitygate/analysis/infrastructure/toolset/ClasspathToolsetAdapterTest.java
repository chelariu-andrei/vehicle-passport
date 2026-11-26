package dev.qualitygate.analysis.infrastructure.toolset;

import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.shared.kernel.Toolset;
import org.junit.jupiter.api.Test;

class ClasspathToolsetAdapterTest {

    @Test
    void loadsEveryPinFromToolsetProperties() {
        Toolset t = new ClasspathToolsetAdapter().toolset();

        assertThat(t.version()).isNotBlank();
        for (String key : new String[] {"checkstyle.plugin", "checkstyle.engine", "pmd.plugin", "pmd.engine",
            "spotbugs.plugin", "spotbugs.engine", "findsecbugs"}) {
            assertThat(t.get(key)).as(key).matches("[0-9][0-9.]*");
        }
        assertThat(t.imageTag(25)).isEqualTo("qg-runner:25-" + t.version());
    }
}
