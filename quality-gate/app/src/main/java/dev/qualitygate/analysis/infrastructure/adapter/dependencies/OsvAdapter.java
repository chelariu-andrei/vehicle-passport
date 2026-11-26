package dev.qualitygate.analysis.infrastructure.adapter.dependencies;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.qualitygate.analysis.application.port.out.AnalyzerPort;
import dev.qualitygate.analysis.application.port.out.BinaryStep;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.Severity;
import jakarta.enterprise.context.ApplicationScoped;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Known vulnerabilities in the dependencies: osv-scanner reads the CycloneDX SBOM that Maven wrote to
 * {@code target/bom.json} and writes {@code target/qg/osv.json}. One finding per advisory and package (rule = advisory
 * id, file = the module's {@code pom.xml}, no line). The fingerprint content is the message, which is
 * {@code group:artifact:version is affected by <advisory>}: it does not depend on the advisory text, so base and head
 * (scanned in the same job, with the same data) give equal fingerprints for an unchanged dependency.
 *
 * <p>This analyzer sends the dependency list (package URLs) to osv.dev; see the README.
 */
@ApplicationScoped
public class OsvAdapter implements AnalyzerPort {

    public static final String REPORT = "target/qg/osv.json";
    public static final String SBOM = "target/bom.json";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Override
    public String tool() {
        return "osv";
    }

    @Override
    public Set<Category> categories() {
        return EnumSet.of(Category.DEPENDENCY);
    }

    @Override
    public boolean enabled(QualityConfig cfg) {
        return cfg.dependencies() != null && cfg.dependencies().enabled();
    }

    @Override
    public List<String> reportGlobs() {
        return List.of(REPORT);
    }

    /**
     * Exit code 1 means "vulnerabilities found" (not an error); every other non-zero code fails the analysis. The
     * tool writes its progress to standard error, so that is not an error signal. The report is written by the tool
     * itself ({@code --output-file}), which keeps it out of the bounded standard output.
     */
    @Override
    public List<BinaryStep> binarySteps(QualityConfig cfg, Path moduleDir) {
        return List.of(new BinaryStep(List.of("osv-scanner", "scan", "-L", SBOM, "--format", "json",
                "--output-file", REPORT), List.of(), REPORT, Set.of(0, 1), false));
    }

    @Override
    public List<RawFinding> parse(List<Path> reports, Path repoRoot, String module) {
        String pom = modulePrefix(module) + "pom.xml";
        List<RawFinding> out = new ArrayList<>();
        for (Path report : reports) {
            JsonNode root;
            try {
                root = JSON.readTree(Files.readAllBytes(report));
            } catch (JsonProcessingException e) {
                throw new IllegalArgumentException("Malformed report " + report + ": " + e.getOriginalMessage(), e);
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot read report " + report, e);
            }
            if (root == null || !root.isObject()) {
                throw new IllegalArgumentException("Malformed report " + report + ": not a JSON object");
            }
            JsonNode results = root.path("results");
            if (!results.isMissingNode() && !results.isNull() && !results.isArray()) {
                throw new IllegalArgumentException("Malformed report " + report + ": results is not an array");
            }
            for (JsonNode result : results) {
                for (JsonNode pkg : result.path("packages")) {
                    packageFindings(pkg, pom, out);
                }
            }
        }
        return out;
    }

    private static void packageFindings(JsonNode pkg, String pom, List<RawFinding> out) {
        JsonNode meta = pkg.path("package");
        String name = meta.path("name").asText("");
        String version = meta.path("version").asText("");
        if (name.isEmpty()) {
            throw new IllegalArgumentException("Malformed report: a package has no name");
        }
        // osv-scanner groups advisories that are aliases of each other (the GHSA and the CVE of one flaw): the first
        // id of a group is reported, the others are skipped.
        Set<String> aliasOnly = new HashSet<>();
        Map<String, Double> groupScore = new HashMap<>();
        for (JsonNode group : pkg.path("groups")) {
            JsonNode ids = group.path("ids");
            Double score = number(group.path("max_severity").asText(""));
            for (int i = 0; i < ids.size(); i++) {
                String id = ids.get(i).asText();
                if (i > 0) {
                    aliasOnly.add(id);
                }
                groupScore.putIfAbsent(id, score);
            }
        }
        String coordinates = name + ":" + version;
        Set<String> seen = new HashSet<>();
        for (JsonNode vuln : pkg.path("vulnerabilities")) {
            String id = vuln.path("id").asText("");
            if (id.isEmpty() || aliasOnly.contains(id) || !seen.add(id)) {
                continue;
            }
            Map<String, String> raw = new LinkedHashMap<>();
            raw.put("package", coordinates);
            raw.put("advisory", id);
            raw.put("summary", vuln.path("summary").asText(""));
            List<String> aliases = new ArrayList<>();
            vuln.path("aliases").forEach(a -> aliases.add(a.asText()));
            raw.put("aliases", String.join(",", aliases));
            out.add(new RawFinding("osv", id, "https://osv.dev/" + id, Category.DEPENDENCY,
                    severity(vuln, groupScore.get(id)), pom, null, null, coordinates + " is affected by " + id, raw));
        }
    }

    private static Double number(String text) {
        try {
            return text.isEmpty() ? null : Double.valueOf(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** The advisory's own label (CRITICAL, HIGH, MODERATE or MEDIUM, LOW), then the group's CVSS score; else MINOR. */
    static Severity severity(JsonNode vuln, Double score) {
        String label = vuln.path("database_specific").path("severity").asText("").toUpperCase(Locale.ROOT);
        switch (label) {
            case "CRITICAL":
                return Severity.CRITICAL;
            case "HIGH":
                return Severity.MAJOR;
            case "MODERATE", "MEDIUM":
                return Severity.MINOR;
            case "LOW":
                return Severity.INFO;
            default:
                break;
        }
        if (score != null) {
            if (score >= 9.0) {
                return Severity.CRITICAL;
            }
            if (score >= 7.0) {
                return Severity.MAJOR;
            }
            if (score >= 4.0) {
                return Severity.MINOR;
            }
            if (score > 0.0) {
                return Severity.INFO;
            }
        }
        return Severity.MINOR;
    }

    private static String modulePrefix(String module) {
        String m = module == null ? "" : module.replace('\\', '/');
        while (m.startsWith("./")) {
            m = m.substring(2);
        }
        while (m.endsWith("/")) {
            m = m.substring(0, m.length() - 1);
        }
        return m.isEmpty() || ".".equals(m) ? "" : m + "/";
    }
}
