package dev.qualitygate.analysis.infrastructure.adapter.dependencies;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.qualitygate.analysis.application.port.out.BinaryStep;
import dev.qualitygate.finding.domain.service.BaselineDiff;
import dev.qualitygate.finding.domain.service.Fingerprinter;
import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.ContractConfig;
import dev.qualitygate.shared.kernel.Finding;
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
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OsvAdapterTest {

    private static final Path FIXTURE = Path.of("src/test/resources/fixtures/osv/osv.json");

    private final OsvAdapter adapter = new OsvAdapter();

    @TempDir
    Path repo;

    private static QualityConfig cfg(boolean dependencies) {
        return new QualityConfig(25, List.of("server"), Severity.MAJOR, false, new ToolConfig(false, ""),
                new ToolConfig(false, ""), new SpotbugsConfig(false, false, "medium"), false, FormattingConfig.OFF,
                new ToolConfig(dependencies, ""), ContractConfig.OFF, List.of(), "", "hash");
    }

    private Path report(String content) throws IOException {
        Path r = repo.resolve("server/target/qg/osv.json");
        Files.createDirectories(r.getParent());
        Files.writeString(r, content);
        return r;
    }

    @Test
    void declaresDependencyAndIsOffByDefault() {
        assertThat(adapter.tool()).isEqualTo("osv");
        assertThat(adapter.categories()).containsExactly(Category.DEPENDENCY);
        assertThat(adapter.enabled(cfg(false))).isFalse();
        assertThat(adapter.enabled(cfg(true))).isTrue();
        assertThat(adapter.reportGlobs()).containsExactly("target/qg/osv.json");
    }

    @Test
    void stepReadsTheSbomAndTreatsExitOneAsFindings() {
        List<BinaryStep> steps = adapter.binarySteps(cfg(true), repo);

        assertThat(steps).hasSize(1);
        BinaryStep step = steps.getFirst();
        assertThat(step.argv()).containsExactly("osv-scanner", "scan", "-L", "target/bom.json", "--format", "json",
                "--output-file", "target/qg/osv.json");
        assertThat(step.okExitCodes()).containsExactlyInAnyOrder(0, 1);
        assertThat(step.stderrIsError()).as("osv-scanner logs progress to stderr").isFalse();
        assertThat(step.report()).isEqualTo("target/qg/osv.json");
    }

    @Test
    void mapsAdvisoriesOncePerGroupWithRuleUrlFileAndNoLine() {
        List<RawFinding> found = adapter.parse(List.of(FIXTURE), repo, "server");

        assertThat(found).extracting(RawFinding::rule).containsExactly("GHSA-jfh8-c2jp-5v3q", "GHSA-8489-44mv-ggj8",
                "GHSA-7rjr-3q55-vv33", "GHSA-low", "GHSA-high", "GHSA-none");
        RawFinding first = found.getFirst();
        assertThat(first.tool()).isEqualTo("osv");
        assertThat(first.category()).isEqualTo(Category.DEPENDENCY);
        assertThat(first.ruleUrl()).isEqualTo("https://osv.dev/GHSA-jfh8-c2jp-5v3q");
        assertThat(first.file()).isEqualTo("server/pom.xml");
        assertThat(first.line()).isNull();
        assertThat(first.message())
                .isEqualTo("org.apache.logging.log4j:log4j-core:2.14.1 is affected by GHSA-jfh8-c2jp-5v3q");
        assertThat(first.rawEntry()).containsEntry("summary", "Remote code injection in Log4j")
                .containsEntry("aliases", "CVE-2021-44228");
    }

    @Test
    void mapsSeverityFromLabelThenScore_unknownIsMinor() {
        List<RawFinding> found = adapter.parse(List.of(FIXTURE), repo, "server");

        assertThat(found).extracting(RawFinding::severity).containsExactly(
                Severity.CRITICAL,  // CRITICAL label
                Severity.MINOR,     // MODERATE label
                Severity.CRITICAL,  // no label, group score 9.0
                Severity.INFO,      // LOW label
                Severity.MAJOR,     // HIGH label
                Severity.MINOR);    // nothing: unknown
    }

    @Test
    void rootModuleUsesPomAtTheRoot() {
        assertThat(adapter.parse(List.of(FIXTURE), repo, ".")).extracting(RawFinding::file).containsOnly("pom.xml");
    }

    @Test
    void emptyResultIsNotAnError() throws IOException {
        assertThat(adapter.parse(List.of(report("{\"results\": []}")), repo, "server")).isEmpty();
        assertThat(adapter.parse(List.of(report("{}")), repo, "server")).isEmpty();
    }

    @Test
    void malformedReportFails() throws IOException {
        for (String bad : List.of("", "not json", "[]", "{\"results\": 3}", "{\"results\": [{\"packages\": [{}]}]}",
                "{\"results\": [", "null")) {
            Path r = report(bad);
            assertThatThrownBy(() -> adapter.parse(List.of(r), repo, "server"))
                    .as(bad).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void fingerprintIsStableAndEqualInBaseAndHead() {
        // base and head are scanned in the same job; the same dependency gives the same fingerprint, so a CVE that
        // is published today does not turn the PR red when the PR did not touch dependencies.
        List<RawFinding> base = adapter.parse(List.of(FIXTURE), repo, "server");
        List<RawFinding> head = adapter.parse(List.of(FIXTURE), repo, "server");
        Fingerprinter fingerprinter = new Fingerprinter();
        List<String> baseFp = fingerprinter.fingerprints(base, f -> null);
        List<String> headFp = fingerprinter.fingerprints(head, f -> null);

        assertThat(headFp).isEqualTo(baseFp).doesNotHaveDuplicates();

        List<Finding> classified = new BaselineDiff().classify(toFindings(head, headFp), Set.copyOf(baseFp));
        assertThat(classified).extracting(Finding::status).containsOnly(BaselineStatus.EXISTING);
    }

    @Test
    void aNewVersionOfTheSamePackageIsANewFinding() {
        List<RawFinding> base = adapter.parse(List.of(FIXTURE), repo, "server");
        RawFinding moved = new RawFinding("osv", "GHSA-low", "https://osv.dev/GHSA-low", Category.DEPENDENCY,
                Severity.INFO, "server/pom.xml", null, null, "com.example:lib:1.1 is affected by GHSA-low", Map.of());
        Fingerprinter fingerprinter = new Fingerprinter();
        Set<String> baseFp = Set.copyOf(fingerprinter.fingerprints(base, f -> null));

        List<Finding> classified = new BaselineDiff().classify(
                toFindings(List.of(moved), fingerprinter.fingerprints(List.of(moved), f -> null)), baseFp);

        assertThat(classified).extracting(Finding::status).containsExactly(BaselineStatus.NEW);
    }

    private static List<Finding> toFindings(List<RawFinding> raw, List<String> fingerprints) {
        return IntStream.range(0, raw.size())
                .mapToObj(i -> new Finding(UUID.randomUUID(), fingerprints.get(i), raw.get(i), List.of(), 0,
                        BaselineStatus.EXISTING, false, false, null, null, false, null))
                .toList();
    }
}
