package dev.qualitygate.github.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.CheckRendering;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateResult;
import dev.qualitygate.shared.kernel.GateSummary;
import dev.qualitygate.shared.kernel.Severity;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class CheckRendererTest {

    private final CheckRenderer renderer = new CheckRenderer();

    @Test
    void threeFindingExample_exactMarkdown() {
        CheckRendering r = renderer.render(CheckFixtures.summary(GateResult.FAILED), CheckFixtures.three(),
                List.of(), true, List.of(), CheckFixtures.FOOTER);

        assertThat(r.title()).isEqualTo("Quality Gate: FAILED");
        assertThat(r.conclusion()).isEqualTo("failure");
        assertThat(r.summary()).isEqualTo(String.join("\n",
                "**Quality Gate: FAILED**",
                "",
                "2 new findings (1 gating, 1 new outside diff)",
                "",
                "| Category | New | Existing | Fixed | Status | Score |",
                "|---|---|---|---|---|---|",
                "| FORMATTING | - | - | - | not measured | not measured |",
                "| CODE_STYLE | - | - | - | not measured | not measured |",
                "| BUG | 1 | 1 | 0 | FAIL | 80 |",
                "| SECURITY | 1 | 0 | 0 | PASS | 90 |",
                "| ARCHITECTURE | - | - | - | not measured | not measured |",
                "| TESTING | - | - | - | not measured | not measured |",
                "| DEPENDENCY | - | - | - | not measured | not measured |",
                "| CONTRACT | - | - | - | not measured | not measured |",
                "",
                "**Not measured**",
                "",
                "- FORMATTING: enable `quality.formatting` in `.quality.yml` (google-java-format)",
                "- CODE_STYLE: enable `quality.checkstyle`, `quality.pmd` or `quality.spotbugs` in `.quality.yml`",
                "- ARCHITECTURE: enable `quality.architecture` in `.quality.yml` (ArchUnit)",
                "- TESTING: not part of the gate: tests, coverage and mutation run in `server-tests.yml`",
                "- DEPENDENCY: enable `quality.dependencies` in `.quality.yml` (CycloneDX + osv-scanner)",
                "- CONTRACT: enable `quality.contracts` in `.quality.yml` (oasdiff); it runs only when a baseline "
                        + "exists, and is skipped while the spec is missing in the base",
                "",
                "**Overall score: 85**",
                "",
                "Baseline: base1 (merge-base of the PR)",
                "",
                "Config changes in this PR apply after merge.",
                "",
                "Full report: artifact quality-gate-report",
                ""));
        assertThat(r.annotations()).hasSize(2);
        assertThat(r.annotations().get(0).level()).isEqualTo("failure");
        assertThat(r.annotations().get(0).path()).isEqualTo("src/A.java");
        assertThat(r.annotations().get(0).title()).isEqualTo("spotbugs RULE_f1");
        assertThat(r.annotations().get(0).message()).isEqualTo("bad bug");
        assertThat(r.annotations().get(1).level()).isEqualTo("warning");
    }

    @Test
    void prControlledText_cannotBreakTableOrInjectHtml() {
        GateSummary s = new GateSummary(GateResult.ERROR, "h", "b", "n|`<img src=x>`\n# h", null);
        CheckRendering r = renderer.render(s, List.of(), List.of(), false, List.of("boom <script>|\n[x](http://e)"),
                CheckFixtures.FOOTER);
        assertThat(r.summary()).doesNotContain("<img").doesNotContain("<script>").doesNotContain("[x](");
        assertThat(r.summary()).contains("&lt;img src=x&gt;").contains("\\|").contains("\\`");
        assertThat(r.summary()).doesNotContain("\n# h");
    }

    @Test
    void conclusionMapping() {
        assertThat(conclusion(GateResult.PASSED)).isEqualTo("success");
        assertThat(conclusion(GateResult.FAILED)).isEqualTo("failure");
        assertThat(conclusion(GateResult.ERROR)).isEqualTo("failure");
        assertThat(conclusion(GateResult.NO_BASELINE)).isEqualTo("neutral");
        assertThat(conclusion(GateResult.SKIPPED_FORK)).isEqualTo("neutral");
    }

    @Test
    void cappedAt500_noteInSummary() {
        List<Finding> many = new ArrayList<>();
        for (int i = 0; i < 600; i++) {
            many.add(CheckFixtures.finding("n" + i, Category.BUG, Severity.MAJOR, "src/F" + i + ".java", 1, "m",
                    BaselineStatus.NEW, true, false));
        }
        CheckRendering r = renderer.render(CheckFixtures.summary(GateResult.PASSED), many, List.of(), false,
                List.of(), CheckFixtures.FOOTER);
        assertThat(r.annotations()).hasSize(500);
        assertThat(r.summary()).contains("Showing 500 of 600 annotations");
    }

    @Test
    void remediationHint_appendedToAnnotationMessage() {
        var hinted = CheckFixtures.withRemediation(CheckFixtures.three().get(0), "Use X");
        CheckRendering r = renderer.render(CheckFixtures.summary(GateResult.FAILED), List.of(hinted), List.of(),
                false, List.of(), "f");
        assertThat(r.annotations().get(0).message()).isEqualTo("bad bug\n\nHint: Use X");
        assertThat(r.annotations().get(0).title()).isEqualTo("spotbugs RULE_f1");
    }

    @Test
    void unsafePaths_countedButNeverAnnotated() {
        List<Finding> fs = new ArrayList<>();
        for (String p : new String[] {null, "", "  ", "/etc/x", "\\x", "C:\\x", "../x", "a/../b", "a\\..\\b"}) {
            fs.add(CheckFixtures.finding("p" + fs.size(), Category.BUG, Severity.MAJOR, p, 1, "m",
                    BaselineStatus.NEW, true, true));
        }
        fs.add(CheckFixtures.finding("ok", Category.BUG, Severity.MAJOR, "a..b/c.java", 1, "m",
                BaselineStatus.NEW, true, true));
        CheckRendering r = renderer.render(CheckFixtures.summary(GateResult.FAILED), fs, List.of(), false,
                List.of(), "f");
        assertThat(r.annotations()).hasSize(1);
        assertThat(r.annotations().get(0).path()).isEqualTo("a..b/c.java");
        assertThat(r.summary()).contains("10 new findings (10 gating");
    }

    @Test
    void notEvaluated_error_noCountsNoTableNoEmptyBaseline() {
        GateSummary s = new GateSummary(GateResult.ERROR, "h", null, null, null);
        String md = renderer.render(s, List.of(), List.of(), false, List.of("boom"), "f").summary();
        assertThat(md).contains("Not evaluated: boom").contains("- boom")
                .doesNotContain("new findings").doesNotContain("| Category").doesNotContain("Baseline");
    }

    @Test
    void notEvaluated_noBaselineAndSkippedFork() {
        String nb = renderer.render(new GateSummary(GateResult.NO_BASELINE, "h", "", "no baseline on default branch",
                null), List.of(), List.of(), false, List.of(), "f").summary();
        assertThat(nb).contains("Not evaluated: no baseline on default branch").doesNotContain("new findings")
                .doesNotContain("Baseline:  (");
        String fork = renderer.render(new GateSummary(GateResult.SKIPPED_FORK, "h", "", "fork PR, gate skipped",
                null), List.of(), List.of(), false, List.of(), "f").summary();
        assertThat(fork).contains("Not evaluated: fork PR, gate skipped").doesNotContain("| Category")
                .doesNotContain("Baseline");
    }

    @Test
    void mentionsIssueRefsAndUrls_areNeutralised() {
        GateSummary s = new GateSummary(GateResult.FAILED, "h", "b", "@octocat #12 http://x.y www.z.io", 
                CheckFixtures.summary(GateResult.FAILED).scores());
        String md = renderer.render(s, List.of(), List.of(), false, List.of("@octocat #12 https://x.y"), "f")
                .summary();
        assertThat(md).doesNotContain("@octocat").doesNotContain("#12").doesNotContain("http://")
                .doesNotContain("https://").doesNotContain("www.z");
        assertThat(md).contains("@​octocat");
    }

    @Test
    void summaryBounded_manyErrorsAndHugeFooter_validAndWithin60000() {
        List<String> errors = new ArrayList<>();
        for (int i = 0; i < 5000; i++) {
            errors.add("error " + i + " " + "x".repeat(400));
        }
        GateSummary s = CheckFixtures.summary(GateResult.ERROR);
        String md = renderer.render(s, List.of(), List.of(), false, errors, "f").summary();
        assertThat(md.length()).isLessThanOrEqualTo(60000);
        assertThat(md).contains("and 4980 more");

        String huge = renderer.render(s, List.of(), List.of(), false, List.of(), CheckFixtures.astral(40000))
                .summary();
        assertThat(huge.length()).isLessThanOrEqualTo(60000);
        assertThat(huge).contains("Summary truncated; see report.json in the artifact");
        assertThat(new String(huge.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                java.nio.charset.StandardCharsets.UTF_8)).isEqualTo(huge);
    }

    @Test
    void annotationMessageCutMidPair_neverLoneSurrogate() {
        Finding f = CheckFixtures.finding("s", Category.BUG, Severity.MAJOR, "a.java", 1,
                "a" + CheckFixtures.astral(1500), BaselineStatus.NEW, true, true);
        String m = renderer.render(CheckFixtures.summary(GateResult.FAILED), List.of(f), List.of(), false,
                List.of(), "f").annotations().get(0).message();
        assertThat(m.length()).isLessThanOrEqualTo(2000);
        assertThat(new String(m.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                java.nio.charset.StandardCharsets.UTF_8)).isEqualTo(m);
    }

    private String conclusion(GateResult g) {
        return renderer.render(new GateSummary(g, "h", "b", "", null), List.of(), List.of(), false, List.of(), "f")
                .conclusion();
    }
}
