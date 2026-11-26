package dev.qualitygate.ci.application.service;

import dev.qualitygate.ci.application.port.in.CiArgs;
import dev.qualitygate.ci.application.port.out.AnalysisPort;
import dev.qualitygate.ci.application.port.out.CheckoutFilesPort;
import dev.qualitygate.ci.application.port.out.ConfigPort;
import dev.qualitygate.ci.application.port.out.GateOutputPort;
import dev.qualitygate.ci.domain.model.CiGateReport;
import dev.qualitygate.ci.infrastructure.feature.EvaluationFeatureAdapter;
import dev.qualitygate.finding.application.service.EvaluationService;
import dev.qualitygate.finding.application.service.FingerprintService;
import dev.qualitygate.finding.domain.service.Fingerprinter;
import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.CheckoutAnalysis;
import dev.qualitygate.shared.kernel.ConfigResult;
import dev.qualitygate.shared.kernel.PairAnalysis;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.Severity;
import dev.qualitygate.shared.kernel.SpotbugsConfig;
import dev.qualitygate.shared.kernel.ToolConfig;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Fake ports and fixtures for the CI gate service tests. Evaluation and fingerprinting are the real ones. */
final class CiFakes {

    static final Path HEAD = Path.of("work", "head");
    static final Path BASE = Path.of("work", "base");
    static final Path OUT = Path.of("work", "out");
    static final Path DIFF = Path.of("work", "pr.diff");

    private CiFakes() {
    }

    static QualityConfig config(String hash) {
        return config(hash, true, false);
    }

    static QualityConfig config(String hash, boolean checkstyle, boolean allowForks) {
        return new QualityConfig(21, List.of("server"), Severity.MAJOR, allowForks,
                new ToolConfig(checkstyle, "preset:default"), new ToolConfig(true, "preset:default"),
                new SpotbugsConfig(true, true, "medium"), true, List.of(), "", hash);
    }

    static CiArgs pr() {
        return pr(false);
    }

    static CiArgs pr(boolean fork) {
        return new CiArgs(HEAD, Optional.of(BASE), BASE, CiArgs.Mode.PULL_REQUEST, OUT, Optional.of(DIFF), fork,
                false, false, "headsha", "basesha");
    }

    static CiArgs pr(Path head, Path base, Path configFrom, boolean bootstrap) {
        return new CiArgs(head, Optional.of(base), configFrom, CiArgs.Mode.PULL_REQUEST, OUT, Optional.of(DIFF),
                false, bootstrap, false, "headsha", "basesha");
    }

    /** A JVM error that is not a RuntimeException, like StackOverflowError. */
    static final class TestError extends Error {
        TestError(String message) {
            super(message);
        }
    }

    static CiArgs push() {
        return new CiArgs(HEAD, Optional.empty(), HEAD, CiArgs.Mode.PUSH, OUT, Optional.empty(), false, false,
                false, "headsha", "");
    }

    /** A finding as {@code AnalyzeCheckoutUseCase} returns it: EXISTING, not in diff, not gating. */
    static Finding finding(String fingerprint, Category category, Severity severity, String file, int line) {
        RawFinding raw = new RawFinding("checkstyle", "R", null, category, severity, file, line, line, "msg",
                Map.of());
        return new Finding(UUID.nameUUIDFromBytes(fingerprint.getBytes(StandardCharsets.UTF_8)), fingerprint, raw,
                List.of(), line, BaselineStatus.EXISTING, false, false, null, null, false, null);
    }

    /** A finding fingerprinted with the real algorithm over {@code lines}, as the analysis would compute it. */
    static Finding fingerprinted(String file, int line, List<String> lines) {
        RawFinding raw = new RawFinding("checkstyle", "R", null, Category.CODE_STYLE, Severity.MAJOR, file, line,
                line, "msg", Map.of());
        String fp = new Fingerprinter().fingerprints(List.of(raw), f -> f.equals(file) ? lines : null).get(0);
        return new Finding(UUID.nameUUIDFromBytes(fp.getBytes(StandardCharsets.UTF_8)), fp, raw, List.of(), line,
                BaselineStatus.EXISTING, false, false, null, null, false, null);
    }

    static CheckoutAnalysis ok(Finding... findings) {
        return new CheckoutAnalysis(true, null, null, List.of(findings), 0, 1.0);
    }

    /** {@code server/A.java}: line 2 added. */
    static final String DIFF_A_LINE_2 = """
            diff --git a/server/A.java b/server/A.java
            index 1111111..2222222 100644
            --- a/server/A.java
            +++ b/server/A.java
            @@ -1,0 +2,1 @@
            +added
            """;

    static EvaluationFeatureAdapter realEvaluation() {
        return new EvaluationFeatureAdapter(new EvaluationService(), new FingerprintService());
    }

    static final class FakeConfig implements ConfigPort {
        final Map<Path, ConfigResult> results = new HashMap<>();
        final List<Path> loaded = new ArrayList<>();

        FakeConfig put(Path root, ConfigResult result) {
            results.put(root, result);
            return this;
        }

        FakeConfig both(QualityConfig cfg) {
            return put(BASE, new ConfigResult.Ok(cfg)).put(HEAD, new ConfigResult.Ok(cfg));
        }

        @Override
        public ConfigResult load(Path checkoutRoot) {
            loaded.add(checkoutRoot);
            ConfigResult r = results.get(checkoutRoot);
            if (r == null) {
                throw new IllegalStateException("no config fixture for " + checkoutRoot);
            }
            return r;
        }
    }

    record AnalyzeCall(Path checkout, QualityConfig cfg, Path configRoot) {
    }

    record PairCall(Path base, Path head, QualityConfig cfg) {
    }

    static final class FakeAnalysis implements AnalysisPort {
        final Map<Path, CheckoutAnalysis> results = new HashMap<>();
        final List<AnalyzeCall> calls = new ArrayList<>();
        RuntimeException failWith;
        Error errorWith;
        /** What the pair analyzers answer; none by default. */
        PairAnalysis pair = PairAnalysis.none();
        final List<PairCall> pairCalls = new ArrayList<>();
        /** Every analyze and comparePair call in order: "analyze:path" and "pair". */
        final List<String> order = new ArrayList<>();

        FakeAnalysis put(Path checkout, CheckoutAnalysis result) {
            results.put(checkout, result);
            return this;
        }

        @Override
        public CheckoutAnalysis analyze(Path checkout, QualityConfig cfg, Path configRoot) {
            calls.add(new AnalyzeCall(checkout, cfg, configRoot));
            order.add("analyze:" + checkout);
            if (failWith != null) {
                throw failWith;
            }
            if (errorWith != null) {
                throw errorWith;
            }
            CheckoutAnalysis r = results.get(checkout);
            if (r == null) {
                throw new IllegalStateException("no analysis fixture for " + checkout);
            }
            return r;
        }

        @Override
        public PairAnalysis comparePair(Path base, Path head, QualityConfig cfg) {
            pairCalls.add(new PairCall(base, head, cfg));
            order.add("pair");
            return pair;
        }

        @Override
        public String toolsetVersion() {
            return "7";
        }

        /** What the real analyzers declare: Checkstyle CODE_STYLE; PMD/SpotBugs CODE_STYLE, BUG, SECURITY; ArchUnit. */
        @Override
        public java.util.Set<dev.qualitygate.shared.kernel.Category> measuredCategories(QualityConfig cfg) {
            java.util.Set<dev.qualitygate.shared.kernel.Category> m =
                    java.util.EnumSet.noneOf(dev.qualitygate.shared.kernel.Category.class);
            if (cfg.checkstyle().enabled()) {
                m.add(dev.qualitygate.shared.kernel.Category.CODE_STYLE);
            }
            if (cfg.pmd().enabled() || cfg.spotbugs().enabled()) {
                m.add(dev.qualitygate.shared.kernel.Category.CODE_STYLE);
                m.add(dev.qualitygate.shared.kernel.Category.BUG);
                m.add(dev.qualitygate.shared.kernel.Category.SECURITY);
            }
            if (cfg.architecture()) {
                m.add(dev.qualitygate.shared.kernel.Category.ARCHITECTURE);
            }
            if (cfg.formatting().enabled()) {
                m.add(dev.qualitygate.shared.kernel.Category.FORMATTING);
            }
            return java.util.Set.copyOf(m);
        }
    }

    static final class FakeFiles implements CheckoutFilesPort {
        final Map<String, List<String>> lines = new HashMap<>();
        final Map<Path, String> texts = new HashMap<>();

        FakeFiles file(Path checkout, String file, List<String> content) {
            lines.put(checkout + "|" + file, content);
            return this;
        }

        FakeFiles diff(String text) {
            texts.put(DIFF, text);
            return this;
        }

        @Override
        public List<String> lines(Path checkout, String file) {
            return lines.get(checkout + "|" + file);
        }

        @Override
        public String readDiff(Path file) {
            String t = texts.get(file);
            if (t == null) {
                throw new UncheckedIOException("cannot read diff " + file, new NoSuchFileException(file.toString()));
            }
            return t;
        }
    }

    static final class RecordingOutput implements GateOutputPort {
        final List<CiGateReport> reports = new ArrayList<>();

        @Override
        public void write(CiGateReport report, CiArgs args) {
            reports.add(report);
        }

        CiGateReport only() {
            if (reports.size() != 1) {
                throw new AssertionError("expected exactly one write, got " + reports.size());
            }
            return reports.get(0);
        }
    }
}
