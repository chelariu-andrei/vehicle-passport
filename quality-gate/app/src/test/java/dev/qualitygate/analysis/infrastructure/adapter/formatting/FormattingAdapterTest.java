package dev.qualitygate.analysis.infrastructure.adapter.formatting;

import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.analysis.application.port.out.BinaryStep;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.ContractConfig;
import dev.qualitygate.shared.kernel.FormattingConfig;
import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.Severity;
import dev.qualitygate.shared.kernel.SpotbugsConfig;
import dev.qualitygate.shared.kernel.ToolConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FormattingAdapterTest {

    private final FormattingAdapter adapter = new FormattingAdapter();

    @TempDir
    Path repo;

    private static QualityConfig cfg(boolean enabled, String style) {
        return new QualityConfig(25, List.of("server"), Severity.MAJOR, false, new ToolConfig(true, "preset:default"),
                new ToolConfig(true, "preset:default"), new SpotbugsConfig(true, true, "medium"), true,
                new FormattingConfig(enabled, style), new ToolConfig(false, ""), ContractConfig.OFF, List.of(), "",
                "hash");
    }

    private Path report(String content) throws IOException {
        Path r = repo.resolve("server/target/qg/formatting.txt");
        Files.createDirectories(r.getParent());
        Files.writeString(r, content);
        return r;
    }

    private void write(String rel, String content) throws IOException {
        Path p = repo.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, content);
    }

    @Test
    void declaresFormattingAndIsOffByDefault() {
        assertThat(adapter.tool()).isEqualTo("formatting");
        assertThat(adapter.categories()).containsExactly(Category.FORMATTING);
        assertThat(adapter.enabled(cfg(false, "aosp"))).isFalse();
        assertThat(adapter.enabled(cfg(true, "aosp"))).isTrue();
        assertThat(adapter.reportGlobs()).containsExactly("target/qg/formatting.txt");
    }

    @Test
    void oneFindingPerUnformattedFile() throws IOException {
        Path r = report("src/main/java/a/B.java\nsrc/test/java/a/BTest.java\nsrc/main/java/a/B.java\n");

        List<RawFinding> out = adapter.parse(List.of(r), repo, "server");

        assertThat(out).hasSize(2);
        RawFinding f = out.get(0);
        assertThat(f.tool()).isEqualTo("formatting");
        assertThat(f.rule()).isEqualTo("NotFormatted");
        assertThat(f.category()).isEqualTo(Category.FORMATTING);
        assertThat(f.severity()).isEqualTo(Severity.MINOR);
        assertThat(f.file()).isEqualTo("server/src/main/java/a/B.java");
        assertThat(f.line()).isNull();
        assertThat(f.autoFixable()).isTrue();
        assertThat(f.endLine()).isNull();
        assertThat(f.message()).contains("server/src/main/java/a/B.java");
        assertThat(out.get(1).file()).isEqualTo("server/src/test/java/a/BTest.java");
    }

    @Test
    void ignoresFilesOutsideSrc() throws IOException {
        Path r = report("pom.xml\ntarget/generated/G.java\nsrc/main/java/a/B.java\nsrc/main/resources/x.txt\n");

        assertThat(adapter.parse(List.of(r), repo, "server")).extracting(RawFinding::file)
                .containsExactly("server/src/main/java/a/B.java");
    }

    @Test
    void rootModuleHasNoPrefix_andWindowsSeparatorsAreNormalized() throws IOException {
        Path r = report("src\\main\\java\\a\\B.java\n");

        assertThat(adapter.parse(List.of(r), repo, ".")).extracting(RawFinding::file)
                .containsExactly("src/main/java/a/B.java");
    }

    @Test
    void emptyReportIsACleanModule() throws IOException {
        assertThat(adapter.parse(List.of(report("")), repo, "server")).isEmpty();
    }

    @Test
    void stepRunsGjfDryRunOverSrcJavaFilesOnly() throws IOException {
        write("server/src/main/java/a/B.java", "class B {}");
        write("server/src/test/java/a/BTest.java", "class BTest {}");
        write("server/src/main/resources/x.txt", "x");
        write("server/target/generated/G.java", "class G {}");
        write("server/pom.xml", "<project/>");

        List<BinaryStep> steps = adapter.binarySteps(cfg(true, "aosp"), repo.resolve("server"));

        assertThat(steps).hasSize(1);
        BinaryStep s = steps.get(0);
        assertThat(s.argv()).containsExactly("gjf", "--aosp", "--dry-run", "--set-exit-if-changed");
        assertThat(s.fileArgs()).containsExactly("src/main/java/a/B.java", "src/test/java/a/BTest.java");
        assertThat(s.report()).isEqualTo("target/qg/formatting.txt");
        assertThat(s.okExitCodes()).isEqualTo(Set.of(0, 1));
        assertThat(s.stderrIsError()).isTrue();
    }

    @Test
    void googleStyleOmitsTheAospFlag() throws IOException {
        write("server/src/main/java/a/B.java", "class B {}");

        BinaryStep s = adapter.binarySteps(cfg(true, "google"), repo.resolve("server")).get(0);

        assertThat(s.argv()).containsExactly("gjf", "--dry-run", "--set-exit-if-changed");
    }

    @Test
    void noSourcesMeansNoStep() throws IOException {
        write("server/pom.xml", "<project/>");

        assertThat(adapter.binarySteps(cfg(true, "aosp"), repo.resolve("server"))).isEmpty();
    }

    @Test
    void pathWithWhitespaceGoesOnTheCommandLine_becauseTheArgsFileSplitsOnWhitespace() throws IOException {
        write("server/src/main/java/a/B.java", "class B {}");
        write("server/src/main/java/my dir/C.java", "class C {}");

        BinaryStep s = adapter.binarySteps(cfg(true, "aosp"), repo.resolve("server")).get(0);

        assertThat(s.argv()).containsExactly("gjf", "--aosp", "--dry-run", "--set-exit-if-changed",
                "src/main/java/my dir/C.java");
        assertThat(s.fileArgs()).containsExactly("src/main/java/a/B.java");
    }
}
