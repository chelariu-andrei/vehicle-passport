package dev.qualitygate.analysis.infrastructure.adapter.formatting;

import static dev.qualitygate.analysis.infrastructure.adapter.AdapterSupport.repoRelative;

import dev.qualitygate.analysis.application.port.out.AnalyzerPort;
import dev.qualitygate.analysis.application.port.out.BinaryStep;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.Severity;
import jakarta.enterprise.context.ApplicationScoped;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * google-java-format as a gate: {@code gjf --dry-run --set-exit-if-changed} over the module's {@code src/**}{@code /*.java}
 * lists the files it would change, one finding per such file (rule {@code NotFormatted}, no line). The version is the
 * pinned {@code gjf} of the runner image, the same one {@code quality-gate/format.sh} downloads, so the result is
 * the same on every machine.
 */
@ApplicationScoped
public class FormattingAdapter implements AnalyzerPort {

    public static final String REPORT = "target/qg/formatting.txt";
    public static final String RULE = "NotFormatted";
    private static final String SRC = "src/";
    private static final String JAVA = ".java";

    @Override
    public String tool() {
        return "formatting";
    }

    @Override
    public Set<Category> categories() {
        return EnumSet.of(Category.FORMATTING);
    }

    @Override
    public boolean enabled(QualityConfig cfg) {
        return cfg.formatting() != null && cfg.formatting().enabled();
    }

    @Override
    public List<String> reportGlobs() {
        return List.of(REPORT);
    }

    /** Empty when the module has no Java source under {@code src/} (nothing to format, so no report either). */
    @Override
    public List<BinaryStep> binarySteps(QualityConfig cfg, Path moduleDir) {
        List<String> files = sourceFiles(moduleDir);
        if (files.isEmpty()) {
            return List.of();
        }
        List<String> argv = new ArrayList<>();
        argv.add("gjf");
        if (cfg.formatting().aosp()) {
            argv.add("--aosp");
        }
        argv.add("--dry-run");
        argv.add("--set-exit-if-changed");
        // The @args file is split on whitespace by google-java-format, so a path with whitespace goes on the command
        // line itself (a process argument, no quoting needed).
        List<String> inArgsFile = new ArrayList<>();
        for (String file : files) {
            if (file.chars().anyMatch(Character::isWhitespace)) {
                argv.add(file);
            } else {
                inArgsFile.add(file);
            }
        }
        // Exit 1 means "files would change" (or a file could not be parsed, which writes to stderr: both fail closed).
        return List.of(new BinaryStep(argv, inArgsFile, REPORT, Set.of(0, 1), true));
    }

    @Override
    public List<RawFinding> parse(List<Path> reports, Path repoRoot, String module) {
        TreeSet<String> files = new TreeSet<>();
        for (Path report : reports) {
            try {
                for (String line : Files.readAllLines(report)) {
                    String path = line.strip();
                    if (!path.isEmpty()) {
                        files.add(path);
                    }
                }
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot read report " + report, e);
            }
        }
        String prefix = modulePrefix(module);
        List<RawFinding> out = new ArrayList<>();
        for (String reported : files) {
            String moduleRelative = repoRelative(reported, repoRoot);
            if (!moduleRelative.startsWith(SRC) || !moduleRelative.endsWith(JAVA)) {
                continue; // only the module's own sources are in scope
            }
            String file = prefix + moduleRelative;
            Map<String, String> raw = new LinkedHashMap<>();
            raw.put("file", file);
            out.add(new RawFinding("formatting", RULE, null, Category.FORMATTING, Severity.MINOR, file, null, null,
                    "File is not formatted with google-java-format: " + file, raw, true));
        }
        return out;
    }

    private static String modulePrefix(String module) {
        String m = module == null ? "" : module.replace('\\', '/');
        while (m.startsWith("./")) {
            m = m.substring(2);
        }
        while (m.endsWith("/")) {
            m = m.substring(0, m.length() - 1);
        }
        return m.isEmpty() || ".".equals(m) ? "" : m + "/";
    }

    /** Regular {@code *.java} files below {@code <module>/src} (never through symbolic links), sorted, module-relative. */
    private static List<String> sourceFiles(Path moduleDir) {
        Path src = moduleDir.resolve("src");
        if (!Files.isDirectory(src, LinkOption.NOFOLLOW_LINKS)) {
            return List.of();
        }
        TreeSet<String> out = new TreeSet<>();
        try {
            Files.walkFileTree(src, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    String relative = moduleDir.relativize(file).toString().replace('\\', '/');
                    // a control character (newline) in a path would split it in the args file
                    if (attrs.isRegularFile() && !attrs.isSymbolicLink() && relative.endsWith(JAVA)
                            && relative.chars().noneMatch(Character::isISOControl)) {
                        out.add(relative);
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException e) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot list the sources of " + moduleDir, e);
        }
        return List.copyOf(out);
    }
}
