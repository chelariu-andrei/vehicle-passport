package dev.qualitygate.analysis.infrastructure.adapter.checkstyle;

import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.Severity;
import dev.qualitygate.shared.kernel.ToolConfig;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CheckstyleAdapterTest {

    private static final Path FIXTURE = Path.of("src/test/resources/fixtures/checkstyle-result.xml");
    private final CheckstyleAdapter adapter = new CheckstyleAdapter();

    @TempDir
    Path tmp;

    @Test
    void parsesFixture_countAndFirstEntry() {
        List<RawFinding> findings = adapter.parse(List.of(FIXTURE), tmp, "server");

        assertThat(findings).hasSize(27);
        RawFinding first = findings.get(0);
        assertThat(first.tool()).isEqualTo("checkstyle");
        assertThat(first.rule()).isEqualTo("IllegalCatch");
        assertThat(first.file()).isEqualTo(
                "server/src/main/java/com/vehiclepassport/server/account/application/service/AccountPurgeService.java");
        assertThat(first.line()).isEqualTo(35);
        assertThat(first.message()).isEqualTo("Catching 'RuntimeException' is not allowed.");
        assertThat(first.category()).isEqualTo(Category.CODE_STYLE);
        assertThat(first.severity()).isEqualTo(Severity.MINOR);
        assertThat(first.rawEntry()).containsEntry("source",
                "com.puppycrawl.tools.checkstyle.checks.coding.IllegalCatchCheck");
        assertThat(findings).filteredOn(f -> f.severity() == Severity.MAJOR).hasSize(11);
        assertThat(findings).filteredOn(f -> f.severity() == Severity.MINOR).hasSize(16);
    }

    @Test
    void severityMapping() throws IOException {
        Path report = write("""
                <checkstyle version="14.4.0"><file name="/work/m/A.java">
                <error line="1" message="e" severity="error" source="a.b.XCheck"/>
                <error line="2" message="w" severity="warning" source="a.b.YCheck"/>
                <error line="3" message="i" severity="info" source="a.b.ZCheck"/>
                </file></checkstyle>""");

        List<RawFinding> f = adapter.parse(List.of(report), tmp, "m");

        assertThat(f).extracting(RawFinding::severity)
                .containsExactly(Severity.MAJOR, Severity.MINOR, Severity.INFO);
        assertThat(f).extracting(RawFinding::rule).containsExactly("X", "Y", "Z");
    }

    @Test
    void absolutePath_madeRepoRelative() throws IOException {
        Path repo = tmp.resolve("repo");
        String host = repo.toAbsolutePath().toString().replace(File.separatorChar, '/');
        Path report = write("<checkstyle><file name=\"" + host + "/server/A.java\">"
                + "<error line=\"4\" message=\"m\" severity=\"error\" source=\"x.MethodLengthCheck\"/></file>"
                + "<file name=\"/workspaces/run-9/server/B.java\">"
                + "<error line=\"5\" message=\"m\" severity=\"error\" source=\"x.MethodLengthCheck\"/></file>"
                + "<file name=\"/work/server/C.java\">"
                + "<error line=\"6\" message=\"m\" severity=\"error\" source=\"x.MethodLengthCheck\"/></file>"
                + "</checkstyle>");

        List<RawFinding> f = adapter.parse(List.of(report), repo, "server");

        assertThat(f).extracting(RawFinding::file)
                .containsExactly("server/A.java", "server/B.java", "server/C.java");
        assertThat(f.get(0).rule()).isEqualTo("MethodLength");
    }

    @Test
    void enabledFollowsConfigAndGlob() {
        QualityConfig on = cfg(true);
        assertThat(adapter.enabled(on)).isTrue();
        assertThat(adapter.enabled(cfg(false))).isFalse();
        assertThat(adapter.tool()).isEqualTo("checkstyle");
        assertThat(adapter.reportGlobs()).containsExactly("target/checkstyle-result.xml");
    }

    private static QualityConfig cfg(boolean checkstyle) {
        return new QualityConfig(25, List.of("server"), Severity.MAJOR, false,
                new ToolConfig(checkstyle, "preset:default"), new ToolConfig(true, "preset:default"),
                null, true, List.of(), "", "h");
    }

    private Path write(String xml) throws IOException {
        return Files.writeString(Files.createTempFile(tmp, "r", ".xml"), xml);
    }
}
