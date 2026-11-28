package dev.qualitygate.analysis.domain.service;

import java.util.List;
import java.util.Optional;

/**
 * Picks the runner image for a requested Java version. Only 21 and 25 images exist (the pinned analysis tools need a
 * Java 21+ runtime); a request uses the smallest of them that is at least the requested version, so 17 runs on the
 * 21 image (JDK 21 compiles Java 17 sources). Versions above 25 or below 8 have no image.
 */
public final class RunnerImage {

    public static final List<Integer> SUPPORTED = List.of(21, 25);
    private static final int MIN_JAVA = 8;

    private RunnerImage() {
    }

    /** {@code qg-runner:<21|25>-<toolsetVersion>}, or empty when no image can build that Java version. */
    public static Optional<String> tagFor(int javaVersion, String toolsetVersion) {
        if (javaVersion < MIN_JAVA) {
            return Optional.empty();
        }
        return SUPPORTED.stream()
                .filter(v -> v >= javaVersion)
                .findFirst()
                .map(v -> "qg-runner:" + v + "-" + toolsetVersion);
    }
}
