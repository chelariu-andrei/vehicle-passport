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
import dev.qualitygate.ci.domain.service.ConsoleText;
import dev.qualitygate.ci.domain.service.UnifiedDiffParser;
import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.CheckoutAnalysis;
import dev.qualitygate.shared.kernel.ConfigResult;
import dev.qualitygate.shared.kernel.Evaluation;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateResult;
import dev.qualitygate.shared.kernel.GateSummary;
import dev.qualitygate.shared.kernel.PairAnalysis;
import dev.qualitygate.shared.kernel.PrDiff;
import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.Scores;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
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
    private final Consumer<String> diagnostics;

    @Inject
    public CiGateService(ConfigPort config, AnalysisPort analysis, EvaluationPort evaluation, CheckoutFilesPort files,
                         GateOutputPort output) {
        this(config, analysis, evaluation, files, output, System.err::println);
    }

    /** @param diagnostics last-resort console channel, used only when the outputs cannot be written */
    CiGateService(ConfigPort config, AnalysisPort analysis, EvaluationPort evaluation, CheckoutFilesPort files,
                  GateOutputPort output, Consumer<String> diagnostics) {
        this.config = config;
        this.analysis = analysis;
        this.evaluation = evaluation;
        this.files = files;
        this.output = output;
        this.diagnostics = diagnostics;
    }

    @Override
    public ExitCode run(CiArgs args) {
        CiGateReport report;
        try {
            report = gate(args);
        } catch (Throwable t) { // an Error (StackOverflowError, OOM) must still produce one ERROR report
            report = error(args, false, List.of("unexpected error: " + describe(t)));
        }
        try {
            output.write(report, args);
        } catch (Throwable t) {
            // The outputs are incomplete, so the run cannot count as passed. Say why on the console, sanitized,
            // because PR-controlled text could otherwise forge workflow commands.
            diagnostics.accept("quality-gate: could not write the CI outputs: " + t.getClass().getSimpleName()
                    + ": " + ConsoleText.sanitize(t.getMessage()));
            diagnostics.accept("quality-gate: gate result was " + report.summary().gate());
            for (String e : report.errors()) {
                diagnostics.accept("quality-gate: error: " + ConsoleText.sanitize(e));
            }
            return ExitCode.ERROR;
        }
        return ExitCode.of(report.summary().gate());
    }

    private CiGateReport gate(CiArgs args) {
        boolean pullRequest = args.mode() == CiArgs.Mode.PULL_REQUEST;
        if (pullRequest) {
            String problem = pullRequestArgsProblem(args);
            if (problem != null) {
                return error(args, false, List.of(problem));
            }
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

        if (args.fork() && !cfg.allowForks()) {
            // decided before reading anything the fork controls, including its .quality.yml
            return report(args, GateResult.SKIPPED_FORK,
                    "fork pull request not analyzed (quality.pull_requests.allow_forks is false)", null,
                    List.of(), List.of(), false, 0, List.of());
        }
        return pullRequest ? pullRequest(args, cfg, headConfigDiffers(args, cfg)) : push(args, cfg);
    }

    /** Null when the pull-request arguments can name a correct baseline; otherwise why not. */
    private static String pullRequestArgsProblem(CiArgs args) {
        if (args.base().isEmpty()) {
            return "--mode pull_request requires --base (the merge-base checkout); "
                    + "refusing to evaluate without the right baseline";
        }
        if (args.diff().isEmpty()) {
            return "--mode pull_request requires --diff (git diff -M of merge-base..head)";
        }
        Path base = args.base().orElseThrow();
        if (samePath(base, args.head())) {
            return "--base and --head are the same directory (" + base + "); the merge-base must be its own checkout";
        }
        if (nested(base, args.head())) {
            return "--base (" + base + ") and --head (" + args.head() + ") are nested inside one another; "
                    + "use two separate checkouts";
        }
        if (!args.bootstrap() && samePath(args.configFrom(), args.head())) {
            return "--config-from is the PR head (" + args.configFrom() + "); the effective config must come from "
                    + "the base unless --bootstrap is given";
        }
        return null;
    }

    private CiGateReport pullRequest(CiArgs args, QualityConfig cfg, boolean configChanged) {
        String diffText = files.readDiff(args.diff().orElseThrow());
        PrDiff diff = UnifiedDiffParser.parse(diffText);
        if (!diffText.isBlank() && diff.files().isEmpty()) {
            return error(args, configChanged, List.of("the --diff file is not a git unified diff (no file sections "
                    + "found); refusing to decide which findings are in the diff"));
        }
        Path basePath = args.base().orElseThrow();
        CheckoutAnalysis base = analysis.analyze(basePath, cfg, args.configFrom());
        // The head's Maven run (PR code) can write the base checkout, so everything read from the base (rename-aware
        // fingerprints) is computed before the head is analyzed.
        List<Finding> baseline = base.buildSucceeded() ? followRenames(base.findings(), diff.renames(), basePath)
                : null;
        // The trees are compared (OpenAPI breaking changes) as committed, before the head's Maven run executes PR code
        // that could rewrite either spec; only when a baseline exists. A skipped comparison is a note, not an error.
        PairAnalysis pair = base.buildSucceeded() ? analysis.comparePair(basePath, args.head(), cfg)
                : PairAnalysis.none();
        CheckoutAnalysis head = analysis.analyze(args.head(), cfg, args.configFrom());
        Set<Category> measured = measured(analysis.measuredCategories(cfg), pair.measured());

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

        if (!pair.succeeded()) {
            // fail closed: an enabled comparison that could not run must never look like "no breaking change"
            return report(args, GateResult.ERROR, baseNote(args), null, List.of(), List.of(), configChanged,
                    head.testFailures(), List.of("contract analysis failed: " + pair.error()));
        }
        // Pair findings have no baseline counterpart, so the baseline diff classifies them all as NEW.
        List<Finding> headFindings = new ArrayList<>(head.findings());
        headFindings.addAll(pair.findings());
        Evaluation r = evaluation.evaluate(headFindings, baseline, diff, cfg.failOn(), head.kloc(), measured);
        long fresh = r.classified().stream().filter(f -> f.status() == BaselineStatus.NEW).count();
        if (diff.files().isEmpty() && fresh > 0) {
            // Identical trees cannot produce new findings: the diff and the checkouts do not belong together.
            return report(args, GateResult.ERROR, baseNote(args), null, List.of(), List.of(), configChanged,
                    head.testFailures(), List.of("the diff is empty but the head has " + fresh + " new finding"
                            + (fresh == 1 ? "" : "s") + " relative to the base; the diff, --base and --head do not "
                            + "match, refusing to pass the gate"));
        }
        return report(args, r.gate(), baseNote(args, pair.notes()), r.scores(), r.classified(), r.fixed(),
                configChanged, head.testFailures(), List.of());
    }

    private static Set<Category> measured(Set<Category> single, Set<Category> pair) {
        Set<Category> all = EnumSet.noneOf(Category.class);
        all.addAll(single);
        all.addAll(pair);
        return Set.copyOf(all);
    }

    private CiGateReport push(CiArgs args, QualityConfig cfg) {
        CheckoutAnalysis head = analysis.analyze(args.head(), cfg, args.configFrom());
        if (!head.buildSucceeded()) {
            return report(args, GateResult.ERROR, "push run", null, List.of(), List.of(), false,
                    head.testFailures(), failure("head", args.headSha(), head));
        }
        // No diff scope: nothing gates, the result is informational (parent spec section 8).
        Evaluation r = evaluation.evaluate(head.findings(), List.of(), null, cfg.failOn(), head.kloc(),
                analysis.measuredCategories(cfg));
        return report(args, GateResult.PASSED, "push run: no baseline, nothing gates", r.scores(), r.classified(),
                List.of(), false, head.testFailures(), List.of());
    }

    /** Same directory, by normalized absolute path or, when both exist, by real path (symbolic links resolved). */
    private static boolean samePath(Path a, Path b) {
        return abs(a).equals(abs(b)) || real(a).equals(real(b));
    }

    private static boolean nested(Path a, Path b) {
        return abs(a).startsWith(abs(b)) || abs(b).startsWith(abs(a))
                || real(a).startsWith(real(b)) || real(b).startsWith(real(a));
    }

    private static Path abs(Path p) {
        return p.toAbsolutePath().normalize();
    }

    private static Path real(Path p) {
        try {
            return p.toRealPath();
        } catch (IOException | RuntimeException e) {
            return abs(p);
        }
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
        if (samePath(args.head(), args.configFrom())) {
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

    private static String baseNote(CiArgs args, List<String> notes) {
        return notes.isEmpty() ? baseNote(args) : baseNote(args) + "; " + String.join("; ", notes);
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
    private static String describe(Throwable t) {
        String message = t.getMessage();
        return t.getClass().getSimpleName() + (message == null || message.isBlank() ? "" : ": " + message);
    }
}
