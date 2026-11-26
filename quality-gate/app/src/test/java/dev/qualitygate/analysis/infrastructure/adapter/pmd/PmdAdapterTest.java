package dev.qualitygate.analysis.infrastructure.adapter.pmd;

import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.Severity;
import dev.qualitygate.shared.kernel.ToolConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PmdAdapterTest {

    private static final Path FIXTURE = Path.of("src/test/resources/fixtures/pmd.xml");
    private final PmdAdapter adapter = new PmdAdapter();

    @TempDir
    Path tmp;

    @Test
    void parsesFixture_countAndFirstEntry() {
        List<RawFinding> findings = adapter.parse(List.of(FIXTURE), tmp, "server");

        assertThat(findings).hasSize(40);
        RawFinding first = findings.get(0);
        assertThat(first.tool()).isEqualTo("pmd");
        assertThat(first.rule()).isEqualTo("PreserveStackTrace");
        assertThat(first.ruleUrl()).isEqualTo(
                "https://docs.pmd-code.org/pmd-doc-7.29.0/pmd_rules_java_bestpractices.html#preservestacktrace");
        assertThat(first.file()).isEqualTo(
                "server/src/main/java/com/vehiclepassport/server/account/api/LegalResource.java");
        assertThat(first.line()).isEqualTo(44);
        assertThat(first.endLine()).isEqualTo(44);
        assertThat(first.severity()).isEqualTo(Severity.MAJOR);
        assertThat(first.category()).isEqualTo(Category.CODE_STYLE);
        assertThat(first.message()).startsWith("Thrown exception does not preserve the stack trace");
        assertThat(first.rawEntry()).containsEntry("priority", "2").containsEntry("ruleset", "Best Practices");
        assertThat(findings).filteredOn(f -> f.category() == Category.BUG).isNotEmpty();
    }

    @Test
    void priorityMapping() throws IOException {
        StringBuilder xml = new StringBuilder("<pmd><file name=\"/work/m/A.java\">");
        for (int p = 1; p <= 5; p++) {
            xml.append("<violation beginline=\"").append(p).append("\" endline=\"").append(p)
                    .append("\" priority=\"").append(p)
                    .append("\" rule=\"R").append(p).append("\" ruleset=\"Security\">msg ").append(p)
                    .append("</violation>");
        }
        xml.append("</file></pmd>");
        Path report = Files.writeString(tmp.resolve("pmd.xml"), xml);

        List<RawFinding> f = adapter.parse(List.of(report), tmp, "m");

        assertThat(f).extracting(RawFinding::severity).containsExactly(Severity.CRITICAL, Severity.MAJOR,
                Severity.MINOR, Severity.INFO, Severity.INFO);
        assertThat(f).extracting(RawFinding::category).containsOnly(Category.SECURITY);
        assertThat(f.get(0).ruleUrl()).isNull();
        assertThat(f.get(0).file()).isEqualTo("m/A.java");
    }

    @Test
    void enabledFollowsConfigAndGlob() {
        assertThat(adapter.enabled(cfg(true))).isTrue();
        assertThat(adapter.enabled(cfg(false))).isFalse();
        assertThat(adapter.tool()).isEqualTo("pmd");
        assertThat(adapter.reportGlobs()).containsExactly("target/pmd.xml");
    }

    private static QualityConfig cfg(boolean pmd) {
        return new QualityConfig(25, List.of("server"), Severity.MAJOR, false,
                new ToolConfig(true, "preset:default"), new ToolConfig(pmd, "preset:default"),
                null, true, List.of(), "", "h");
    }
}
