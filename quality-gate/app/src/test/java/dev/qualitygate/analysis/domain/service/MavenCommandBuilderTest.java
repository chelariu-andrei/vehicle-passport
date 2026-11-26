package dev.qualitygate.analysis.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.Severity;
import dev.qualitygate.shared.kernel.SpotbugsConfig;
import dev.qualitygate.shared.kernel.ToolConfig;
import dev.qualitygate.shared.kernel.Toolset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MavenCommandBuilderTest {

    private static final String WORK = "/workspaces/run-1";

    private static final Toolset TOOLSET = new Toolset("7", Map.of(
            "checkstyle.plugin", "3.6.0",
            "checkstyle.engine", "12.1.2",
            "pmd.plugin", "3.28.0",
            "pmd.engine", "7.29.0",
            "spotbugs.plugin", "4.10.5.0",
            "spotbugs.engine", "4.10.5",
            "findsecbugs", "1.14.0",
            "cyclonedx.plugin", "2.9.3"));

    private final MavenCommandBuilder builder = new MavenCommandBuilder();

    private static QualityConfig config(ToolConfig checkstyle, ToolConfig pmd, SpotbugsConfig spotbugs) {
        return new QualityConfig(25, List.of("server"), Severity.MAJOR, false, checkstyle, pmd, spotbugs, true,
                List.of(), "", "hash");
    }

    private static QualityConfig allEnabled() {
        return config(new ToolConfig(true, "preset:default"), new ToolConfig(true, "preset:default"),
                new SpotbugsConfig(true, true, "medium"));
    }

    @Test
    void allEnabled_containsPinnedGoalsAndSafetyFlags() {
        List<String> argv = builder.build(allEnabled(), "server", TOOLSET, WORK);

        assertThat(argv.getFirst()).isEqualTo("mvn");
        assertThat(argv).contains("-B", "-ntp", "-DskipITs", "-Dmaven.test.failure.ignore=true", "verify",
                "org.apache.maven.plugins:maven-checkstyle-plugin:3.6.0:check",
                "org.apache.maven.plugins:maven-pmd-plugin:3.28.0:pmd",
                "com.github.spotbugs:spotbugs-maven-plugin:4.10.5.0:spotbugs",
                "-Dcheckstyle.failOnViolation=false",
                "-Dcheckstyle.config.location=/qg/presets/default/checkstyle.xml",
                "-Dspotbugs.failOnError=false",
                "-Dspotbugs.xmlOutput=true",
                "-Dspotbugs.threshold=Medium",
                "-DtargetJdk=25");
        assertThat(String.join(" ", argv)).contains("-f server/pom.xml")
                .contains("-s " + WORK + "/.qg/settings.xml");
        // goals come after verify so they see compiled classes
        assertThat(argv.indexOf("verify"))
                .isLessThan(argv.indexOf("com.github.spotbugs:spotbugs-maven-plugin:4.10.5.0:spotbugs"));

        String settings = builder.settingsXml(allEnabled(), TOOLSET, WORK);
        assertThat(settings)
                .contains("<qg.plugin.checkstyle.dependencies>com.puppycrawl.tools:checkstyle:12.1.2<")
                .contains("net.sourceforge.pmd:pmd-java:7.29.0")
                .contains("<qg.plugin.pmd.config.rulesets>/qg/presets/default/pmd-ruleset.xml<")
                .contains("findsecbugs-plugin-1.14.0.jar")
                .contains("<activeProfile>qg</activeProfile>");
    }

    @Test
    void disabledTools_omitted() {
        QualityConfig cfg = config(new ToolConfig(false, "preset:default"), new ToolConfig(false, "preset:default"),
                new SpotbugsConfig(false, true, "medium"));

        List<String> argv = builder.build(cfg, "server", TOOLSET, WORK);

        assertThat(argv).contains("verify", "-Dmaven.test.failure.ignore=true");
        assertThat(String.join(" ", argv)).doesNotContain("checkstyle").doesNotContain("pmd")
                .doesNotContain("spotbugs");
        assertThat(builder.settingsXml(cfg, TOOLSET, WORK)).doesNotContain("qg.plugin.").doesNotContain("findsecbugs");
    }

    @Test
    void repoPathCheckstyle_mapsUnderWork() {
        QualityConfig cfg = config(new ToolConfig(true, "config/checkstyle.xml"),
                new ToolConfig(true, "config/pmd.xml"), new SpotbugsConfig(true, false, "high"));

        List<String> argv = builder.build(cfg, "server", TOOLSET, WORK);

        assertThat(argv).contains("-Dcheckstyle.config.location=" + WORK + "/config/checkstyle.xml");
        assertThat(builder.settingsXml(cfg, TOOLSET, WORK))
                .contains("<qg.plugin.pmd.config.rulesets>" + WORK + "/config/pmd.xml<");
    }

    @Test
    void findsecbugsOff_noPluginInSettings() {
        QualityConfig cfg = config(new ToolConfig(true, "preset:default"), new ToolConfig(true, "preset:default"),
                new SpotbugsConfig(true, false, "medium"));

        String settings = builder.settingsXml(cfg, TOOLSET, WORK);

        assertThat(settings).doesNotContain("findsecbugs").doesNotContain("spotbugs.pluginList");
        assertThat(String.join(" ", builder.build(cfg, "server", TOOLSET, WORK))).doesNotContain("findsecbugs")
                .contains("com.github.spotbugs:spotbugs-maven-plugin:4.10.5.0:spotbugs");
    }

    @Test
    void enabledTools_cannotBeSkippedByPomProperties() {
        // user properties beat <properties> of the PR's pom (e.g. <checkstyle.skip>true</checkstyle.skip>)
        List<String> argv = builder.build(allEnabled(), "server", TOOLSET, WORK);

        assertThat(argv).contains("-Dcheckstyle.skip=false", "-Dpmd.skip=false", "-Dspotbugs.skip=false",
                "-DskipTests=false", "-Dmaven.test.skip=false", "-Dmaven.test.skip.exec=false");
        assertThat(argv.indexOf("-Dcheckstyle.skip=false")).isLessThan(argv.indexOf("verify"));
    }

    @Test
    void enabledTools_skipForcedOffInPluginConfiguration() {
        // explicit <configuration><skip>true</skip> in the pom is beaten only by the model override (qg-maven-ext)
        String settings = builder.settingsXml(allEnabled(), TOOLSET, WORK);

        assertThat(settings).contains("<qg.plugin.checkstyle.config.skip>false<")
                .contains("<qg.plugin.pmd.config.skip>false<")
                .contains("<qg.plugin.spotbugs.config.skip>false<");
    }

    @Test
    void disabledTools_noSkipOverrides() {
        QualityConfig cfg = config(new ToolConfig(false, "preset:default"), new ToolConfig(false, "preset:default"),
                new SpotbugsConfig(false, true, "medium"));

        assertThat(builder.build(cfg, "server", TOOLSET, WORK)).doesNotContain("-Dcheckstyle.skip=false",
                "-Dpmd.skip=false", "-Dspotbugs.skip=false");
    }

    @Test
    void rootModule_usesRootPom() {
        List<String> argv = builder.build(allEnabled(), ".", TOOLSET, WORK);

        assertThat(String.join(" ", argv)).contains("-f pom.xml");
    }

    private static QualityConfig withDependencies(boolean enabled) {
        return new QualityConfig(25, List.of("server"), Severity.MAJOR, false, new ToolConfig(false, "preset:default"),
                new ToolConfig(false, "preset:default"), new SpotbugsConfig(false, false, "medium"), false,
                dev.qualitygate.shared.kernel.FormattingConfig.OFF, new ToolConfig(enabled, ""),
                dev.qualitygate.shared.kernel.ContractConfig.OFF, List.of(), "", "hash");
    }

    @Test
    void addsCycloneDxMakeAggregateBom() {
        List<String> argv = builder.build(withDependencies(true), "server", TOOLSET, WORK);

        assertThat(argv).contains("org.cyclonedx:cyclonedx-maven-plugin:2.9.3:makeAggregateBom",
                "-DoutputFormat=json", "-DoutputName=bom", "-Dcyclonedx.skip=false");
        // the BOM is written to <module>/target/bom.json, which osv-scanner reads
        assertThat(argv.indexOf("verify"))
                .isLessThan(argv.indexOf("org.cyclonedx:cyclonedx-maven-plugin:2.9.3:makeAggregateBom"));
    }

    @Test
    void noCycloneDxWhenDependenciesOff() {
        assertThat(String.join(" ", builder.build(withDependencies(false), "server", TOOLSET, WORK)))
                .doesNotContain("cyclonedx");
    }
}
