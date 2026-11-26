package dev.qualitygate.analysis.application.port.out;

import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.RawFinding;
import java.nio.file.Path;
import java.util.List;

/** Turns one analysis tool's report files into raw findings. */
public interface AnalyzerPort {

    /** "checkstyle" | "pmd" | "spotbugs" | "archunit". */
    String tool();

    boolean enabled(QualityConfig cfg);

    /** Report file globs, relative to the module directory. */
    List<String> reportGlobs();

    /** Parses the reports; every returned file path is repo-relative and uses {@code /}. */
    List<RawFinding> parse(List<Path> reports, Path repoRoot, String module);

    /** Number of failed test cases in the reports that are not findings of this analyzer; 0 unless it reads tests. */
    default int countTestFailures(List<Path> reports) {
        return 0;
    }
}
