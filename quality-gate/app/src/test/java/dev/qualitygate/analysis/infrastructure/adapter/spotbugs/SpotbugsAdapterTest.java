package dev.qualitygate.analysis.infrastructure.adapter.spotbugs;

import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.Severity;
import dev.qualitygate.shared.kernel.SpotbugsConfig;
import dev.qualitygate.shared.kernel.ToolConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SpotbugsAdapterTest {

    private static final Path FIXTURE = Path.of("src/test/resources/fixtures/spotbugsXml.xml");
    private final SpotbugsAdapter adapter = new SpotbugsAdapter();

    @TempDir
    Path tmp;

    @Test
    void parsesFixture_countAndFirstEntry() {
        List<RawFinding> findings = adapter.parse(List.of(FIXTURE), tmp, "server");

        assertThat(findings).hasSize(40);
        RawFinding first = findings.get(0);
        assertThat(first.tool()).isEqualTo("spotbugs");
        assertThat(first.rule()).isEqualTo("EI_EXPOSE_REP");
        assertThat(first.severity()).isEqualTo(Severity.INFO);
        assertThat(first.category()).isEqualTo(Category.BUG);
        assertThat(first.file()).isEqualTo(
                "server/src/main/java/com/vehiclepassport/server/account/api/dto/AccountExportResponse.java");
        assertThat(first.line()).isEqualTo(7);
        assertThat(first.message()).contains("may expose internal representation");
        assertThat(first.rawEntry()).containsEntry("rank", "18").containsEntry("type", "EI_EXPOSE_REP");
    }

    @Test
    void securityBugs_fromFixture() {
        List<RawFinding> security = adapter.parse(List.of(FIXTURE), tmp, "server").stream()
                .filter(f -> f.category() == Category.SECURITY).toList();

        assertThat(security).extracting(RawFinding::rule)
                .containsExactly("IMPROPER_UNICODE", "MODIFICATION_AFTER_VALIDATION");
        assertThat(security.get(0).file()).endsWith("account/application/service/LegalService.java");
        assertThat(security.get(0).line()).isEqualTo(43);
    }

    @Test
    void rankAndCategoryMapping() throws IOException {
        Path report = Files.writeString(tmp.resolve("sb.xml"), "<BugCollection>"
                + bug("A", 1, "CORRECTNESS") + bug("B", 4, "STYLE") + bug("C", 5, "BAD_PRACTICE")
                + bug("D", 9, "SECURITY") + bug("E", 10, "PERFORMANCE") + bug("F", 14, "MT_CORRECTNESS")
                + bug("G", 15, "MALICIOUS_CODE") + bug("H", 20, "I18N") + "</BugCollection>");

        List<RawFinding> f = adapter.parse(List.of(report), tmp, "m");

        assertThat(f).extracting(RawFinding::severity).containsExactly(Severity.CRITICAL, Severity.CRITICAL,
                Severity.MAJOR, Severity.MAJOR, Severity.MINOR, Severity.MINOR, Severity.INFO, Severity.INFO);
        assertThat(f).extracting(RawFinding::category).containsExactly(Category.BUG, Category.CODE_STYLE,
                Category.CODE_STYLE, Category.SECURITY, Category.BUG, Category.BUG, Category.BUG, Category.BUG);
    }

    @Test
    void sourcepath_resolvedAgainstModuleSourceDir() throws IOException {
        Path report = Files.writeString(tmp.resolve("sb.xml"), "<BugCollection>" + bug("A", 3, "STYLE")
                + "</BugCollection>");

        assertThat(adapter.parse(List.of(report), tmp, "svc/api").get(0).file())
                .isEqualTo("svc/api/src/main/java/p/q/A.java");
        assertThat(adapter.parse(List.of(report), tmp, ".").get(0).file())
                .isEqualTo("src/main/java/p/q/A.java");
    }

    @Test
    void enabledFollowsConfigAndGlob() {
        assertThat(adapter.enabled(cfg(true))).isTrue();
        assertThat(adapter.enabled(cfg(false))).isFalse();
        assertThat(adapter.tool()).isEqualTo("spotbugs");
        assertThat(adapter.reportGlobs()).containsExactly("target/spotbugsXml.xml");
    }

    private static String bug(String type, int rank, String category) {
        return "<BugInstance category=\"" + category + "\" rank=\"" + rank + "\" priority=\"2\" type=\"" + type
                + "\"><LongMessage>" + type + " long</LongMessage>"
                + "<Class classname=\"p.q.A\" primary=\"true\">"
                + "<SourceLine sourcepath=\"p/q/A.java\" start=\"1\" end=\"9\"/></Class>"
                + "<SourceLine classname=\"p.q.A\" primary=\"true\" sourcepath=\"p/q/A.java\" start=\"5\" end=\"6\"/>"
                + "</BugInstance>";
    }

    private static QualityConfig cfg(boolean spotbugs) {
        return new QualityConfig(25, List.of("server"), Severity.MAJOR, false,
                new ToolConfig(true, "preset:default"), new ToolConfig(true, "preset:default"),
                new SpotbugsConfig(spotbugs, true, "medium"), true, List.of(), "", "h");
    }
}
