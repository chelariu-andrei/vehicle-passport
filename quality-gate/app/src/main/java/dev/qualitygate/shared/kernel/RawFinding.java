package dev.qualitygate.shared.kernel;

import java.util.Map;

/**
 * A finding as reported by a tool. {@code file} is repo-relative with {@code /}, or null. {@code autoFixable} marks a
 * finding that a tool can fix mechanically (an unformatted file); it is only a flag.
 */
public record RawFinding(
        String tool,
        String rule,
        String ruleUrl,
        Category category,
        Severity severity,
        String file,
        Integer line,
        Integer endLine,
        String message,
        Map<String, String> rawEntry,
        boolean autoFixable) {

    /** A finding that is not auto-fixable. */
    public RawFinding(String tool, String rule, String ruleUrl, Category category, Severity severity, String file,
                      Integer line, Integer endLine, String message, Map<String, String> rawEntry) {
        this(tool, rule, ruleUrl, category, severity, file, line, endLine, message, rawEntry, false);
    }
}
