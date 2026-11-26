package dev.qualitygate.finding.application.port.in;

import dev.qualitygate.shared.kernel.RawFinding;
import java.util.List;
import java.util.function.Function;

public interface FingerprintFindingsUseCase {

    /**
     * @param fileLines lines of a repo-relative file, or null when it cannot be read
     * @return fingerprints in the order of {@code findings}
     */
    List<String> fingerprints(List<RawFinding> findings, Function<String, List<String>> fileLines);
}
