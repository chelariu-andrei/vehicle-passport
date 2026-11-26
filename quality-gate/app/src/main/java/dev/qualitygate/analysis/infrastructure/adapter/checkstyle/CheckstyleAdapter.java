package dev.qualitygate.analysis.infrastructure.adapter.checkstyle;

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

/** Parses Checkstyle's {@code checkstyle-result.xml}. */
@ApplicationScoped
public class CheckstyleAdapter implements AnalyzerPort {

    @Override
    public String tool() {
        return "checkstyle";
    }

    @Override
    public Set<Category> categories() {
        return EnumSet.of(Category.CODE_STYLE);
    }

    @Override
    public boolean enabled(QualityConfig cfg) {
        return cfg.checkstyle() != null && cfg.checkstyle().enabled();
    }

    @Override
    public List<String> reportGlobs() {
        return List.of("target/checkstyle-result.xml");
    }

    @Override
    public List<RawFinding> parse(List<Path> reports, Path repoRoot, String module) {
        List<RawFinding> out = new ArrayList<>();
        for (Path report : reports) {
            Element root = parseXml(report).getDocumentElement();
            for (Element file : children(root, "file")) {
                String path = repoRelative(file.getAttribute("name"), repoRoot);
                for (Element error : children(file, "error")) {
                    Integer line = intOrNull(error.getAttribute("line"));
                    out.add(new RawFinding("checkstyle", rule(error.getAttribute("source")), null,
                            Category.CODE_STYLE, severity(error.getAttribute("severity")), path, line, line,
                            error.getAttribute("message"), attributes(error)));
                }
            }
        }
        return out;
    }

    /** {@code ...sizes.MethodLengthCheck} becomes {@code MethodLength}. */
    static String rule(String source) {
        String name = source.substring(source.lastIndexOf('.') + 1);
        return name.endsWith("Check") && name.length() > "Check".length()
                ? name.substring(0, name.length() - "Check".length()) : name;
    }

    static Severity severity(String s) {
        return switch (s) {
            case "error" -> Severity.MAJOR;
            case "warning" -> Severity.MINOR;
            default -> Severity.INFO;
        };
    }
}
