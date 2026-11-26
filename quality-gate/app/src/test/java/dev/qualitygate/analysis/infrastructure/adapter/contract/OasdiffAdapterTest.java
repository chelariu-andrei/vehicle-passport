package dev.qualitygate.analysis.infrastructure.adapter.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.qualitygate.analysis.application.port.out.BinaryToolPort;
import dev.qualitygate.analysis.application.port.out.BinaryToolPort.ToolResult;
import dev.qualitygate.analysis.application.port.out.PairAnalyzerPort.PairResult;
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
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OasdiffAdapterTest {

    /** What oasdiff 1.41 prints for a renamed path (one ERR) plus a WARN and an INFO added by hand. */
    private static final String BREAKING = """
            [{"id":"api-path-removed-without-deprecation","text":"API path removed without deprecation","level":3,
              "operation":"GET","operationId":"listMyVehicles","path":"/vehicles","section":"paths",
              "baseSource":{"file":"/o/a.yaml","line":63,"column":5,"endLine":75,"endColumn":72},"fingerprint":"365c"},
             {"id":"response-optional-property-removed","text":"removed the optional property 'vin'","level":2,
              "operation":"GET","path":"/vehicles/{id}","section":"paths"},
             {"id":"endpoint-added","text":"added the new endpoint","level":1,"operation":"POST","path":"/x",
              "section":"paths"}]
            """;

    @TempDir
    Path base;

    @TempDir
    Path head;

    private final List<List<String>> argvs = new ArrayList<>();
    private final List<Path> workdirs = new ArrayList<>();
    private ToolResult answer = new ToolResult(0, false, "[]", "");

    private final BinaryToolPort fake = (workdir, argv, timeout) -> {
        argvs.add(argv);
        workdirs.add(workdir);
        return answer;
    };

    private final OasdiffAdapter adapter = new OasdiffAdapter(() -> fake);

    private static QualityConfig cfg(boolean enabled, String openapi) {
        return new QualityConfig(25, List.of("server"), Severity.MAJOR, false, new ToolConfig(false, ""),
                new ToolConfig(false, ""), new SpotbugsConfig(false, false, "medium"), false, FormattingConfig.OFF,
                new ToolConfig(false, ""), new ContractConfig(enabled, openapi), List.of(), "", "hash");
    }

    private static void spec(Path root, String rel) throws IOException {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, "openapi: 3.0.0\n");
    }

    @Test
    void declaresContractAndIsOffByDefault() {
        assertThat(adapter.tool()).isEqualTo("oasdiff");
        assertThat(adapter.categories()).containsExactly(Category.CONTRACT);
        assertThat(adapter.enabled(cfg(false, "contracts/openapi.yaml"))).isFalse();
        assertThat(adapter.enabled(cfg(true, "contracts/openapi.yaml"))).isTrue();
    }

    @Test
    void breakingChangeBecomesContractFinding_levelsMapToSeverity() throws IOException {
        spec(base, "contracts/openapi.yaml");
        spec(head, "contracts/openapi.yaml");
        answer = new ToolResult(0, false, BREAKING, "");

        PairResult r = adapter.compare(base, head, cfg(true, "contracts/openapi.yaml"));

        assertThat(r.compared()).isTrue();
        assertThat(r.notes()).isEmpty();
        assertThat(r.findings()).extracting(RawFinding::severity)
                .containsExactly(Severity.CRITICAL, Severity.MINOR, Severity.INFO);
        RawFinding f = r.findings().getFirst();
        assertThat(f.tool()).isEqualTo("oasdiff");
        assertThat(f.rule()).isEqualTo("api-path-removed-without-deprecation");
        assertThat(f.category()).isEqualTo(Category.CONTRACT);
        assertThat(f.file()).isEqualTo("contracts/openapi.yaml");
        assertThat(f.line()).as("a base line says nothing about the head file").isNull();
        assertThat(f.message()).isEqualTo("GET /vehicles: API path removed without deprecation");
        assertThat(f.rawEntry()).containsEntry("baseLine", "63").containsEntry("level", "3");
    }

    @Test
    void runsOasdiffBreakingOnBothSpecsAsJsonWithoutExternalRefs() throws IOException {
        spec(base, "contracts/openapi.yaml");
        spec(head, "contracts/openapi.yaml");

        adapter.compare(base, head, cfg(true, "./contracts/openapi.yaml"));

        assertThat(argvs).hasSize(1);
        List<String> argv = argvs.getFirst();
        assertThat(argv.subList(0, 2)).containsExactly("oasdiff", "breaking");
        assertThat(Path.of(argv.get(2))).isEqualTo(base.toAbsolutePath().normalize().resolve("contracts/openapi.yaml"));
        assertThat(Path.of(argv.get(3))).isEqualTo(head.toAbsolutePath().normalize().resolve("contracts/openapi.yaml"));
        assertThat(argv.subList(4, argv.size())).containsExactly("--format", "json", "--allow-external-refs=false");
        assertThat(workdirs).containsExactly(head.toAbsolutePath().normalize());
    }

    @Test
    void nonBreakingChangeGivesNoFinding() throws IOException {
        spec(base, "contracts/openapi.yaml");
        spec(head, "contracts/openapi.yaml");
        answer = new ToolResult(0, false, "[]\n", "");

        PairResult r = adapter.compare(base, head, cfg(true, "contracts/openapi.yaml"));

        assertThat(r.findings()).isEmpty();
        assertThat(r.compared()).as("an empty result is a comparison that found nothing").isTrue();
    }

    @Test
    void missingSpecInBaseIsSkippedWithNotice() throws IOException {
        spec(head, "contracts/openapi.yaml");

        PairResult r = adapter.compare(base, head, cfg(true, "contracts/openapi.yaml"));

        assertThat(r.compared()).isFalse();
        assertThat(r.findings()).isEmpty();
        assertThat(r.notes()).singleElement().asString().contains("contracts/openapi.yaml")
                .contains("does not exist in the base");
        assertThat(argvs).isEmpty();
    }

    @Test
    void specMissingEverywhereIsSkippedToo() {
        PairResult r = adapter.compare(base, head, cfg(true, "contracts/openapi.yaml"));

        assertThat(r.compared()).isFalse();
        assertThat(r.notes()).singleElement().asString().contains("nor in the head");
    }

    @Test
    void specRemovedInHeadIsAFinding() throws IOException {
        spec(base, "contracts/openapi.yaml");

        PairResult r = adapter.compare(base, head, cfg(true, "contracts/openapi.yaml"));

        assertThat(r.compared()).isTrue();
        assertThat(r.findings()).singleElement().satisfies(f -> {
            assertThat(f.rule()).isEqualTo("ContractRemoved");
            assertThat(f.severity()).isEqualTo(Severity.CRITICAL);
            assertThat(f.category()).isEqualTo(Category.CONTRACT);
            assertThat(f.file()).isEqualTo("contracts/openapi.yaml");
            assertThat(f.message()).contains("removed in the head");
        });
        assertThat(argvs).isEmpty();
    }

    @Test
    void pathOutsideCheckoutRejected() throws IOException {
        spec(base, "contracts/openapi.yaml");
        for (String bad : List.of("../openapi.yaml", "contracts/../../x.yaml", "/etc/openapi.yaml",
                "C:/openapi.yaml", "")) {
            assertThatThrownBy(() -> adapter.compare(base, head, cfg(true, bad)))
                    .as(bad).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("contracts.openapi");
        }
        assertThat(argvs).isEmpty();
    }

    @Test
    void toolFailureFailsClosed() throws IOException {
        spec(base, "contracts/openapi.yaml");
        spec(head, "contracts/openapi.yaml");

        answer = new ToolResult(102, false, "", "Error: failed to load head spec");
        assertThatThrownBy(() -> adapter.compare(base, head, cfg(true, "contracts/openapi.yaml")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("exited with code 102")
                .hasMessageContaining("failed to load head spec");

        answer = new ToolResult(-1, true, "", "");
        assertThatThrownBy(() -> adapter.compare(base, head, cfg(true, "contracts/openapi.yaml")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("timed out");
    }

    @Test
    void unreadableOutputFailsClosed() throws IOException {
        spec(base, "contracts/openapi.yaml");
        spec(head, "contracts/openapi.yaml");
        for (String bad : List.of("", "No changes detected", "{}", "[{\"text\":\"no id\"}]",
                "[{\"id\":\"x\",\"level\":9}]")) {
            answer = new ToolResult(0, false, bad, "");
            assertThatThrownBy(() -> adapter.compare(base, head, cfg(true, "contracts/openapi.yaml")))
                    .as(bad).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void timeoutIsPassedToTheRunner() throws IOException {
        spec(base, "contracts/openapi.yaml");
        spec(head, "contracts/openapi.yaml");
        List<Duration> seen = new ArrayList<>();
        OasdiffAdapter timed = new OasdiffAdapter(() -> (workdir, argv, timeout) -> {
            seen.add(timeout);
            return new ToolResult(0, false, "[]", "");
        });

        timed.compare(base, head, cfg(true, "contracts/openapi.yaml"));

        assertThat(seen).singleElement().satisfies(d -> assertThat(d).isPositive());
    }
}
