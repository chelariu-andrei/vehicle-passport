package dev.qualitygate.finding.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.Severity;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FingerprinterTest {

    private final Fingerprinter fingerprinter = new Fingerprinter();

    private static RawFinding raw(String file, Integer line, Integer endLine, String message) {
        return new RawFinding("checkstyle", "MethodLength", null, Category.CODE_STYLE, Severity.MAJOR,
                file, line, endLine, message, Map.of());
    }

    private String one(RawFinding f, List<String> lines) {
        return fingerprinter.fingerprints(List.of(f), p -> lines).get(0);
    }

    @Test
    void sameFindingAfterLinesInsertedAbove_keepsFingerprint() {
        List<String> before = List.of("a", "b", "c", "d", "e", "f", "g", "h", "i", "int x = 1;");
        List<String> after = List.of("a", "b", "c", "d", "e", "f", "g", "h", "i", "n1", "n2", "n3", "n4", "n5",
                "int x = 1;");
        assertThat(one(raw("A.java", 10, 10, "m"), before)).isEqualTo(one(raw("A.java", 15, 15, "m"), after));
    }

    @Test
    void contentChange_changesFingerprint() {
        assertThat(one(raw("A.java", 1, 1, "m"), List.of("int x = 1;")))
                .isNotEqualTo(one(raw("A.java", 1, 1, "m"), List.of("int x = 2;")));
    }

    @Test
    void crlfAndLf_sameFingerprint() {
        assertThat(one(raw("A.java", 1, 1, "m"), List.of("int  x = 1;\r")))
                .isEqualTo(one(raw("A.java", 1, 1, "m"), List.of("  int x = 1;")));
    }

    @Test
    void duplicateFindingsInFile_getDistinctFingerprints_andRemovingFirstKeepsSecondsFingerprint() {
        List<String> lines = List.of("dup();", "other();", "dup();");
        RawFinding first = raw("A.java", 1, 1, "m");
        RawFinding second = raw("A.java", 3, 3, "m");
        List<String> base = fingerprinter.fingerprints(List.of(first, second), p -> lines);
        assertThat(base.get(0)).isNotEqualTo(base.get(1));
        List<String> afterRemoval = fingerprinter.fingerprints(List.of(second), p -> lines);
        assertThat(afterRemoval.get(0)).isEqualTo(base.get(0));
    }

    @Test
    void occurrenceIndexFollowsLineOrder_notInputOrder() {
        List<String> lines = List.of("dup();", "dup();");
        RawFinding first = raw("A.java", 1, 1, "m");
        RawFinding second = raw("A.java", 2, 2, "m");
        List<String> ordered = fingerprinter.fingerprints(List.of(first, second), p -> lines);
        List<String> reversed = fingerprinter.fingerprints(List.of(second, first), p -> lines);
        assertThat(reversed).containsExactly(ordered.get(1), ordered.get(0));
    }

    @Test
    void multiLineRange_usesAllLines() {
        List<String> lines = List.of("a", "b", "c");
        assertThat(one(raw("A.java", 1, 2, "m"), lines)).isNotEqualTo(one(raw("A.java", 1, 1, "m"), lines));
    }

    @Test
    void noFile_usesMessage() {
        String a = one(raw(null, null, null, "msg one"), List.of());
        assertThat(a).isEqualTo(one(raw(null, null, null, "msg one"), List.of()));
        assertThat(a).isNotEqualTo(one(raw(null, null, null, "msg two"), List.of()));
        assertThat(a).matches("[0-9a-f]{64}");
    }

    @Test
    void severityAtLeast() {
        assertThat(Severity.MAJOR.atLeast(Severity.MAJOR)).isTrue();
        assertThat(Severity.CRITICAL.atLeast(Severity.MAJOR)).isTrue();
        assertThat(Severity.MINOR.atLeast(Severity.MAJOR)).isFalse();
    }

    @Test
    void tabsAndSpaces_sameFingerprint() {
        assertThat(one(raw("A.java", 1, 1, "m"), List.of("int	x  =	1;")))
                .isEqualTo(one(raw("A.java", 1, 1, "m"), List.of("int x = 1;")));
    }

    @Test
    void lineBeyondEndOfFile_usesMessage() {
        List<String> lines = List.of("a", "b");
        assertThat(one(raw("A.java", 9, 9, "msg"), lines)).isEqualTo(one(raw("A.java", null, null, "msg"), lines));
        assertThat(one(raw("A.java", 9, 9, "msg"), lines)).isNotEqualTo(one(raw("A.java", 9, 9, "other"), lines));
    }

    /** A file-level finding (formatting: no line) fingerprints on tool, rule, file and message, not on content. */
    @Test
    void nullLineFindingsUseMessage_andSurviveUnrelatedEdits() {
        RawFinding f = new RawFinding("formatting", "NotFormatted", null, Category.FORMATTING, Severity.MINOR,
                "server/A.java", null, null, "File is not formatted with google-java-format: server/A.java", Map.of());

        String before = one(f, List.of("class A {", "  int x;", "}"));
        String afterEdit = one(f, List.of("// header", "class A {", "  int y;", "  int z;", "}"));

        assertThat(afterEdit).isEqualTo(before);
        assertThat(one(f, null)).isEqualTo(before);
        RawFinding other = new RawFinding("formatting", "NotFormatted", null, Category.FORMATTING, Severity.MINOR,
                "server/B.java", null, null, "File is not formatted with google-java-format: server/B.java", Map.of());
        assertThat(one(other, List.of("class A {", "  int x;", "}"))).isNotEqualTo(before);
    }
}
