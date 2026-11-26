package dev.qualitygate.analysis.application.port.out;

import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.RawFinding;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/** Turns one analysis tool's report files into raw findings. */
public interface AnalyzerPort {

    /** "checkstyle" | "pmd" | "spotbugs" | "archunit" | "formatting". */
    String tool();

    /** Categories this analyzer can report; "measured" categories are the union over the enabled analyzers. */
    Set<Category> categories();

    boolean enabled(QualityConfig cfg);

    /** Report file globs, relative to the module directory. */
    List<String> reportGlobs();

    /**
     * Binary-tool steps to run in the module directory after Maven and before the reports are collected; each writes
     * one of this analyzer's report files. Empty for analyzers that read Maven's reports.
     */
    default List<BinaryStep> binarySteps(QualityConfig cfg, Path moduleDir) {
        return List.of();
    }

    /** Parses the reports; every returned file path is repo-relative and uses {@code /}. */
    List<RawFinding> parse(List<Path> reports, Path repoRoot, String module);

    /** Number of failed test cases in the reports that are not findings of this analyzer; 0 unless it reads tests. */
    default int countTestFailures(List<Path> reports) {
        return 0;
    }
}
