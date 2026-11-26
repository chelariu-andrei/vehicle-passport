package dev.qualitygate.analysis.infrastructure.adapter.spotbugs;

import static dev.qualitygate.analysis.infrastructure.adapter.AdapterSupport.attributes;
import static dev.qualitygate.analysis.infrastructure.adapter.AdapterSupport.children;
import static dev.qualitygate.analysis.infrastructure.adapter.AdapterSupport.intOrNull;
import static dev.qualitygate.analysis.infrastructure.adapter.AdapterSupport.parseXml;

import dev.qualitygate.analysis.application.port.out.AnalyzerPort;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.Severity;
import jakarta.enterprise.context.ApplicationScoped;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.Map;
import org.w3c.dom.Element;

/** Parses SpotBugs' {@code spotbugsXml.xml} (FindSecBugs bugs appear as {@code SECURITY} instances). */
@ApplicationScoped
public class SpotbugsAdapter implements AnalyzerPort {

    private static final String DOCS = "https://spotbugs.readthedocs.io/en/stable/bugDescriptions.html#";

    @Override
    public String tool() {
        return "spotbugs";
    }

    @Override
    public Set<Category> categories() {
        return EnumSet.of(Category.CODE_STYLE, Category.BUG, Category.SECURITY);
    }

    @Override
    public boolean enabled(QualityConfig cfg) {
        return cfg.spotbugs() != null && cfg.spotbugs().enabled();
    }

    @Override
    public List<String> reportGlobs() {
        return List.of("target/spotbugsXml.xml");
    }

    @Override
    public List<RawFinding> parse(List<Path> reports, Path repoRoot, String module) {
        List<RawFinding> out = new ArrayList<>();
        for (Path report : reports) {
            Element root = parseXml(report).getDocumentElement();
            for (Element bug : children(root, "BugInstance")) {
                out.add(toFinding(bug, module));
            }
        }
        return out;
    }

    private static RawFinding toFinding(Element bug, String module) {
        String type = bug.getAttribute("type");
        Element where = primarySourceLine(bug);
        String file = null;
        Integer line = null;
        Integer endLine = null;
        if (where != null) {
            file = sourceFile(module, where.getAttribute("sourcepath"));
            line = intOrNull(where.getAttribute("start"));
            endLine = intOrNull(where.getAttribute("end"));
        }
        List<Element> longMessage = children(bug, "LongMessage");
        String message = longMessage.isEmpty() ? type : longMessage.get(0).getTextContent().trim();
        Map<String, String> raw = new LinkedHashMap<>(attributes(bug));
        raw.put("longMessage", message);
        return new RawFinding("spotbugs", type, DOCS + type, category(bug.getAttribute("category")),
                severity(intOrNull(bug.getAttribute("rank"))), file, line, endLine, message, raw);
    }

    /** The bug's own primary source line, else the primary class's source line. */
    private static Element primarySourceLine(Element bug) {
        List<Element> own = children(bug, "SourceLine");
        for (Element e : own) {
            if ("true".equals(e.getAttribute("primary"))) {
                return e;
            }
        }
        if (!own.isEmpty()) {
            return own.get(0);
        }
        for (Element cls : children(bug, "Class")) {
            List<Element> lines = children(cls, "SourceLine");
            if (!lines.isEmpty() && !lines.get(0).getAttribute("sourcepath").isBlank()) {
                return lines.get(0);
            }
        }
        return null;
    }

    /** SpotBugs reports a package-relative sourcepath; it lives under {@code <module>/src/main/java}. */
    static String sourceFile(String module, String sourcepath) {
        if (sourcepath == null || sourcepath.isBlank()) {
            return null;
        }
        String m = module == null ? "" : module.replace((char) 92, '/');
        while (m.startsWith("./")) {
            m = m.substring(2);
        }
        while (m.endsWith("/")) {
            m = m.substring(0, m.length() - 1);
        }
        String base = m.isEmpty() || m.equals(".") ? "src/main/java/" : m + "/src/main/java/";
        return base + sourcepath;
    }

    /** Rank 1-4 CRITICAL, 5-9 MAJOR, 10-14 MINOR, 15-20 INFO; a missing rank counts as MINOR. */
    static Severity severity(Integer rank) {
        if (rank == null) {
            return Severity.MINOR;
        }
        if (rank <= 4) {
            return Severity.CRITICAL;
        }
        if (rank <= 9) {
            return Severity.MAJOR;
        }
        return rank <= 14 ? Severity.MINOR : Severity.INFO;
    }

    static Category category(String spotbugsCategory) {
        return switch (spotbugsCategory) {
            case "SECURITY" -> Category.SECURITY;
            case "STYLE", "BAD_PRACTICE" -> Category.CODE_STYLE;
            default -> Category.BUG;
        };
    }
}
