package dev.qualitygate.github.domain.service;

import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.CheckAnnotation;
import dev.qualitygate.shared.kernel.CheckRendering;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateResult;
import dev.qualitygate.shared.kernel.GateSummary;
import dev.qualitygate.shared.kernel.SafeText;
import dev.qualitygate.shared.kernel.Scores;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Check-run content per parent spec 9.1: gate line, new-finding counts, category table, overall score, baseline,
 * config note, errors, footer. Pure. Every PR-controlled string (baseline note, errors) is markdown/HTML-escaped so
 * it cannot break the table or inject links, mentions or markup. Sizes are bounded (GitHub rejects a summary over
 * 65535 characters) and every cut is code-point safe.
 */
public class CheckRenderer {

    public static final int MAX_ANNOTATIONS = 500;
    public static final int MAX_SUMMARY = 60000;
    public static final int MAX_ERRORS_SHOWN = 20;
    static final int MAX_TEXT = 500;
    static final int MAX_MESSAGE = 2000;
    static final int MAX_HINT = 500;
    static final int MAX_TITLE = 255;
    static final String ZWSP = "​";
    static final String TRUNCATED_NOTE = "\n\nSummary truncated; see report.json in the artifact.\n";

    private static final Map<Category, String> HOW_TO_MEASURE = new EnumMap<>(Map.of(
            Category.FORMATTING, "enable `quality.formatting` in `.quality.yml` (google-java-format)",
            Category.CODE_STYLE, "enable `quality.checkstyle`, `quality.pmd` or `quality.spotbugs` in `.quality.yml`",
            Category.BUG, "enable `quality.pmd` or `quality.spotbugs` in `.quality.yml`",
            Category.SECURITY, "enable `quality.spotbugs` or `quality.pmd` in `.quality.yml`",
            Category.ARCHITECTURE, "enable `quality.architecture` in `.quality.yml` (ArchUnit)",
            Category.TESTING, "not part of the gate: tests, coverage and mutation run in `server-tests.yml`",
            Category.DEPENDENCY, "enable `quality.dependencies` in `.quality.yml` (CycloneDX + osv-scanner)",
            Category.CONTRACT, "enable `quality.contracts` in `.quality.yml` (oasdiff); it runs only when a "
                    + "baseline exists, and is skipped while the spec is missing in the base"));

    private static final Comparator<Finding> ORDER = Comparator
            .comparing((Finding f) -> !f.gating())
            .thenComparing(f -> f.raw().severity())
            .thenComparing(f -> f.raw().file())
            .thenComparing(f -> f.raw().line() == null ? 0 : f.raw().line());

    public CheckRendering render(GateSummary summary, List<Finding> findings, List<Finding> fixed,
                                 boolean configChangedInPr, List<String> errors, String footerNote) {
        List<Finding> annotatable = findings.stream()
                .filter(f -> f.status() == BaselineStatus.NEW && SafeText.isRepoRelativePath(f.raw().file()))
                .sorted(ORDER).toList();
        int total = annotatable.size();
        List<CheckAnnotation> annotations = new ArrayList<>();
        for (Finding f : annotatable.subList(0, Math.min(total, MAX_ANNOTATIONS))) {
            annotations.add(annotation(f));
        }

        StringBuilder md = new StringBuilder();
        String gate = summary.gate().name();
        Scores scores = summary.scores();
        md.append("**Quality Gate: ").append(gate).append("**\n\n");
        if (scores == null) {
            md.append("Not evaluated: ").append(escape(reason(summary, errors))).append("\n\n");
        } else {
            List<Finding> news = findings.stream().filter(f -> f.status() == BaselineStatus.NEW).toList();
            long gating = news.stream().filter(Finding::gating).count();
            long outside = news.stream().filter(f -> !f.inDiff()).count();
            md.append(news.size()).append(" new findings (").append(gating).append(" gating, ").append(outside)
                    .append(" new outside diff)\n\n");
        }
        if (total > MAX_ANNOTATIONS) {
            md.append("Showing ").append(MAX_ANNOTATIONS).append(" of ").append(total).append(" annotations\n\n");
        }
        if (scores != null) {
            table(md, scores, findings, fixed);
            md.append("**Overall score: ").append(scores.overall()).append("**\n\n");
        }
        baseline(md, summary, scores != null);
        if (configChangedInPr) {
            md.append("Config changes in this PR apply after merge.\n\n");
        }
        if (!errors.isEmpty()) {
            md.append("**Errors**\n\n");
            for (String e : errors.subList(0, Math.min(errors.size(), MAX_ERRORS_SHOWN))) {
                md.append("- ").append(escape(e)).append('\n');
            }
            if (errors.size() > MAX_ERRORS_SHOWN) {
                md.append("- …and ").append(errors.size() - MAX_ERRORS_SHOWN).append(" more\n");
            }
            md.append('\n');
        }
        md.append(footerNote).append('\n');

        String text = SafeText.scrub(md.toString());
        if (text.length() > MAX_SUMMARY) {
            text = SafeText.cut(text, MAX_SUMMARY - TRUNCATED_NOTE.length()) + TRUNCATED_NOTE;
        }
        return new CheckRendering(SafeText.cut("Quality Gate: " + gate, MAX_TITLE), text,
                conclusion(summary.gate()), annotations);
    }

    private static String reason(GateSummary summary, List<String> errors) {
        if (!errors.isEmpty()) {
            return errors.get(0);
        }
        if (summary.baseNote() != null && !summary.baseNote().isBlank()) {
            return summary.baseNote();
        }
        return "no result for " + summary.gate().name();
    }

    private static void baseline(StringBuilder md, GateSummary summary, boolean evaluated) {
        boolean hasSha = summary.baseSha() != null && !summary.baseSha().isBlank();
        boolean hasNote = summary.baseNote() != null && !summary.baseNote().isBlank();
        if (!hasSha && !(hasNote && evaluated)) {
            return;
        }
        md.append("Baseline: ");
        if (hasSha) {
            md.append(escape(summary.baseSha()));
        }
        if (hasNote) {
            md.append(hasSha ? " (" : "").append(escape(summary.baseNote())).append(hasSha ? ")" : "");
        }
        md.append("\n\n");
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
        md.append("| Category | New | Existing | Fixed | Status | Score |\n|---|---|---|---|---|---|\n");
        for (Category cat : Category.values()) {
            if (!scores.measured().contains(cat)) {
                md.append("| ").append(cat).append(" | - | - | - | not measured | not measured |\n");
                continue;
            }
            int[] c = counts.getOrDefault(cat, new int[4]);
            Integer score = scores.byCategory().get(cat);
            md.append("| ").append(cat).append(" | ").append(c[0]).append(" | ").append(c[1]).append(" | ")
                    .append(c[2]).append(" | ").append(c[3] > 0 ? "FAIL" : "PASS").append(" | ")
                    .append(score == null ? "-" : score.toString()).append(" |\n");
        }
        md.append('\n');
        notMeasured(md, scores);
    }

    /** Why a category has no score: which switch turns it on (or where it runs instead). Nothing when all are on. */
    private static void notMeasured(StringBuilder md, Scores scores) {
        List<Category> missing = new ArrayList<>();
        for (Category cat : Category.values()) {
            if (!scores.measured().contains(cat)) {
                missing.add(cat);
            }
        }
        if (missing.isEmpty()) {
            return;
        }
        md.append("**Not measured**\n\n");
        for (Category cat : missing) {
            md.append("- ").append(cat).append(": ").append(HOW_TO_MEASURE.get(cat)).append('\n');
        }
        md.append('\n');
    }

    private static CheckAnnotation annotation(Finding f) {
        int line = f.raw().line() == null || f.raw().line() < 1 ? 1 : f.raw().line();
        int end = f.raw().endLine() == null || f.raw().endLine() < line ? line : f.raw().endLine();
        String title = SafeText.cut(f.raw().tool() + " " + f.raw().rule(), MAX_TITLE);
        String hint = f.remediation() == null || f.remediation().isBlank() ? ""
                : "\n\nHint: " + SafeText.cut(f.remediation(), MAX_HINT);
        String message = SafeText.cut(f.raw().message() == null ? "" : f.raw().message(), MAX_MESSAGE - hint.length())
                + hint;
        return new CheckAnnotation(SafeText.scrub(f.raw().file()), line, end, f.gating() ? "failure" : "warning",
                title, message);
    }

    /**
     * Escapes markdown-significant and HTML characters, flattens line breaks and defuses mentions ({@code @user}),
     * issue references ({@code #12}) and autolinks ({@code http://}, {@code www.}) with a zero-width space.
     */
    static String escape(String text) {
        if (text == null) {
            return "";
        }
        String t = SafeText.cut(text, MAX_TEXT);
        StringBuilder sb = new StringBuilder(t.length() + 8);
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            switch (c) {
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '&' -> sb.append("&amp;");
                case '@', '#' -> sb.append(c).append(ZWSP);
                case '\\', '`', '*', '_', '|', '[', ']', '~' -> sb.append('\\').append(c);
                default -> sb.append(Character.isISOControl(c) ? ' ' : c);
            }
        }
        return sb.toString().replace("://", ZWSP + "://").replace("www.", "www" + ZWSP + ".");
    }
}
