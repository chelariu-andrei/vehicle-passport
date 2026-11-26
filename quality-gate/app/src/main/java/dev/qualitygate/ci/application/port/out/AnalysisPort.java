package dev.qualitygate.ci.application.port.out;

import dev.qualitygate.shared.kernel.CheckoutAnalysis;
import dev.qualitygate.shared.kernel.QualityConfig;
import java.nio.file.Path;

/** The analysis feature, as the CI gate sees it. */
public interface AnalysisPort {

    /** Builds and analyzes one checkout with {@code cfg}; a failed build is a result, not an exception. */
    CheckoutAnalysis analyze(Path checkout, QualityConfig cfg);

    /** Version of the pinned toolset, part of the baseline identity. */
    String toolsetVersion();
}
