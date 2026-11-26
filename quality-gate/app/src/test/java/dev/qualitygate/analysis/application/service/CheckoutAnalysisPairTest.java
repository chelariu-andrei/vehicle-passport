package dev.qualitygate.analysis.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.analysis.application.port.out.BinaryToolPort;
import dev.qualitygate.analysis.application.port.out.PairAnalyzerPort;
import dev.qualitygate.analysis.infrastructure.adapter.contract.OasdiffAdapter;
import dev.qualitygate.finding.domain.service.Fingerprinter;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.ContractConfig;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.FormattingConfig;
import dev.qualitygate.shared.kernel.PairAnalysis;
import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.Severity;
import dev.qualitygate.shared.kernel.SpotbugsConfig;
import dev.qualitygate.shared.kernel.ToolConfig;
import dev.qualitygate.shared.kernel.Toolset;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The pair analyzers (base against head) behind {@code AnalyzeCheckoutUseCase.comparePair}. */
class CheckoutAnalysisPairTest {

    private static final Toolset TOOLSET = new Toolset("2", Map.of());

    @TempDir
    Path base;

    @TempDir
    Path head;

    private static QualityConfig cfg(boolean contracts) {
        return new QualityConfig(25, List.of("server"), Severity.MAJOR, false, new ToolConfig(false, ""),
                new ToolConfig(false, ""), new SpotbugsConfig(false, false, "medium"), false, FormattingConfig.OFF,
                new ToolConfig(false, ""), new ContractConfig(contracts, "contracts/openapi.yaml"), List.of(), "",
                "hash");
    }

    private static CheckoutAnalysisService service(PairAnalyzerPort... pairs) {
        BinaryToolPort none = (workdir, argv, timeout) -> {
            throw new IllegalStateException("no binary tool expected");
        };
        return new CheckoutAnalysisService(List.of(), List.of(pairs), () -> {
            throw new IllegalStateException("no maven expected");
        }, () -> none, () -> TOOLSET, new Fingerprinter()::fingerprints, Duration.ofMinutes(1));
    }

    private static PairAnalyzerPort fake(boolean compared, RuntimeException failure, List<RawFinding> found,
                                         List<Path[]> calls) {
        return new PairAnalyzerPort() {
            @Override
            public String tool() {
                return "oasdiff";
            }

            @Override
            public Set<Category> categories() {
                return EnumSet.of(Category.CONTRACT);
            }

            @Override
            public boolean enabled(QualityConfig c) {
                return c.contracts().enabled();
            }

            @Override
            public PairResult compare(Path baseRoot, Path headRoot, QualityConfig c) {
                calls.add(new Path[] {baseRoot, headRoot});
                if (failure != null) {
                    throw failure;
                }
                return new PairResult(found, compared ? List.of() : List.of("skipped"), compared);
            }
        };
    }

    private static RawFinding breaking(String message) {
        return new RawFinding("oasdiff", "api-path-removed-without-deprecation", null, Category.CONTRACT,
                Severity.CRITICAL, "contracts/openapi.yaml", null, null, message, Map.of());
    }

    @Test
    void findingsAreFingerprintedAndUnevaluated() {
        List<Path[]> calls = new ArrayList<>();
        PairAnalysis r = service(fake(true, null, List.of(breaking("GET /a: removed"), breaking("GET /b: removed")),
                calls)).comparePair(base, head, cfg(true));

        assertThat(r.succeeded()).isTrue();
        assertThat(r.findings()).hasSize(2);
        assertThat(r.findings()).extracting(Finding::fingerprint).doesNotHaveDuplicates().allSatisfy(
                fp -> assertThat(fp).hasSize(64));
        assertThat(r.findings()).allSatisfy(f -> {
            assertThat(f.raw().category()).isEqualTo(Category.CONTRACT);
            assertThat(f.inDiff()).isFalse();
            assertThat(f.gating()).isFalse();
        });
        assertThat(r.measured()).containsExactly(Category.CONTRACT);
        assertThat(calls).singleElement().satisfies(c -> {
            assertThat(c[0]).isEqualTo(base.toAbsolutePath().normalize());
            assertThat(c[1]).isEqualTo(head.toAbsolutePath().normalize());
        });
    }

    @Test
    void skippedComparisonMeasuresNothingAndKeepsTheNote() {
        PairAnalysis r = service(fake(false, null, List.of(), new ArrayList<>())).comparePair(base, head, cfg(true));

        assertThat(r.succeeded()).isTrue();
        assertThat(r.findings()).isEmpty();
        assertThat(r.measured()).isEmpty();
        assertThat(r.notes()).containsExactly("skipped");
    }

    @Test
    void disabledAnalyzerIsNeverCalled() {
        List<Path[]> calls = new ArrayList<>();

        PairAnalysis r = service(fake(true, null, List.of(breaking("x")), calls)).comparePair(base, head, cfg(false));

        assertThat(calls).isEmpty();
        assertThat(r.findings()).isEmpty();
        assertThat(r.measured()).isEmpty();
    }

    @Test
    void toolFailureIsAFailedResultNotAnException() {
        PairAnalysis r = service(fake(true, new IllegalStateException("oasdiff exited with code 102: bad spec"),
                List.of(), new ArrayList<>())).comparePair(base, head, cfg(true));

        assertThat(r.succeeded()).isFalse();
        assertThat(r.error()).contains("oasdiff could not compare").contains("code 102");
    }

    @Test
    void realAdapterRejectsAnEscapingSpecPathAsAFailedResult() throws IOException {
        Files.createDirectories(base.resolve("contracts"));
        QualityConfig escaping = new QualityConfig(25, List.of("server"), Severity.MAJOR, false,
                new ToolConfig(false, ""), new ToolConfig(false, ""), new SpotbugsConfig(false, false, "medium"),
                false, FormattingConfig.OFF, new ToolConfig(false, ""), new ContractConfig(true, "../x.yaml"),
                List.of(), "", "hash");

        PairAnalysis r = service(new OasdiffAdapter(() -> (w, a, t) -> {
            throw new IllegalStateException("must not run");
        })).comparePair(base, head, escaping);

        assertThat(r.succeeded()).isFalse();
        assertThat(r.error()).contains("path escapes repository");
    }
}
