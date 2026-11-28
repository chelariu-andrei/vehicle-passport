package dev.qualitygate.github.domain.service;

import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateResult;
import dev.qualitygate.shared.kernel.GateSummary;
import dev.qualitygate.shared.kernel.Scores;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The run's own pipeline diagram as a Mermaid flowchart plus a short findings table, for the job summary (GitHub
 * renders Mermaid there). Every node label is built from counts, enum names and hex SHAs only, so no PR-controlled
 * text can reach the diagram; free text in the table goes through {@link CheckRenderer#escape}. Pure.
 */
public class PipelineDiagram {

    static final int MAX_ROWS = 10;
    private static final Pattern HEX = Pattern.compile("[0-9a-fA-F]{7,64}");

    public String render(GateSummary summary, List<Finding> findings, List<Finding> fixed, List<String> errors,
                         String diagramNote) {
        Scores scores = summary.scores();
        long news = findings.stream().filter(f -> f.status() == BaselineStatus.NEW).count();
        long existing = findings.stream().filter(f -> f.status() == BaselineStatus.EXISTING).count();
        long gating = findings.stream().filter(f -> f.status() == BaselineStatus.NEW && f.gating()).count();
        long outside = findings.stream().filter(f -> f.status() == BaselineStatus.NEW && !f.inDiff()).count();
        String gateClass = gateClass(summary.gate());
        String stage = scores == null ? "warn" : "ok";

        StringBuilder md = new StringBuilder("### Pipeline of this run\n\n");
        md.append('`').append(sha(summary.headSha())).append("` → merge-base `").append(sha(summary.baseSha()))
                .append("` → analyze base (").append(existing + fixed.size()).append(") and head (")
                .append(findings.size()).append(") → ").append(news).append(" new, ").append(existing)
                .append(" existing, ").append(fixed.size()).append(" fixed → ").append(gating)
                .append(" gating → **").append(summary.gate().name()).append("**\n\n");
        md.append("```mermaid\nflowchart LR\n");
        md.append("  H[\"Pull request head<br/>").append(sha(summary.headSha())).append("\"]:::ok\n");
        md.append("  M[\"Merge-base (baseline)<br/>").append(sha(summary.baseSha())).append("\"]:::")
                .append(summary.baseSha() == null || summary.baseSha().isBlank() ? "warn" : "ok").append('\n');
        md.append("  AB[\"Analyze base<br/>").append(existing + fixed.size()).append(" findings\"]:::").append(stage)
                .append('\n');
        md.append("  AH[\"Analyze head<br/>").append(findings.size()).append(" findings\"]:::").append(stage)
                .append('\n');
        md.append("  D[\"Baseline diff<br/>").append(news).append(" new, ").append(existing).append(" existing, ")
                .append(fixed.size()).append(" fixed\"]:::").append(stage).append('\n');
        md.append("  S[\"Diff scope<br/>").append(gating).append(" gating, ").append(outside)
                .append(" outside the diff\"]:::").append(gating > 0 ? "fail" : stage).append('\n');
        md.append("  G{{\"Gate: ").append(summary.gate().name()).append("<br/>").append(scores == null ? "not evaluated"
                : "score " + scores.overall()).append("\"}}:::").append(gateClass).append('\n');
        md.append("  H --> M\n  M --> AB\n  H --> AH\n  AB --> D\n  AH --> D\n  D --> S\n  S --> G\n");
        if (scores != null) {
            md.append("  subgraph C[\"Categories\"]\n    direction TB\n");
            int i = 0;
            for (Category cat : Category.values()) {
                String id = "C" + i++;
                if (!scores.measured().contains(cat)) {
                    md.append("    ").append(id).append("[\"").append(cat).append(": not measured\"]:::skip\n");
                    continue;
                }
                boolean fail = findings.stream().anyMatch(f -> f.status() == BaselineStatus.NEW && f.gating()
                        && f.raw().category() == cat);
                Integer score = scores.byCategory().get(cat);
                md.append("    ").append(id).append("[\"").append(cat).append(": ").append(fail ? "FAIL" : "PASS")
                        .append(score == null ? "" : ", " + score).append("\"]:::").append(fail ? "fail" : "ok")
                        .append('\n');
            }
            md.append("  end\n  G --> C\n");
        }
        md.append("  classDef ok fill:#dafbe1,stroke:#1a7f37,color:#0b2e13\n")
                .append("  classDef fail fill:#ffebe9,stroke:#cf222e,color:#4c0b10\n")
                .append("  classDef warn fill:#fff8c5,stroke:#9a6700,color:#3b2900\n")
                .append("  classDef skip fill:#f6f8fa,stroke:#8c959f,color:#57606a,stroke-dasharray:4 3\n")
                .append("```\n\n");

        List<Finding> top = findings.stream().filter(f -> f.status() == BaselineStatus.NEW)
                .sorted(Comparator.comparing((Finding f) -> !f.gating()).thenComparing(f -> f.raw().severity())
                        .thenComparing(f -> String.valueOf(f.raw().file())))
                .limit(MAX_ROWS).toList();
        if (!top.isEmpty()) {
            md.append("### New findings").append(news > MAX_ROWS ? " (first " + MAX_ROWS + " of " + news + ")" : "")
                    .append("\n\n| Gating | Severity | Category | Where | What |\n|---|---|---|---|---|\n");
            for (Finding f : top) {
                String where = f.raw().file() == null ? "-" : CheckRenderer.escape(f.raw().file()
                        + (f.raw().line() == null ? "" : ":" + f.raw().line()));
                md.append("| ").append(f.gating() ? "yes" : "no").append(" | ").append(f.raw().severity())
                        .append(" | ").append(f.raw().category()).append(" | ").append(where).append(" | ")
                        .append(CheckRenderer.escape(f.raw().tool() + " " + f.raw().rule() + ": "
                                + (f.raw().message() == null ? "" : f.raw().message()))).append(" |\n");
            }
            md.append('\n');
        }
        if (!errors.isEmpty()) {
            md.append("Errors: ").append(errors.size()).append(", see the Check run and the `logs/` folder of the "
                    + "artifact.\n\n");
        }
        if (diagramNote != null && !diagramNote.isBlank()) {
            md.append(diagramNote).append("\n");
        }
        return md.toString();
    }

    private static String gateClass(GateResult gate) {
        return switch (gate) {
            case PASSED -> "ok";
            case FAILED, ERROR -> "fail";
            case NO_BASELINE, SKIPPED_FORK -> "warn";
        };
    }

    private static String sha(String s) {
        return s != null && HEX.matcher(s).matches() ? s.substring(0, 7) : "unknown";
    }
}
