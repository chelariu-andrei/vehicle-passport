package dev.qualitygate.analysis.infrastructure.adapter.archunit;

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

class ArchUnitAdapterTest {

    private static final Path FIXTURE = Path.of("src/test/resources/fixtures/surefire-ArchitectureTest.xml");
    private static final String MAPPER = "server/src/main/java/com/vehiclepassport/server/vehicle/api/mapper/"
            + "VehicleDtoMapper.java";
    private final ArchUnitAdapter adapter = new ArchUnitAdapter();

    @TempDir
    Path tmp;

    @Test
    void parsesFixtureViolations() {
        List<RawFinding> findings = adapter.parse(List.of(FIXTURE), tmp, "server");

        assertThat(findings).hasSize(2);
        RawFinding first = findings.get(0);
        assertThat(first.tool()).isEqualTo("archunit");
        assertThat(first.rule()).isEqualTo("no classes that reside in a package '..api..' should depend on classes "
                + "that reside in any package ['..infrastructure..', '..application.port.out..']");
        assertThat(first.severity()).isEqualTo(Severity.MAJOR);
        assertThat(first.category()).isEqualTo(Category.ARCHITECTURE);
        assertThat(first.file()).isEqualTo(MAPPER);
        assertThat(first.line()).isEqualTo(61);
        assertThat(first.message()).contains("VehicleDtoMapper.isPersistent").contains("VehicleEntity");
        assertThat(findings.get(1).rule()).startsWith("no classes that reside outside of package");
        assertThat(findings.get(1).file()).isEqualTo(MAPPER);
        assertThat(adapter.countTestFailures(List.of(FIXTURE))).isZero();
    }

    @Test
    void locationResolvedAgainstExistingSourceFile() throws IOException {
        Path src = tmp.resolve("server/src/main/java/com/vehiclepassport/server/vehicle/api/mapper");
        Files.createDirectories(src);
        Files.writeString(src.resolve("VehicleDtoMapper.java"), "class VehicleDtoMapper {}");

        assertThat(adapter.parse(List.of(FIXTURE), tmp, "server")).extracting(RawFinding::file)
                .containsOnly(MAPPER);
    }

    @Test
    void violationWithoutLocation_fileNull() throws IOException {
        Path report = suite("""
                <testcase name="r1" classname="ArchitectureTest">
                  <failure message="Architecture Violation [Priority: MEDIUM] - Rule 'classes should be x' was violated (2 times):&#10;Class &lt;a.b.C&gt; does not have x&#10;Method &lt;a.b.D.m()&gt; calls y in (D.java:7)" type="java.lang.AssertionError"/>
                </testcase>""");

        List<RawFinding> f = adapter.parse(List.of(report), tmp, "m");

        assertThat(f).hasSize(2);
        assertThat(f.get(0).rule()).isEqualTo("classes should be x");
        assertThat(f.get(0).file()).isNull();
        assertThat(f.get(0).line()).isNull();
        assertThat(f.get(0).message()).isEqualTo("Class <a.b.C> does not have x");
        assertThat(f.get(1).file()).isEqualTo("m/src/main/java/a/b/D.java");
        assertThat(f.get(1).line()).isEqualTo(7);
    }

    @Test
    void nonArchFailures_ignoredButCounted() throws IOException {
        Path report = suite("""
                <testcase name="t1" classname="FooTest"><failure message="expected 1 but was 2"/></testcase>
                <testcase name="t2" classname="FooTest"><error message="boom" type="java.lang.IllegalStateException"/></testcase>
                <testcase name="t3" classname="FooTest"/>
                <testcase name="r1" classname="ArchitectureTest">
                  <failure message="Architecture Violation [Priority: MEDIUM] - Rule 'r' was violated (1 times):&#10;Class &lt;a.B&gt; bad in (B.java:3)"/>
                </testcase>""");

        assertThat(adapter.parse(List.of(report), tmp, "m")).hasSize(1);
        assertThat(adapter.countTestFailures(List.of(report))).isEqualTo(2);
    }

    @Test
    void bodyFallback_parsedWhenMessageLacksMarker() throws IOException {
        Path report = suite("<testcase name=\"r1\" classname=\"ArchitectureTest\">"
                + "<failure message=\"see stack trace\" type=\"java.lang.AssertionError\">"
                + "java.lang.AssertionError: Architecture Violation [Priority: MEDIUM] - Rule 'body rule' was violated (1 times):\n"
                + "Method &lt;a.b.E.m()&gt; calls z in (E.java:9)\n"
                + "\tat com.tngtech.archunit.lang.ArchRule$Assertions.check(ArchRule.java:86)\n"
                + "</failure></testcase>");

        List<RawFinding> f = adapter.parse(List.of(report), tmp, "m");

        assertThat(f).hasSize(1);
        assertThat(f.get(0).rule()).isEqualTo("body rule");
        assertThat(f.get(0).file()).isEqualTo("m/src/main/java/a/b/E.java");
        assertThat(f.get(0).line()).isEqualTo(9);
        assertThat(adapter.countTestFailures(List.of(report))).isZero();
    }

    @Test
    void enabledFollowsConfigAndGlob() {
        assertThat(adapter.enabled(cfg(true))).isTrue();
        assertThat(adapter.enabled(cfg(false))).isFalse();
        assertThat(adapter.tool()).isEqualTo("archunit");
        assertThat(adapter.reportGlobs()).containsExactly("target/surefire-reports/TEST-*.xml");
    }

    private Path suite(String cases) throws IOException {
        return Files.writeString(Files.createTempFile(tmp, "TEST-", ".xml"),
                "<testsuite name=\"s\" tests=\"4\">" + cases + "</testsuite>");
    }

    private static QualityConfig cfg(boolean architecture) {
        return new QualityConfig(25, List.of("server"), Severity.MAJOR, false,
                new ToolConfig(true, "preset:default"), new ToolConfig(true, "preset:default"),
                null, architecture, List.of(), "", "h");
    }
}
