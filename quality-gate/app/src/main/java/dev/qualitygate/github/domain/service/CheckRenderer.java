package dev.qualitygate.github.domain.service;

import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.CheckAnnotation;
import dev.qualitygate.shared.kernel.CheckRendering;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateResult;
import dev.qualitygate.shared.kernel.GateSummary;
import dev.qualitygate.shared.kernel.Scores;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Check-run content per parent spec 9.1: gate line, new-finding counts, category table, overall score, baseline,
 * config note, errors, footer. Pure. Every PR-controlled string (baseline note, errors) is markdown/HTML-escaped so
 * it cannot break the table or inject links or markup.
 */
public class CheckRenderer {

    public static final int MAX_ANNOTATIONS = 500;
    static final int MAX_TEXT = 500;

    private static final Comparator<Finding> ORDER = Comparator
            .comparing((Finding f) -> !f.gating())
            .thenComparing(f -> f.raw().severity())
            .thenComparing(f -> f.raw().file())
            .thenComparing(f -> f.raw().line() == null ? 0 : f.raw().line());

    public CheckRendering render(GateSummary summary, List<Finding> findings, List<Finding> fixed,
                                 boolean configChangedInPr, List<String> errors, String footerNote) {
        List<Finding> annotatable = findings.stream()
                .filter(f -> f.status() == BaselineStatus.NEW && f.raw().file() != null)
                .sorted(ORDER).toList();
        int total = annotatable.size();
        List<CheckAnnotation> annotations = new ArrayList<>();
        for (Finding f : annotatable.subList(0, Math.min(total, MAX_ANNOTATIONS))) {
            annotations.add(annotation(f));
        }

        StringBuilder md = new StringBuilder();
        String gate = summary.gate().name();
        md.append("**Quality Gate: ").append(gate).append("**\n\n");
        List<Finding> news = findings.stream().filter(f -> f.status() == BaselineStatus.NEW).toList();
        long gating = news.stream().filter(Finding::gating).count();
        long outside = news.stream().filter(f -> !f.inDiff()).count();
        md.append(news.size()).append(" new findings (").append(gating).append(" gating, ").append(outside)
                .append(" new outside diff)\n\n");
        if (total > MAX_ANNOTATIONS) {
            md.append("Showing ").append(MAX_ANNOTATIONS).append(" of ").append(total).append(" annotations\n\n");
        }
        Scores scores = summary.scores();
        if (scores != null) {
            table(md, scores, findings, fixed);
            md.append("**Overall score: ").append(scores.overall()).append("**\n\n");
        }
        md.append("Baseline: ").append(escape(summary.baseSha())).append(" (").append(escape(summary.baseNote()))
                .append(")\n\n");
        if (configChangedInPr) {
            md.append("Config changes in this PR apply after merge.\n\n");
        }
        if (!errors.isEmpty()) {
            md.append("**Errors**\n\n");
            for (String e : errors) {
                md.append("- ").append(escape(e)).append('\n');
            }
            md.append('\n');
        }
        md.append(footerNote).append('\n');
        return new CheckRendering("Quality Gate: " + gate, md.toString(), conclusion(summary.gate()), annotations);
    }

    static String conclusion(GateResult gate) {
        return switch (gate) {
            case PASSED -> "success";
            case FAILED, ERROR -> "failure";
            case NO_BASELINE, SKIPPED_FORK -> "neutral";
        };
    }

    private static void table(StringBuilder md, Scores scores, List<Finding> findings, List<Finding> fixed) {
        Map<Category, int[]> counts = new EnumMap<>(Category.class); // new, existing, fixed, gating
        for (Finding f : findings) {
            int[] c = counts.computeIfAbsent(f.raw().category(), k -> new int[4]);
            if (f.status() == BaselineStatus.NEW) {
                c[0]++;
                if (f.gating()) {
                    c[3]++;
                }
            } else {
                c[1]++;
            }
        }
        for (Finding f : fixed) {
            counts.computeIfAbsent(f.raw().category(), k -> new int[4])[2]++;
        }
        md.append("| Category | New | Existing | Fixed | Status |\n|---|---|---|---|---|\n");
        for (Category cat : Category.values()) {
            if (!scores.measured().contains(cat)) {
                md.append("| ").append(cat).append(" | - | - | - | not measured |\n");
                continue;
            }
            int[] c = counts.getOrDefault(cat, new int[4]);
            md.append("| ").append(cat).append(" | ").append(c[0]).append(" | ").append(c[1]).append(" | ")
                    .append(c[2]).append(" | ").append(c[3] > 0 ? "FAIL" : "PASS").append(" |\n");
        }
        md.append('\n');
    }

    private static CheckAnnotation annotation(Finding f) {
        int line = f.raw().line() == null || f.raw().line() < 1 ? 1 : f.raw().line();
        int end = f.raw().endLine() == null || f.raw().endLine() < line ? line : f.raw().endLine();
        String title = cut(f.raw().tool() + "/" + f.raw().rule(), 255);
        String message = cut(f.raw().message() == null ? "" : f.raw().message(), 2000);
        return new CheckAnnotation(f.raw().file(), line, end, f.gating() ? "failure" : "warning", title, message);
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    /** Escapes markdown-significant and HTML characters and flattens line breaks. */
    static String escape(String text) {
        if (text == null) {
            return "";
        }
        String t = cut(text, MAX_TEXT);
        StringBuilder sb = new StringBuilder(t.length() + 8);
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            switch (c) {
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '&' -> sb.append("&amp;");
                case '\\', '`', '*', '_', '|', '[', ']', '~' -> sb.append('\\').append(c);
                default -> sb.append(Character.isISOControl(c) ? ' ' : c);
            }
        }
        return sb.toString();
    }
}
