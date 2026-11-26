package dev.qualitygate.ci.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.shared.kernel.ChangedFile;
import dev.qualitygate.shared.kernel.PrDiff;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class UnifiedDiffParserTest {

    private static String fixture(String name) throws IOException {
        try (InputStream in = UnifiedDiffParserTest.class.getResourceAsStream("/fixtures/ci/diffs/" + name + ".diff")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static ChangedFile only(PrDiff d) {
        assertThat(d.files()).hasSize(1);
        return d.files().get(0);
    }

    @Test
    void modifiedFile_patchHoldsHunks_touchesAddedLinesOnly() throws IOException {
        PrDiff d = UnifiedDiffParser.parse(fixture("modified"));
        ChangedFile f = only(d);
        assertThat(f.path()).isEqualTo("mod/Mod.java");
        assertThat(f.previousPath()).isNull();
        assertThat(f.patch()).contains("@@ -10,0 +10 @@").contains("+added after ten").doesNotContain("diff --git");
        assertThat(d.touches("mod/Mod.java", 10, 10)).isTrue();
        assertThat(d.touches("mod/Mod.java", 9, 9)).isFalse();
        assertThat(d.touches("mod/Mod.java", 2, 3)).isFalse(); // pure deletion touches no new line
    }

    @Test
    void renameR100_previousPathSet_patchEmpty_notTouched() throws IOException {
        PrDiff d = UnifiedDiffParser.parse(fixture("rename-r100"));
        ChangedFile f = only(d);
        assertThat(f.path()).isEqualTo("ren/New.java");
        assertThat(f.previousPath()).isEqualTo("ren/Old.java");
        assertThat(f.patch()).isEmpty();
        assertThat(d.touches("ren/New.java", 1, 20)).isFalse();
        assertThat(d.renames()).containsEntry("ren/Old.java", "ren/New.java");
    }

    @Test
    void renameWithEdit_R075_previousPathSet_hunksKept() throws IOException {
        PrDiff d = UnifiedDiffParser.parse(fixture("rename-r075"));
        ChangedFile f = only(d);
        assertThat(f.path()).isEqualTo("ren/Edited.java");
        assertThat(f.previousPath()).isEqualTo("ren/Edit.java");
        assertThat(f.patch()).contains("+edited line four");
        assertThat(d.touches("ren/Edited.java", 4, 4)).isTrue();
        assertThat(d.touches("ren/Edited.java", 5, 8)).isFalse();
    }

    @Test
    void binaryFile_patchNull_wholeFileTouched() throws IOException {
        PrDiff d = UnifiedDiffParser.parse(fixture("binary"));
        assertThat(d.files()).extracting(ChangedFile::path).containsExactly("bin/img.bin", "bin/new.bin");
        assertThat(d.files()).allSatisfy(f -> assertThat(f.patch()).isNull());
        assertThat(d.touches("bin/img.bin", 1, 1)).isTrue();
        assertThat(d.touches("bin/new.bin", 7, 9)).isTrue();
    }

    @Test
    void deletedFile_keptWithEmptyPatch_neverTouched() throws IOException {
        PrDiff d = UnifiedDiffParser.parse(fixture("deleted"));
        ChangedFile f = only(d);
        assertThat(f.path()).isEqualTo("del/Gone.java");
        assertThat(f.patch()).isEmpty();
        assertThat(d.touches("del/Gone.java", 1, 3)).isFalse();
    }

    @Test
    void newFile_allLinesTouched() throws IOException {
        PrDiff d = UnifiedDiffParser.parse(fixture("new-file"));
        ChangedFile f = only(d);
        assertThat(f.path()).isEqualTo("fresh/Fresh.java");
        assertThat(f.previousPath()).isNull();
        assertThat(f.patch()).startsWith("@@ -0,0 +1,3 @@");
        assertThat(d.touches("fresh/Fresh.java", 1, 1)).isTrue();
        assertThat(d.touches("fresh/Fresh.java", 3, 3)).isTrue();
        assertThat(d.touches("fresh/Fresh.java", 4, 4)).isFalse();
    }

    @Test
    void pathsWithSpacesAndOctalEscapedUnicode() throws IOException {
        PrDiff d = UnifiedDiffParser.parse(fixture("paths-spaces-unicode"));
        assertThat(d.files()).extracting(ChangedFile::path).containsExactly("space/with space.java", "é.java");
        assertThat(d.touches("space/with space.java", 5, 5)).isTrue();
        assertThat(d.touches("é.java", 5, 5)).isTrue();
        assertThat(d.touches("é.java", 4, 4)).isFalse();
    }

    @Test
    void pathsWithQuoteCharacterAndTrailingTab() throws IOException {
        PrDiff d = UnifiedDiffParser.parse(fixture("paths-quote"));
        ChangedFile f = only(d);
        assertThat(f.path()).isEqualTo("we\"ird sp.java");
        assertThat(d.touches("we\"ird sp.java", 2, 2)).isTrue();
    }

    @Test
    void binaryRenameWithoutHunks_usesRenameLines() {
        String diff = "diff --git a/old name.png b/new name.png\n"
                + "similarity index 90%\n"
                + "rename from old name.png\n"
                + "rename to new name.png\n"
                + "Binary files a/old name.png and b/new name.png differ\n";
        ChangedFile f = only(UnifiedDiffParser.parse(diff));
        assertThat(f.path()).isEqualTo("new name.png");
        assertThat(f.previousPath()).isEqualTo("old name.png");
        assertThat(f.patch()).isNull();
    }

    @Test
    void binaryWithSpacesInPath_resolvedFromDiffHeader() {
        String diff = "diff --git a/my img.png b/my img.png\n"
                + "index 1..2 100644\n"
                + "Binary files a/my img.png and b/my img.png differ\n";
        assertThat(only(UnifiedDiffParser.parse(diff)).path()).isEqualTo("my img.png");
    }

    @Test
    void emptyDiff_emptyPrDiff() {
        assertThat(UnifiedDiffParser.parse("").files()).isEmpty();
        assertThat(UnifiedDiffParser.parse("   \n\n").files()).isEmpty();
        assertThat(UnifiedDiffParser.parse(null).files()).isEmpty();
    }

    @Test
    void combinedDiff_keepsOrderAndSeparatesFiles() throws IOException {
        PrDiff d = UnifiedDiffParser.parse(fixture("modified") + fixture("new-file") + fixture("deleted"));
        assertThat(d.files()).extracting(ChangedFile::path)
                .containsExactly("mod/Mod.java", "fresh/Fresh.java", "del/Gone.java");
        assertThat(d.files().get(0).patch()).doesNotContain("fresh");
    }

    @Test
    void contentLookingLikeHeadersInsideHunk_isNotMisread() {
        String diff = "diff --git a/a.txt b/a.txt\n"
                + "--- a/a.txt\n"
                + "+++ b/a.txt\n"
                + "@@ -1,0 +1,2 @@\n"
                + "+++ b/evil.txt\n"
                + "+rename to evil.txt\n";
        ChangedFile f = only(UnifiedDiffParser.parse(diff));
        assertThat(f.path()).isEqualTo("a.txt");
        assertThat(f.previousPath()).isNull();
    }

    @Test
    void malformedInput_neverThrows_sectionsWithoutPathAreDropped() {
        String[] inputs = {
            "diff --git",
            "diff --git a/x",
            "diff --git \"a/unterminated b/x\n",
            "diff --git a/x b/x\n--- a/x\n+++ b/x\n@@ -1,3 +",
            "diff --git a/x b/x\n--- a/x\n+++ b/x\n@@ garbage @@\n+line\n",
            "diff --git a/x b/x\n--- \"a/\\\n+++ \"b/\\9\n",
            "diff --git \"a/\\3\" \"b/\\777\\\"\n--- \"\\\n",
            "random text\n@@ -1 +1 @@\n+x\n",
            "\u0000\u0000\r\r\n\n--- \n+++ \n",
        };
        for (String in : inputs) {
            PrDiff d = UnifiedDiffParser.parse(in);
            assertThat(d).isNotNull();
            assertThat(d.files()).isNotNull();
            d.touches("x", 1, 10);
        }
        assertThat(UnifiedDiffParser.parse("random text\n@@ -1 +1 @@\n+x\n").files()).isEmpty();
        PrDiff truncated = UnifiedDiffParser.parse("diff --git a/x b/x\n--- a/x\n+++ b/x\n@@ -1,3 +");
        assertThat(only(truncated).path()).isEqualTo("x");
        assertThat(truncated.touches("x", 1, 100)).isFalse();
    }

    @Test
    void hugeSingleLine_isHandledLinearly() {
        String big = "x".repeat(5_000_000);
        String diff = "diff --git a/x b/x\n--- a/x\n+++ b/x\n@@ -0,0 +1 @@\n+" + big + "\n";
        PrDiff d = UnifiedDiffParser.parse(diff);
        assertThat(d.touches("x", 1, 1)).isTrue();
        PrDiff hugeHeader = UnifiedDiffParser.parse("diff --git " + big + "\n--- " + big + "\n");
        assertThat(hugeHeader).isNotNull();
    }
}
