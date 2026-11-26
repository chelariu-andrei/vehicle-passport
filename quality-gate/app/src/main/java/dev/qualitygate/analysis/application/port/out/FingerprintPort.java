package dev.qualitygate.analysis.application.port.out;

import dev.qualitygate.shared.kernel.RawFinding;
import java.util.List;
import java.util.function.Function;

/** Content-based fingerprints of raw findings, in the order of {@code findings}. Owned by the finding feature. */
public interface FingerprintPort {

    /** @param fileLines lines of a repo-relative file, or null when it cannot be read */
    List<String> fingerprints(List<RawFinding> findings, Function<String, List<String>> fileLines);
}
