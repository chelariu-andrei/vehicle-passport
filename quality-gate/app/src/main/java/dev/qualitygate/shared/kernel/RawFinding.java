package dev.qualitygate.shared.kernel;

import java.util.Map;

/** A finding as reported by a tool. {@code file} is repo-relative with {@code /}, or null. */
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
        Map<String, String> rawEntry) {
}
