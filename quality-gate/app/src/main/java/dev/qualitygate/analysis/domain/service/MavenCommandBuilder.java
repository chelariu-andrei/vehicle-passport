package dev.qualitygate.analysis.domain.service;

import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.SpotbugsConfig;
import dev.qualitygate.shared.kernel.ToolConfig;
import dev.qualitygate.shared.kernel.Toolset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Builds the Maven invocation run inside the runner image (spec §5.4) without touching any repo file.
 *
 * <p>Plugin parameters that have a user property go on the command line. What has none (engine dependencies of the
 * Checkstyle/PMD/SpotBugs plugins, PMD {@code rulesets}) goes into the profile of the generated
 * {@code <workDir>/.qg/settings.xml} as {@code qg.plugin.<id>.*} properties. The {@code qg-maven-ext} core extension
 * baked into the image (runner/ext) applies them to the in-memory project model; FindSecBugs is passed as
 * {@code spotbugs.pluginList}.
 *
 * <p>Report locations relative to the module: {@code target/checkstyle-result.xml}, {@code target/pmd.xml},
 * {@code target/spotbugsXml.xml}, {@code target/surefire-reports/TEST-*.xml}.
 */
public final class MavenCommandBuilder {

    public static final String SETTINGS_RELATIVE_PATH = ".qg/settings.xml";
    /** Bundled presets, read-only in the image. */
    public static final String PRESETS_ROOT = "/qg/presets";
    /** Read-only Maven repository pre-seeded at image build, chained behind the cache volume. */
    public static final String SEED_REPOSITORY = "/opt/qg-m2";

    private static final String PRESET_PREFIX = "preset:";
    private static final String CHECKSTYLE_PLUGIN = "org.apache.maven.plugins:maven-checkstyle-plugin";
    private static final String PMD_PLUGIN = "org.apache.maven.plugins:maven-pmd-plugin";
    private static final String SPOTBUGS_PLUGIN = "com.github.spotbugs:spotbugs-maven-plugin";
    private static final String CYCLONEDX_PLUGIN = "org.cyclonedx:cyclonedx-maven-plugin";
    private static final List<String> PMD_MODULES = List.of("pmd-core", "pmd-java", "pmd-javascript", "pmd-jsp");

    public List<String> build(QualityConfig cfg, String module, Toolset toolset, String workDir) {
        String work = trimSlash(workDir);
        List<String> argv = new ArrayList<>(List.of(
                "mvn", "-B", "-ntp",
                "-s", work + "/" + SETTINGS_RELATIVE_PATH,
                "-f", modulePom(module),
                "-Dmaven.repo.local.tail=" + SEED_REPOSITORY,
                "-DskipITs",
                "-Dmaven.test.failure.ignore=true",
                // User properties beat the <properties> of the analyzed pom, so a pull request cannot switch the
                // analysis off with e.g. <checkstyle.skip>true</checkstyle.skip>. An explicit <skip> in a plugin's
                // <configuration> is overridden through qg.plugin.<id>.config.skip in the settings profile.
                "-DskipTests=false",
                "-Dmaven.test.skip=false",
                "-Dmaven.test.skip.exec=false"));
        List<String> goals = new ArrayList<>(List.of("verify"));

        if (cfg.checkstyle().enabled()) {
            argv.add("-Dcheckstyle.skip=false");
            argv.add("-Dcheckstyle.config.location=" + configPath(cfg.checkstyle(), "checkstyle.xml", work));
            argv.add("-Dcheckstyle.failOnViolation=false");
            argv.add("-Dcheckstyle.consoleOutput=false");
            argv.add("-Dcheckstyle.output.format=xml");
            argv.add("-Dcheckstyle.includeResources=false");
            argv.add("-Dcheckstyle.includeTestResources=false");
            goals.add(CHECKSTYLE_PLUGIN + ":" + toolset.get("checkstyle.plugin") + ":check");
        }
        if (cfg.pmd().enabled()) {
            argv.add("-Dpmd.skip=false");
            argv.add("-DtargetJdk=" + cfg.javaVersion());
            argv.add("-Dformat=xml");
            argv.add("-Dpmd.failOnViolation=false");
            argv.add("-DlinkXRef=false");
            goals.add(PMD_PLUGIN + ":" + toolset.get("pmd.plugin") + ":pmd");
        }
        SpotbugsConfig spotbugs = cfg.spotbugs();
        if (spotbugs.enabled()) {
            argv.add("-Dspotbugs.skip=false");
            argv.add("-Dspotbugs.xmlOutput=true");
            argv.add("-Dspotbugs.failOnError=false");
            argv.add("-Dspotbugs.threshold=" + threshold(spotbugs.threshold()));
            argv.add("-Dspotbugs.maxHeap=1024");
            goals.add(SPOTBUGS_PLUGIN + ":" + toolset.get("spotbugs.plugin") + ":spotbugs");
        }
        if (cfg.dependencies() != null && cfg.dependencies().enabled()) {
            // The SBOM (target/bom.json) is what osv-scanner reads after Maven. A user property beats a <skip> in the
            // analyzed pom's properties.
            argv.add("-Dcyclonedx.skip=false");
            argv.add("-DoutputFormat=json");
            argv.add("-DoutputName=bom");
            goals.add(CYCLONEDX_PLUGIN + ":" + toolset.get("cyclonedx.plugin") + ":makeAggregateBom");
        }
        argv.addAll(goals);
        return List.copyOf(argv);
    }

    /** Contents of {@code <workDir>/.qg/settings.xml}; the caller writes it before running {@link #build}. */
    public String settingsXml(QualityConfig cfg, Toolset toolset, String workDir) {
        String work = trimSlash(workDir);
        Map<String, String> props = new LinkedHashMap<>();
        if (cfg.checkstyle().enabled()) {
            props.put("qg.plugin.checkstyle.coordinates", CHECKSTYLE_PLUGIN + ":" + toolset.get("checkstyle.plugin"));
            props.put("qg.plugin.checkstyle.dependencies",
                    "com.puppycrawl.tools:checkstyle:" + toolset.get("checkstyle.engine"));
            props.put("qg.plugin.checkstyle.config.skip", "false");
        }
        if (cfg.pmd().enabled()) {
            String engine = toolset.get("pmd.engine");
            List<String> deps = new ArrayList<>();
            for (String m : PMD_MODULES) {
                deps.add("net.sourceforge.pmd:" + m + ":" + engine);
            }
            props.put("qg.plugin.pmd.coordinates", PMD_PLUGIN + ":" + toolset.get("pmd.plugin"));
            props.put("qg.plugin.pmd.dependencies", String.join(",", deps));
            props.put("qg.plugin.pmd.config.rulesets", configPath(cfg.pmd(), "pmd-ruleset.xml", work));
            props.put("qg.plugin.pmd.config.skip", "false");
        }
        if (cfg.spotbugs().enabled()) {
            props.put("qg.plugin.spotbugs.coordinates", SPOTBUGS_PLUGIN + ":" + toolset.get("spotbugs.plugin"));
            props.put("qg.plugin.spotbugs.dependencies",
                    "com.github.spotbugs:spotbugs:" + toolset.get("spotbugs.engine"));
            props.put("qg.plugin.spotbugs.config.skip", "false");
            if (cfg.spotbugs().findsecbugs()) {
                String v = toolset.get("findsecbugs");
                props.put("spotbugs.pluginList", SEED_REPOSITORY + "/com/h3xstream/findsecbugs/findsecbugs-plugin/"
                        + v + "/findsecbugs-plugin-" + v + ".jar");
            }
        }

        StringBuilder xml = new StringBuilder()
                .append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                .append("<!-- generated by Quality Gate; not part of the repository -->\n")
                .append("<settings xmlns=\"http://maven.apache.org/SETTINGS/1.2.0\">\n")
                .append("  <profiles>\n    <profile>\n      <id>qg</id>\n      <properties>\n");
        props.forEach((k, v) -> xml.append("        <").append(k).append('>').append(escape(v))
                .append("</").append(k).append(">\n"));
        return xml.append("      </properties>\n    </profile>\n  </profiles>\n")
                .append("  <activeProfiles>\n    <activeProfile>qg</activeProfile>\n  </activeProfiles>\n")
                .append("</settings>\n")
                .toString();
    }

    private static String modulePom(String module) {
        String m = module == null ? "" : module.replace('\\', '/');
        while (m.startsWith("./")) {
            m = m.substring(2);
        }
        m = trimSlash(m);
        return m.isEmpty() || ".".equals(m) ? "pom.xml" : m + "/pom.xml";
    }

    /** {@code preset:<name>} maps to the bundled preset file; anything else is a repo path under the workdir. */
    private static String configPath(ToolConfig tool, String presetFile, String work) {
        String ref = tool.ref();
        if (ref.startsWith(PRESET_PREFIX)) {
            return PRESETS_ROOT + "/" + ref.substring(PRESET_PREFIX.length()) + "/" + presetFile;
        }
        String rel = ref.replace('\\', '/');
        while (rel.startsWith("./")) {
            rel = rel.substring(2);
        }
        return work + "/" + rel;
    }

    /** SpotBugs plugin expects High/Medium/Low/Exp/Default with this exact case. */
    private static String threshold(String t) {
        if (t == null || t.isBlank()) {
            return "Default";
        }
        String lower = t.trim().toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    private static String trimSlash(String s) {
        String r = s;
        while (r.endsWith("/")) {
            r = r.substring(0, r.length() - 1);
        }
        return r;
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
