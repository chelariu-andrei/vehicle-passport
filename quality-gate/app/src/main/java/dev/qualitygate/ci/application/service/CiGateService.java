package dev.qualitygate.ci.application.service;

import dev.qualitygate.ci.application.port.in.CiArgs;
import dev.qualitygate.ci.application.port.in.ExitCode;
import dev.qualitygate.ci.application.port.in.RunCiGateUseCase;
import dev.qualitygate.ci.application.port.out.AnalysisPort;
import dev.qualitygate.ci.application.port.out.CheckoutFilesPort;
import dev.qualitygate.ci.application.port.out.ConfigPort;
import dev.qualitygate.ci.application.port.out.EvaluationPort;
import dev.qualitygate.ci.application.port.out.GateOutputPort;
import dev.qualitygate.ci.domain.model.CiGateReport;
import dev.qualitygate.ci.domain.service.MeasuredCategories;
import dev.qualitygate.ci.domain.service.UnifiedDiffParser;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.CheckoutAnalysis;
import dev.qualitygate.shared.kernel.ConfigResult;
import dev.qualitygate.shared.kernel.Evaluation;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateResult;
import dev.qualitygate.shared.kernel.GateSummary;
import dev.qualitygate.shared.kernel.PrDiff;
import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.Scores;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * One stateless CI gate run (CI spec section 4, parent spec section 8): effective config from {@code --config-from},
 * fork policy, analysis of base and head with that same config, rename-aware baseline diff, diff scope, gate and
 * scores. Every outcome, including an unexpected exception, produces exactly one report written through
 * {@link GateOutputPort}; errors are readable messages, never stack traces.
 */
@ApplicationScoped
public class CiGateService implements RunCiGateUseCase {

    private final ConfigPort config;
    private final AnalysisPort analysis;
    private final EvaluationPort evaluation;
    private final CheckoutFilesPort files;
    private final GateOutputPort output;

    @Inject
    public CiGateService(ConfigPort config, AnalysisPort analysis, EvaluationPort evaluation, CheckoutFilesPort files,
                         GateOutputPort output) {
        this.config = config;
        this.analysis = analysis;
        this.evaluation = evaluation;
        this.files = files;
        this.output = output;
    }

    @Override
    public ExitCode run(CiArgs args) {
        CiGateReport report;
        try {
            report = gate(args);
        } catch (RuntimeException e) {
            report = error(args, false, List.of("unexpected error: " + describe(e)));
        }
        try {
            output.write(report, args);
        } catch (RuntimeException e) {
            return ExitCode.ERROR; // the outputs are incomplete, so the run cannot count as passed
        }
        return ExitCode.of(report.summary().gate());
    }

    private CiGateReport gate(CiArgs args) {
        boolean pullRequest = args.mode() == CiArgs.Mode.PULL_REQUEST;
        if (pullRequest && args.base().isEmpty()) {
            return error(args, false, List.of("--mode pull_request requires --base (the merge-base checkout); "
                    + "refusing to evaluate without the right baseline"));
        }
        if (pullRequest && args.diff().isEmpty()) {
            return error(args, false, List.of("--mode pull_request requires --diff (git diff -M of merge-base..head)"));
        }

        ConfigResult effective = config.load(args.configFrom());
        if (effective instanceof ConfigResult.Invalid invalid) {
            List<String> errors = new ArrayList<>();
            errors.add("effective configuration (" + args.configFrom() + ") is invalid; fix it on the base branch, "
                    + "config changes in a pull request apply only after merge:");
            invalid.errors().forEach(e -> errors.add(".quality.yml: " + e));
            return error(args, false, errors);
        }
        QualityConfig cfg = ((ConfigResult.Ok) effective).config();
        boolean configChanged = pullRequest && headConfigDiffers(args, cfg);

        if (args.fork() && !cfg.allowForks()) {
            return report(args, GateResult.SKIPPED_FORK,
                    "fork pull request not analyzed (quality.pull_requests.allow_forks is false)", null,
                    List.of(), List.of(), configChanged, 0, List.of());
        }
        return pullRequest ? pullRequest(args, cfg, configChanged) : push(args, cfg);
    }

    private CiGateReport pullRequest(CiArgs args, QualityConfig cfg, boolean configChanged) {
        PrDiff diff = UnifiedDiffParser.parse(files.readDiff(args.diff().orElseThrow()));
        Path basePath = args.base().orElseThrow();
        CheckoutAnalysis base = analysis.analyze(basePath, cfg);
        CheckoutAnalysis head = analysis.analyze(args.head(), cfg);
        Set<Category> measured = MeasuredCategories.of(cfg);

        if (!head.buildSucceeded()) {
            List<String> errors = new ArrayList<>(failure("head", args.headSha(), head));
            if (!base.buildSucceeded()) {
                errors.addAll(failure("base", args.baseSha(), base));
            }
            return report(args, GateResult.ERROR, baseNote(args), null, List.of(), List.of(), configChanged,
                    head.testFailures(), errors);
        }
        if (!base.buildSucceeded()) {
            // Stateless CI has no earlier run to fall back to: no baseline, every head finding EXISTING-unknown.
            Evaluation r = evaluation.evaluate(head.findings(), null, diff, cfg.failOn(), head.kloc(),
                    measured);
            String note = "no baseline: merge-base" + sha(args.baseSha()) + " could not be analyzed ("
                    + base.error() + ")";
            return report(args, GateResult.NO_BASELINE, note, r.scores(), r.classified(), List.of(), configChanged,
                    head.testFailures(), failure("base", args.baseSha(), base));
        }

        List<Finding> baseline = followRenames(base.findings(), diff.renames(), basePath);
        Evaluation r = evaluation.evaluate(head.findings(), baseline, diff, cfg.failOn(), head.kloc(),
                measured);
        return report(args, r.gate(), baseNote(args), r.scores(), r.classified(), r.fixed(), configChanged,
                head.testFailures(), List.of());
    }

    private CiGateReport push(CiArgs args, QualityConfig cfg) {
        CheckoutAnalysis head = analysis.analyze(args.head(), cfg);
        if (!head.buildSucceeded()) {
            return report(args, GateResult.ERROR, "push run", null, List.of(), List.of(), false,
                    head.testFailures(), failure("head", args.headSha(), head));
        }
        // No diff scope: nothing gates, the result is informational (parent spec section 8).
        Evaluation r = evaluation.evaluate(head.findings(), List.of(), null, cfg.failOn(), head.kloc(),
                MeasuredCategories.of(cfg));
        return report(args, GateResult.PASSED, "push run: no baseline, nothing gates", r.scores(), r.classified(),
                List.of(), false, head.testFailures(), List.of());
    }

    /**
     * Base findings of renamed files get the head path, and a fingerprint recomputed from the BASE content at the
     * OLD path under that new path, so an unchanged finding in a moved file matches its head counterpart.
     */
    private List<Finding> followRenames(List<Finding> base, Map<String, String> renames, Path basePath) {
        if (renames.isEmpty()) {
            return base;
        }
        List<Integer> positions = new ArrayList<>();
        List<RawFinding> moved = new ArrayList<>();
        for (int i = 0; i < base.size(); i++) {
            RawFinding raw = base.get(i).raw();
            String newPath = raw.file() == null ? null : renames.get(raw.file());
            if (newPath != null) {
                positions.add(i);
                moved.add(new RawFinding(raw.tool(), raw.rule(), raw.ruleUrl(), raw.category(), raw.severity(),
                        newPath, raw.line(), raw.endLine(), raw.message(), raw.rawEntry()));
            }
        }
        if (moved.isEmpty()) {
            return base;
        }
        Map<String, String> oldByNew = new HashMap<>();
        renames.forEach((oldPath, newPath) -> oldByNew.putIfAbsent(newPath, oldPath));
        Map<String, Optional<List<String>>> cache = new HashMap<>();
        Function<String, List<String>> baseLines = newPath -> cache.computeIfAbsent(newPath,
                p -> Optional.ofNullable(files.lines(basePath, oldByNew.get(p)))).orElse(null);
        List<String> fingerprints = evaluation.fingerprints(moved, baseLines);

        List<Finding> out = new ArrayList<>(base);
        for (int k = 0; k < positions.size(); k++) {
            Finding f = out.get(positions.get(k));
            String fp = fingerprints.get(k);
            out.set(positions.get(k), new Finding(UUID.nameUUIDFromBytes(fp.getBytes(StandardCharsets.UTF_8)), fp,
                    moved.get(k), f.snippet(), f.snippetStartLine(), f.status(), f.inDiff(), f.gating(),
                    f.firstSeenSha(), f.firstSeenAt(), f.autoFixable(), f.remediation()));
        }
        return out;
    }

    /** Head config invalid, unreadable or with another hash than the effective config counts as changed. */
    private boolean headConfigDiffers(CiArgs args, QualityConfig effective) {
        if (args.head().equals(args.configFrom())) {
            return false;
        }
        try {
            return !(config.load(args.head()) instanceof ConfigResult.Ok ok)
                    || !ok.config().hash().equals(effective.hash());
        } catch (RuntimeException e) {
            return true;
        }
    }

    private static List<String> failure(String side, String sha, CheckoutAnalysis a) {
        List<String> out = new ArrayList<>();
        out.add(side + sha(sha) + " analysis failed: " + a.error());
        if (a.logTail() != null && !a.logTail().isBlank()) {
            out.add("Maven log tail (" + side + "):\n" + a.logTail());
        }
        return out;
    }

    private static String baseNote(CiArgs args) {
        return "baseline: merge-base" + sha(args.baseSha());
    }

    private static String sha(String sha) {
        return sha == null || sha.isBlank() ? "" : " " + sha;
    }

    private CiGateReport error(CiArgs args, boolean configChanged, List<String> errors) {
        return report(args, GateResult.ERROR, "", null, List.of(), List.of(), configChanged, 0, errors);
    }

    private CiGateReport report(CiArgs args, GateResult gate, String baseNote, Scores scores, List<Finding> findings,
                                List<Finding> fixed, boolean configChanged, int testFailures, List<String> errors) {
        return new CiGateReport(new GateSummary(gate, args.headSha(), args.baseSha(), baseNote, scores), findings,
                fixed, configChanged, args.bootstrap(), toolsetVersion(), testFailures, errors);
    }

    private String toolsetVersion() {
        try {
            return analysis.toolsetVersion();
        } catch (RuntimeException e) {
            return "unknown";
        }
    }

    /** Type and message only: a stack trace would leak internals into PR-visible output. */
    private static String describe(RuntimeException e) {
        String message = e.getMessage();
        return e.getClass().getSimpleName() + (message == null || message.isBlank() ? "" : ": " + message);
    }
}
