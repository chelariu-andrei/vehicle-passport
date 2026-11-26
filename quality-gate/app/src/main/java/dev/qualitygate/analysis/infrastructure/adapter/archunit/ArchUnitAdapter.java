package dev.qualitygate.analysis.infrastructure.adapter.archunit;

import static dev.qualitygate.analysis.infrastructure.adapter.AdapterSupport.children;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Reads ArchUnit rule violations out of surefire XML reports. Each violation line of an
 * {@code Architecture Violation} failure becomes one finding; other test failures are only counted.
 */
@ApplicationScoped
public class ArchUnitAdapter implements AnalyzerPort {

    private static final String MARKER = "Architecture Violation";
    private static final Pattern RULE = Pattern.compile("Rule '(.*)' was violated \\(\\d+ times?\\):");
    private static final Pattern LOCATION = Pattern.compile("\\(([\\w$]+\\.java):(\\d+)\\)\\s*$");
    private static final Pattern CLASS_TOKEN = Pattern.compile("<([^<>\\s]+)");
    private static final Pattern STACK_LINE = Pattern.compile("^\\s*at\\s");

    @Override
    public String tool() {
        return "archunit";
    }

    @Override
    public Set<Category> categories() {
        return EnumSet.of(Category.ARCHITECTURE);
    }

    @Override
    public boolean enabled(QualityConfig cfg) {
        return cfg.architecture();
    }

    @Override
    public List<String> reportGlobs() {
        return List.of("target/surefire-reports/TEST-*.xml");
    }

    @Override
    public List<RawFinding> parse(List<Path> reports, Path repoRoot, String module) {
        List<RawFinding> out = new ArrayList<>();
        for (Path report : reports) {
            for (Element failure : failures(report)) {
                String text = architectureText(failure);
                if (text != null) {
                    violations(text, module, out);
                }
            }
        }
        return out;
    }

    /** Number of failed or errored test cases that are not ArchUnit rule violations. */
    @Override
    public int countTestFailures(List<Path> reports) {
        int count = 0;
        for (Path report : reports) {
            for (Element failure : failures(report)) {
                if (architectureText(failure) == null) {
                    count++;
                }
            }
        }
        return count;
    }

    private static List<Element> failures(Path report) {
        List<Element> out = new ArrayList<>();
        NodeList cases = parseXml(report).getElementsByTagName("testcase");
        for (int i = 0; i < cases.getLength(); i++) {
            Element testcase = (Element) cases.item(i);
            out.addAll(children(testcase, "failure"));
            out.addAll(children(testcase, "error"));
        }
        return out;
    }

    /** The failure text that holds the violations, or null when this is not an ArchUnit failure. */
    private static String architectureText(Element failure) {
        String message = failure.getAttribute("message");
        if (message.contains(MARKER)) {
            return message;
        }
        String body = failure.getTextContent();
        return body != null && body.contains(MARKER) ? body : null;
    }

    private static void violations(String text, String module, List<RawFinding> out) {
        String rule = null;
        for (String raw : text.split("\\R")) {
            String line = raw.strip();
            if (line.isEmpty() || STACK_LINE.matcher(raw).find()) {
                continue;
            }
            int marker = line.indexOf(MARKER);
            if (marker >= 0) {
                String header = line.substring(marker);
                Matcher m = RULE.matcher(header);
                rule = m.find() ? m.group(1) : header;
                continue;
            }
            if (rule == null) {
                continue;
            }
            out.add(finding(rule, line, module));
        }
    }

    private static RawFinding finding(String rule, String line, String module) {
        String file = null;
        Integer lineNo = null;
        Matcher loc = LOCATION.matcher(line);
        if (loc.find()) {
            lineNo = Integer.valueOf(loc.group(2));
            file = sourceFile(module, packagePath(line), loc.group(1));
        }
        Map<String, String> raw = new LinkedHashMap<>();
        raw.put("rule", rule);
        raw.put("violation", line);
        return new RawFinding("archunit", rule, null, Category.ARCHITECTURE, Severity.MAJOR, file, lineNo, lineNo,
                line, raw);
    }

    /** Package directory of the first {@code <fully.qualified.Name...>} token, e.g. {@code a/b}; empty if none. */
    private static String packagePath(String line) {
        Matcher m = CLASS_TOKEN.matcher(line);
        if (!m.find()) {
            return "";
        }
        String token = m.group(1);
        int paren = token.indexOf('(');
        String[] parts = (paren >= 0 ? token.substring(0, paren) : token).split("\\.");
        StringBuilder pkg = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty() || Character.isUpperCase(part.charAt(0))) {
                break;
            }
            if (pkg.length() > 0) {
                pkg.append('/');
            }
            pkg.append(part);
        }
        return pkg.toString();
    }

    private static String sourceFile(String module, String pkgPath, String fileName) {
        String m = module == null ? "" : module.replace((char) 92, '/');
        while (m.endsWith("/")) {
            m = m.substring(0, m.length() - 1);
        }
        StringBuilder sb = new StringBuilder();
        if (!m.isEmpty() && !m.equals(".")) {
            sb.append(m).append('/');
        }
        sb.append("src/main/java/");
        if (!pkgPath.isEmpty()) {
            sb.append(pkgPath).append('/');
        }
        return sb.append(fileName).toString();
    }
}
