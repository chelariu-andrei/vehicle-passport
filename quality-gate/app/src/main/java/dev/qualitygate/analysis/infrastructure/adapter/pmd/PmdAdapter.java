package dev.qualitygate.analysis.infrastructure.adapter.pmd;

import static dev.qualitygate.analysis.infrastructure.adapter.AdapterSupport.attributes;
import static dev.qualitygate.analysis.infrastructure.adapter.AdapterSupport.children;
import static dev.qualitygate.analysis.infrastructure.adapter.AdapterSupport.intOrNull;
import static dev.qualitygate.analysis.infrastructure.adapter.AdapterSupport.parseXml;
import static dev.qualitygate.analysis.infrastructure.adapter.AdapterSupport.repoRelative;

import dev.qualitygate.analysis.application.port.out.AnalyzerPort;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.Severity;
import jakarta.enterprise.context.ApplicationScoped;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.w3c.dom.Element;

/** Parses PMD's XML report ({@code target/pmd.xml}). */
@ApplicationScoped
public class PmdAdapter implements AnalyzerPort {

    @Override
    public String tool() {
        return "pmd";
    }

    @Override
    public Set<Category> categories() {
        return EnumSet.of(Category.CODE_STYLE, Category.BUG, Category.SECURITY);
    }

    @Override
    public boolean enabled(QualityConfig cfg) {
        return cfg.pmd() != null && cfg.pmd().enabled();
    }

    @Override
    public List<String> reportGlobs() {
        return List.of("target/pmd.xml");
    }

    @Override
    public List<RawFinding> parse(List<Path> reports, Path repoRoot, String module) {
        List<RawFinding> out = new ArrayList<>();
        for (Path report : reports) {
            Element root = parseXml(report).getDocumentElement();
            for (Element file : children(root, "file")) {
                String path = repoRelative(file.getAttribute("name"), repoRoot);
                for (Element v : children(file, "violation")) {
                    String url = v.getAttribute("externalInfoUrl");
                    out.add(new RawFinding("pmd", v.getAttribute("rule"), url.isBlank() ? null : url,
                            category(v.getAttribute("ruleset")), severity(intOrNull(v.getAttribute("priority"))),
                            path, intOrNull(v.getAttribute("beginline")), intOrNull(v.getAttribute("endline")),
                            v.getTextContent().trim(), attributes(v)));
                }
            }
        }
        return out;
    }

    static Severity severity(Integer priority) {
        if (priority == null) {
            return Severity.MINOR;
        }
        return switch (priority) {
            case 1 -> Severity.CRITICAL;
            case 2 -> Severity.MAJOR;
            case 3 -> Severity.MINOR;
            default -> Severity.INFO;
        };
    }

    /** Security ruleset is SECURITY, Error Prone and Multithreading are BUG, everything else CODE_STYLE. */
    static Category category(String ruleset) {
        return switch (ruleset) {
            case "Security" -> Category.SECURITY;
            case "Error Prone", "Multithreading" -> Category.BUG;
            default -> Category.CODE_STYLE;
        };
    }
}
