package dev.qualitygate.ci.infrastructure.output;

import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.SafeText;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * GitHub Actions workflow-command annotations. Every value is PR-controlled, so each one is escaped by GitHub's own
 * rules and every remaining control character is blanked: one annotation is always exactly one physical line.
 */
public final class WorkflowCommands {

    public static final int MAX_ERRORS = 10;
    public static final int MAX_WARNINGS = 10;
    private static final int MAX_MESSAGE = 1000;
    // Note: the existing line/endLine/file handling below only ever sees repo-relative paths.

    private WorkflowCommands() {
    }

    /** At most 10 {@code ::error} (gating NEW findings) then 10 {@code ::warning} (other NEW findings). */
    public static List<String> annotations(List<Finding> findings, boolean gatingFirst) {
        Comparator<Finding> order = Comparator.comparing((Finding f) -> gatingFirst && !f.gating())
                .thenComparing(f -> f.raw().severity())
                .thenComparing(f -> f.raw().file() == null ? "" : f.raw().file())
                .thenComparing(f -> f.raw().line() == null ? 0 : f.raw().line());
        List<Finding> news = findings.stream()
                .filter(f -> f.status() == BaselineStatus.NEW && SafeText.isRepoRelativePath(f.raw().file()))
                .sorted(order).toList();
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        for (Finding f : news) {
            if (f.gating() && errors.size() < MAX_ERRORS) {
                errors.add(line("error", f));
            } else if (!f.gating() && warnings.size() < MAX_WARNINGS) {
                warnings.add(line("warning", f));
            }
        }
        errors.addAll(warnings);
        return errors;
    }

    private static String line(String level, Finding f) {
        StringBuilder sb = new StringBuilder("::").append(level).append(" file=")
                .append(escapeProperty(f.raw().file()));
        if (f.raw().line() != null && f.raw().line() >= 1) {
            sb.append(",line=").append(f.raw().line());
            if (f.raw().endLine() != null && f.raw().endLine() >= f.raw().line()) {
                sb.append(",endLine=").append(f.raw().endLine());
            }
        }
        sb.append(",title=").append(escapeProperty(SafeText.cut(f.raw().tool() + " " + f.raw().rule(), 255)));
        String message = SafeText.cut(f.raw().message(), MAX_MESSAGE);
        return sb.append("::").append(escape(message)).toString();
    }

    /** Command data: percent, CR and LF; other control characters (which could split lines) become spaces. */
    public static String escape(String text) {
        return escape(text, false);
    }

    /** Command property: as {@link #escape} plus colon and comma. */
    public static String escapeProperty(String text) {
        return escape(text, true);
    }

    private static String escape(String text, boolean property) {
        if (text == null) {
            return "";
        }
        String safe = SafeText.scrub(text);
        StringBuilder sb = new StringBuilder(safe.length() + 8);
        for (int i = 0; i < safe.length(); i++) {
            char c = safe.charAt(i);
            switch (c) {
                case '%' -> sb.append("%25");
                case '\r' -> sb.append("%0D");
                case '\n' -> sb.append("%0A");
                case ':' -> sb.append(property ? "%3A" : ":");
                case ',' -> sb.append(property ? "%2C" : ",");
                default -> sb.append(Character.isISOControl(c) || c == ' ' || c == ' ' ? ' ' : c);
            }
        }
        return sb.toString();
    }
}
