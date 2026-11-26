package dev.qualitygate.analysis.application.service;

import dev.qualitygate.analysis.application.port.in.AnalyzeCheckoutUseCase;
import dev.qualitygate.analysis.application.port.out.AnalyzerPort;
import dev.qualitygate.analysis.application.port.out.BinaryStep;
import dev.qualitygate.analysis.application.port.out.BinaryToolPort;
import dev.qualitygate.analysis.application.port.out.BinaryToolPort.ToolResult;
import dev.qualitygate.analysis.application.port.out.FingerprintPort;
import dev.qualitygate.analysis.application.port.out.MavenRunnerPort;
import dev.qualitygate.analysis.application.port.out.MavenRunnerPort.MavenResult;
import dev.qualitygate.analysis.application.port.out.PairAnalyzerPort;
import dev.qualitygate.analysis.application.port.out.ToolsetPort;
import dev.qualitygate.analysis.domain.service.MavenCommandBuilder;
import dev.qualitygate.shared.config.QgConfig;
import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.CheckoutAnalysis;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.PairAnalysis;
import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.ToolConfig;
import dev.qualitygate.shared.kernel.Toolset;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Builds and analyzes one checkout: Maven per module, report parsing, fingerprints, snippets and KLOC. Nothing is
 * persisted, and nothing is written in the checkout except {@code .qg/settings.xml} (and {@code .qg/effective/}).
 *
 * <p>Every report lies under {@code <module>/target/}. That directory is PR-controlled before Maven runs (it can be
 * committed), so it is deleted before each module's run, without following symbolic links or junctions: only reports
 * that the run itself wrote are ever parsed. Failing to delete it fails the analysis.
 */
@ApplicationScoped
public class CheckoutAnalysisService implements AnalyzeCheckoutUseCase {

    private static final int SNIPPET_CONTEXT = 3;
    private static final long MAX_SOURCE_BYTES = 5L * 1024 * 1024;
    private static final String QG_DIR = ".qg";
    private static final String EFFECTIVE_DIR = "effective";
    private static final String PRESET_PREFIX = "preset:";
    /** The module-relative directory every analyzer report lives in; deleted before each Maven run. */
    private static final String REPORT_DIR = "target";
    private static final long MAX_RULE_FILE_BYTES = 5L * 1024 * 1024;
    private static final List<String> TEST_SOURCE_SUFFIXES = List.of(".java", ".kt", ".groovy", ".scala");

    private final List<AnalyzerPort> analyzers;
    private final List<PairAnalyzerPort> pairAnalyzers;
    private final Supplier<MavenRunnerPort> runner;
    private final Supplier<BinaryToolPort> binaryTools;
    private final ToolsetPort toolsetPort;
    private final FingerprintPort fingerprinter;
    private final Duration timeout;
    private final MavenCommandBuilder commandBuilder = new MavenCommandBuilder();

    @Inject
    public CheckoutAnalysisService(Instance<AnalyzerPort> analyzers, Instance<PairAnalyzerPort> pairAnalyzers,
                                   Instance<MavenRunnerPort> runner, Instance<BinaryToolPort> binaryTools,
                                   ToolsetPort toolsetPort, FingerprintPort fingerprinter, QgConfig config) {
        this(analyzers.stream().toList(), pairAnalyzers.stream().toList(), runner::get, binaryTools::get,
                toolsetPort, fingerprinter, config.analysisTimeout());
    }

    /** No binary tools: an analyzer that needs one fails the analysis. */
    CheckoutAnalysisService(List<AnalyzerPort> analyzers, Supplier<MavenRunnerPort> runner, ToolsetPort toolsetPort,
                            FingerprintPort fingerprinter, Duration timeout) {
        this(analyzers, runner, () -> {
            throw new IllegalStateException("no binary tool runner is configured");
        }, toolsetPort, fingerprinter, timeout);
    }

    /** The runners are resolved per analysis, so an application without a runner bean still starts. */
    CheckoutAnalysisService(List<AnalyzerPort> analyzers, Supplier<MavenRunnerPort> runner,
                            Supplier<BinaryToolPort> binaryTools, ToolsetPort toolsetPort,
                            FingerprintPort fingerprinter, Duration timeout) {
        this(analyzers, List.of(), runner, binaryTools, toolsetPort, fingerprinter, timeout);
    }

    CheckoutAnalysisService(List<AnalyzerPort> analyzers, List<PairAnalyzerPort> pairAnalyzers,
                            Supplier<MavenRunnerPort> runner, Supplier<BinaryToolPort> binaryTools,
                            ToolsetPort toolsetPort, FingerprintPort fingerprinter, Duration timeout) {
        for (AnalyzerPort analyzer : analyzers) {
            for (String glob : analyzer.reportGlobs()) {
                if (!glob.startsWith(REPORT_DIR + "/")) {
                    throw new IllegalArgumentException(analyzer.tool() + " report glob outside " + REPORT_DIR
                            + "/ (it would not be cleared before Maven runs): " + glob);
                }
            }
        }
        this.analyzers = List.copyOf(analyzers);
        this.pairAnalyzers = List.copyOf(pairAnalyzers);
        this.runner = runner;
        this.binaryTools = binaryTools;
        this.toolsetPort = toolsetPort;
        this.fingerprinter = fingerprinter;
        this.timeout = timeout;
    }

    @Override
    public CheckoutAnalysis analyze(Path checkout, QualityConfig cfg) {
        Path root = checkout.toAbsolutePath().normalize();
        String work = root.toString().replace('\\', '/');
        Toolset toolset = toolsetPort.toolset();
        try {
            writeSettings(root, commandBuilder.settingsXml(cfg, toolset, work));
        } catch (IOException e) {
            return CheckoutAnalysis.failed("Cannot write " + MavenCommandBuilder.SETTINGS_RELATIVE_PATH + ": "
                    + e.getMessage(), "");
        }

        List<AnalyzerPort> enabled = analyzers.stream().filter(a -> a.enabled(cfg)).toList();
        List<RawFinding> raw = new ArrayList<>();
        int testFailures = 0;
        long nonBlankLines = 0;
        List<String> modules = cfg.modules().isEmpty() ? List.of(".") : cfg.modules();

        for (String module : modules) {
            Path moduleDir = root.resolve(module).normalize();
            if (!moduleDir.startsWith(root) || !confined(root, moduleDir)) {
                return CheckoutAnalysis.failed("module escapes checkout: " + module, "");
            }
            if (!Files.isDirectory(moduleDir)) {
                return CheckoutAnalysis.failed("module directory not found: " + module, "");
            }
            Path reportDir = moduleDir.resolve(REPORT_DIR);
            try {
                // Committed reports (e.g. clean fakes plus a moved <build><directory>) must never be parsed.
                deleteWithoutFollowing(reportDir);
            } catch (IOException | RuntimeException e) {
                return CheckoutAnalysis.failed("Cannot remove " + displayPath(module) + REPORT_DIR
                        + " before the build (reports already in the checkout are never trusted): " + e, "");
            }
            List<String> argv = new ArrayList<>(commandBuilder.build(cfg, module, toolset, work));
            if (!argv.isEmpty() && "mvn".equals(argv.get(0))) {
                argv.remove(0); // the runner supplies the executable
            }
            MavenResult result = runner.get().run(root, argv, timeout);
            if (result.timedOut()) {
                return CheckoutAnalysis.failed("Maven timed out after " + describe(timeout) + " in module "
                        + module, result.logTail100());
            }

            Map<AnalyzerPort, List<Path>> reports = new HashMap<>();
            boolean anyReport = false;
            for (AnalyzerPort analyzer : enabled) {
                List<Path> found = collectReports(moduleDir, analyzer.reportGlobs());
                reports.put(analyzer, found);
                anyReport |= !found.isEmpty();
            }
            if (result.exitCode() != 0 && !anyReport) {
                return CheckoutAnalysis.failed("Maven exited with code " + result.exitCode() + " in module "
                        + module + " and produced no reports", result.logTail100());
            }

            // Binary tools run after Maven, in the module directory; each writes one of its analyzer's reports.
            for (AnalyzerPort analyzer : enabled) {
                List<BinaryStep> steps = analyzer.binarySteps(cfg, moduleDir);
                for (BinaryStep step : steps) {
                    String error = runBinaryStep(analyzer.tool(), step, moduleDir);
                    if (error != null) {
                        return CheckoutAnalysis.failed(error + " (module " + module + ")", result.logTail100());
                    }
                }
                if (!steps.isEmpty()) {
                    reports.put(analyzer, collectReports(moduleDir, analyzer.reportGlobs()));
                }
            }

            for (AnalyzerPort analyzer : enabled) {
                List<Path> found = reports.get(analyzer);
                if (found.isEmpty()) {
                    if (nothingToAnalyze(analyzer.tool(), moduleDir)) {
                        continue;
                    }
                    // Fail closed: an enabled tool that left no report (skipped by the analyzed pom, crashed, out of
                    // memory) must never look like a clean analysis.
                    return CheckoutAnalysis.failed(analyzer.tool() + " is enabled but produced no report in module "
                            + module + " (skipped by the build, or crashed); refusing to treat it as clean",
                            result.logTail100());
                }
                try {
                    raw.addAll(analyzer.parse(found, root, module));
                    testFailures += analyzer.countTestFailures(found);
                } catch (RuntimeException e) {
                    return CheckoutAnalysis.failed("Cannot read the " + analyzer.tool() + " report of module "
                            + module + ": " + e.getMessage(), result.logTail100());
                }
            }
            nonBlankLines += countNonBlankLines(moduleDir.resolve("src/main/java"));
        }

        return new CheckoutAnalysis(true, null, null, toFindings(root, raw), testFailures,
                Math.max(1.0, nonBlankLines / 1000.0));
    }

    /** The categories of the analyzers that are enabled under {@code cfg}; every other category is "not measured". */
    @Override
    public Set<Category> measuredCategories(QualityConfig cfg) {
        Set<Category> measured = EnumSet.noneOf(Category.class);
        for (AnalyzerPort analyzer : analyzers) {
            if (analyzer.enabled(cfg)) {
                measured.addAll(analyzer.categories());
            }
        }
        return Set.copyOf(measured);
    }

    @Override
    public PairAnalysis comparePair(Path baseRoot, Path headRoot, QualityConfig cfg) {
        Path base = baseRoot.toAbsolutePath().normalize();
        Path head = headRoot.toAbsolutePath().normalize();
        List<RawFinding> raw = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        Set<Category> measured = EnumSet.noneOf(Category.class);
        for (PairAnalyzerPort analyzer : pairAnalyzers) {
            if (!analyzer.enabled(cfg)) {
                continue;
            }
            try {
                PairAnalyzerPort.PairResult result = analyzer.compare(base, head, cfg);
                raw.addAll(result.findings());
                notes.addAll(result.notes());
                if (result.compared()) {
                    measured.addAll(analyzer.categories());
                }
            } catch (RuntimeException e) {
                return PairAnalysis.failed(analyzer.tool() + " could not compare the base and the head: "
                        + e.getMessage());
            }
        }
        return new PairAnalysis(true, null, toFindings(head, raw), notes, measured);
    }

    /**
     * Runs one binary-tool step in {@code moduleDir} and writes its standard output to the step's report. Returns an
     * error text, or null on success. Fails closed: a timeout, an exit code outside {@code okExitCodes}, or (when the
     * step says so) any standard error output is an error, never an empty report.
     */
    private String runBinaryStep(String tool, BinaryStep step, Path moduleDir) {
        Path target = moduleDir.resolve(REPORT_DIR).normalize();
        Path report = moduleDir.resolve(step.report()).normalize();
        if (!step.report().startsWith(REPORT_DIR + "/") || !report.startsWith(target)) {
            return tool + ": report path outside " + REPORT_DIR + "/: " + step.report();
        }
        Path argsFile = report.resolveSibling(report.getFileName() + ".args");
        try {
            // Maven ran PR code, which can have replaced target/qg by a link: remove what is there without
            // following it, then create the directory fresh and check that it lies inside the module.
            Path dir = report.getParent();
            if (Files.isSymbolicLink(dir)) {
                Files.delete(dir);
            }
            Files.createDirectories(dir);
            if (!dir.toRealPath().startsWith(moduleDir.toRealPath())) {
                return tool + ": " + dir + " escapes the module";
            }
            deleteWithoutFollowing(report);
            deleteWithoutFollowing(argsFile);
            List<String> argv = new ArrayList<>(step.argv());
            if (!step.fileArgs().isEmpty()) {
                Files.writeString(argsFile, String.join("\n", step.fileArgs()) + "\n", StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE_NEW);
                argv.add("@" + moduleDir.relativize(argsFile).toString().replace('\\', '/'));
            }
            ToolResult r = binaryTools.get().run(moduleDir, argv, timeout);
            if (r.timedOut()) {
                return tool + " timed out after " + describe(timeout);
            }
            if (!step.okExitCodes().contains(r.exitCode())) {
                return tool + " exited with code " + r.exitCode() + ": " + firstChars(r.stderr());
            }
            if (step.stderrIsError() && !r.stderr().isBlank()) {
                return tool + " reported errors: " + firstChars(r.stderr());
            }
            // A tool that writes its report itself (osv-scanner --output-file) keeps it; otherwise standard output is it.
            if (!Files.exists(report, LinkOption.NOFOLLOW_LINKS)) {
                Files.writeString(report, r.stdout(), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
            }
            return null;
        } catch (IOException | RuntimeException e) {
            return tool + " could not run: " + e.getMessage();
        }
    }

    private static String firstChars(String text) {
        String t = text == null ? "" : text.strip();
        return t.length() <= 600 ? t : t.substring(0, 600) + "...";
    }

    @Override
    public CheckoutAnalysis analyze(Path checkout, QualityConfig cfg, Path configRoot) {
        QualityConfig staged;
        try {
            staged = stageRuleFiles(checkout.toAbsolutePath().normalize(), cfg, configRoot);
        } catch (StagingException e) {
            return CheckoutAnalysis.failed(e.getMessage(), "");
        } catch (IOException e) {
            return CheckoutAnalysis.failed("Cannot stage the effective rule files: " + e.getMessage(), "");
        }
        return analyze(checkout, staged);
    }

    @Override
    public String toolsetVersion() {
        return toolsetPort.toolset().version();
    }

    /** A readable configuration problem found while staging rule files. */
    private static final class StagingException extends Exception {
        StagingException(String message) {
            super(message);
        }
    }

    /**
     * Copies each referenced repo-path rule file from {@code configRoot} into a fresh {@code .qg/effective/} of the
     * analyzed checkout and points the config at the copy. Whatever the checkout has at {@code .qg/effective} (it is
     * PR-controlled, possibly a symbolic link) is deleted without being followed.
     */
    private static QualityConfig stageRuleFiles(Path root, QualityConfig cfg, Path configRoot)
            throws IOException, StagingException {
        Path qg = root.resolve(QG_DIR);
        if (Files.isSymbolicLink(qg)) {
            throw new StagingException(QG_DIR + " is a symbolic link");
        }
        Path effective = qg.resolve(EFFECTIVE_DIR);
        deleteWithoutFollowing(effective);
        Files.createDirectories(effective);
        Path realConfigRoot = configRoot.toRealPath();
        ToolConfig checkstyle = stage("checkstyle.config", cfg.checkstyle(), realConfigRoot, effective);
        ToolConfig pmd = stage("pmd.rulesets", cfg.pmd(), realConfigRoot, effective);
        return new QualityConfig(cfg.javaVersion(), cfg.modules(), cfg.failOn(), cfg.allowForks(), checkstyle, pmd,
                cfg.spotbugs(), cfg.architecture(), cfg.formatting(), cfg.dependencies(), cfg.contracts(),
                cfg.warnings(), cfg.rawYaml(), cfg.hash());
    }

    private static ToolConfig stage(String key, ToolConfig tool, Path realConfigRoot, Path effective)
            throws IOException, StagingException {
        if (tool == null || !tool.enabled() || tool.ref().startsWith(PRESET_PREFIX)) {
            return tool;
        }
        String ref = tool.ref();
        String rel = ref.replace('\\', '/');
        while (rel.startsWith("./")) {
            rel = rel.substring(2);
        }
        boolean escapes = rel.isEmpty() || rel.startsWith("/") || rel.matches("^[A-Za-z]:.*");
        for (String segment : rel.split("/")) {
            escapes |= "..".equals(segment);
        }
        Path source;
        try {
            source = escapes ? null : realConfigRoot.resolve(rel).normalize();
        } catch (InvalidPathException e) {
            source = null;
        }
        if (source == null || !source.startsWith(realConfigRoot)) {
            throw new StagingException(key + ": path escapes the configuration root: " + ref);
        }
        if (!Files.exists(source, LinkOption.NOFOLLOW_LINKS)) {
            throw new StagingException(key + ": file not found in the effective configuration: " + ref);
        }
        Path real = source.toRealPath();
        if (!real.startsWith(realConfigRoot)) {
            throw new StagingException(key + ": path escapes the configuration root: " + ref);
        }
        if (!Files.isRegularFile(real)) {
            throw new StagingException(key + ": not a regular file in the effective configuration: " + ref);
        }
        if (Files.size(real) > MAX_RULE_FILE_BYTES) {
            throw new StagingException(key + ": file larger than " + MAX_RULE_FILE_BYTES / (1024 * 1024)
                    + " MiB: " + ref);
        }
        Path target = effective.resolve(rel).normalize();
        if (!target.startsWith(effective)) {
            throw new StagingException(key + ": path escapes the configuration root: " + ref);
        }
        Files.createDirectories(target.getParent());
        Files.copy(real, target, StandardCopyOption.REPLACE_EXISTING);
        return new ToolConfig(true, QG_DIR + "/" + EFFECTIVE_DIR + "/" + rel);
    }

    private static String displayPath(String module) {
        String m = module.replace('\\', '/');
        while (m.startsWith("./")) {
            m = m.substring(2);
        }
        while (m.endsWith("/")) {
            m = m.substring(0, m.length() - 1);
        }
        return m.isEmpty() || ".".equals(m) ? "" : m + "/";
    }

    /**
     * Deletes {@code path} and, when it is a real directory, everything in it. A symbolic link, Windows junction or
     * other reparse point is removed itself and never entered, so nothing outside the tree is touched: a directory is
     * only descended into when its real path is exactly the real path of its parent plus its own name.
     */
    private static void deleteWithoutFollowing(Path path) throws IOException {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        Path parent = path.toAbsolutePath().getParent();
        deleteTree(path, parent.toRealPath().resolve(path.getFileName().toString()));
    }

    private static void deleteTree(Path path, Path expectedReal) throws IOException {
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) && path.toRealPath().equals(expectedReal)) {
            try (Stream<Path> children = Files.list(path)) {
                for (Path child : children.toList()) {
                    deleteTree(child, expectedReal.resolve(child.getFileName().toString()));
                }
            }
        }
        Files.delete(path); // a link or junction is removed itself, its target is untouched
    }

    private static void writeSettings(Path root, String xml) throws IOException {
        Path dir = root.resolve(QG_DIR);
        if (Files.isSymbolicLink(dir)) {
            throw new IOException(QG_DIR + " is a symbolic link");
        }
        Files.createDirectories(dir);
        Path file = root.resolve(MavenCommandBuilder.SETTINGS_RELATIVE_PATH);
        Files.deleteIfExists(file);
        Files.writeString(file, xml, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
    }

    /**
     * The only cases in which an enabled tool may legitimately write no report: ArchUnit (surefire) when the module
     * has no test sources; Checkstyle and PMD when the module has no Java sources outside {@code src/test} and
     * {@code target}; SpotBugs when, in addition, {@code target/classes} holds no class file.
     */
    private static boolean nothingToAnalyze(String tool, Path moduleDir) {
        return switch (tool) {
            case "archunit" -> !containsFile(moduleDir.resolve("src/test"), List.of(), TEST_SOURCE_SUFFIXES);
            case "formatting" -> !containsFile(moduleDir.resolve("src"), List.of(), List.of(".java"));
            case "checkstyle", "pmd" -> !hasMainJava(moduleDir);
            case "spotbugs" -> !hasMainJava(moduleDir)
                    && !containsFile(moduleDir.resolve("target/classes"), List.of(), List.of(".class"));
            default -> false;
        };
    }

    private static boolean hasMainJava(Path moduleDir) {
        return containsFile(moduleDir, List.of(moduleDir.resolve("target"), moduleDir.resolve("src/test"),
                moduleDir.resolve(QG_DIR)), List.of(".java"));
    }

    /** True when a regular file with one of the suffixes lies under {@code dir}, skipping {@code excluded} trees. */
    private static boolean containsFile(Path dir, List<Path> excluded, List<String> suffixes) {
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        boolean[] found = {false};
        try {
            Files.walkFileTree(dir, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path d,
                        BasicFileAttributes attrs) {
                    return excluded.contains(d) ? FileVisitResult.SKIP_SUBTREE
                            : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path f,
                        BasicFileAttributes attrs) {
                    String name = f.getFileName().toString();
                    if (attrs.isRegularFile() && suffixes.stream().anyMatch(name::endsWith)) {
                        found[0] = true;
                        return FileVisitResult.TERMINATE;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path f, IOException e) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            return true; // unreadable: assume there is something to analyze (fail closed)
        }
        return found[0];
    }

    private static String describe(Duration d) {
        return d.toMinutes() > 0 ? d.toMinutes() + " min" : d.toSeconds() + " s";
    }

    /** Regular files (never symbolic links, which could point outside the checkout) matching the globs. */
    private static List<Path> collectReports(Path moduleDir, List<String> globs) {
        List<Path> out = new ArrayList<>();
        for (String glob : globs) {
            Path start = moduleDir.resolve(staticPrefix(glob));
            if (!Files.isDirectory(start, LinkOption.NOFOLLOW_LINKS)) {
                continue;
            }
            PathMatcher matcher = FileSystems.getDefault().getPathMatcher("glob:" + glob);
            try (Stream<Path> files = Files.walk(start)) {
                files.filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS))
                        .filter(p -> matcher.matches(moduleDir.relativize(p)))
                        .sorted()
                        .forEach(p -> {
                            if (!out.contains(p)) {
                                out.add(p);
                            }
                        });
            } catch (IOException e) {
                // an unreadable report directory counts as no reports
            }
        }
        return out;
    }

    private static String staticPrefix(String glob) {
        String[] parts = glob.split("/");
        StringBuilder prefix = new StringBuilder();
        for (int i = 0; i < parts.length - 1; i++) {
            if (parts[i].matches(".*[*?\\[{].*")) {
                break;
            }
            prefix.append(parts[i]).append('/');
        }
        return prefix.toString();
    }

    private static long countNonBlankLines(Path sourceRoot) {
        if (!Files.isDirectory(sourceRoot, LinkOption.NOFOLLOW_LINKS)) {
            return 0;
        }
        try (Stream<Path> files = Files.walk(sourceRoot)) {
            long total = 0;
            for (Path f : files.filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)).toList()) {
                total += nonBlankLines(f);
            }
            return total;
        } catch (IOException e) {
            return 0;
        }
    }

    /** Streams the file with bounded memory; files above {@link #MAX_SOURCE_BYTES} are skipped unread. */
    private static long nonBlankLines(Path file) {
        try {
            if (Files.size(file) > MAX_SOURCE_BYTES) {
                return 0;
            }
            long count = 0;
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(Files.newInputStream(file), StandardCharsets.UTF_8))) {
                for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                    if (!line.isBlank()) {
                        count++;
                    }
                }
            }
            return count;
        } catch (IOException e) {
            return 0; // an unreadable source file adds nothing
        }
    }

    /** True when the real path of {@code dir} stays inside the real checkout root (symlinks resolved). */
    private static boolean confined(Path root, Path dir) {
        try {
            return !Files.exists(dir) || dir.toRealPath().startsWith(root.toRealPath());
        } catch (IOException e) {
            return false;
        }
    }

    private List<Finding> toFindings(Path root, List<RawFinding> raw) {
        Map<String, Optional<List<String>>> cache = new HashMap<>();
        Function<String, List<String>> fileLines = file ->
                cache.computeIfAbsent(file, f -> Optional.ofNullable(readLines(root, f))).orElse(null);
        List<String> fingerprints = fingerprinter.fingerprints(raw, fileLines);
        List<Finding> out = new ArrayList<>(raw.size());
        for (int i = 0; i < raw.size(); i++) {
            RawFinding f = raw.get(i);
            String fingerprint = fingerprints.get(i);
            List<String> lines = f.file() == null ? null : fileLines.apply(f.file());
            List<String> snippet = List.of();
            int start = 0;
            if (lines != null && f.line() != null && f.line() >= 1 && f.line() <= lines.size()) {
                start = Math.max(1, f.line() - SNIPPET_CONTEXT);
                int end = Math.min(lines.size(), f.line() + SNIPPET_CONTEXT);
                snippet = List.copyOf(lines.subList(start - 1, end));
            }
            out.add(new Finding(UUID.nameUUIDFromBytes(fingerprint.getBytes(StandardCharsets.UTF_8)), fingerprint,
                    f, snippet, start, BaselineStatus.EXISTING, false, false, null, null, f.autoFixable(), null));
        }
        return out;
    }

    /** Lines of a repo-relative file inside the checkout; null when absent, too large or outside the checkout. */
    private static List<String> readLines(Path root, String file) {
        try {
            Path p = root.resolve(file).normalize();
            if (!p.startsWith(root) || !Files.isRegularFile(p)) {
                return null;
            }
            if (!p.toRealPath().startsWith(root.toRealPath()) || Files.size(p) > MAX_SOURCE_BYTES) {
                return null;
            }
            return new String(Files.readAllBytes(p), StandardCharsets.UTF_8).lines().toList();
        } catch (IOException | InvalidPathException e) {
            return null;
        }
    }
}
