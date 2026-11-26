package dev.qualitygate.ci.application.port.out;

import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.CheckoutAnalysis;
import dev.qualitygate.shared.kernel.PairAnalysis;
import dev.qualitygate.shared.kernel.QualityConfig;
import java.nio.file.Path;
import java.util.Set;

/** The analysis feature, as the CI gate sees it. */
public interface AnalysisPort {

    /**
     * Builds and analyzes one checkout with {@code cfg}; a failed build is a result, not an exception. Rule files
     * that {@code cfg} references are read from {@code configRoot} (the effective-config checkout), never from
     * {@code checkout}.
     */
    CheckoutAnalysis analyze(Path checkout, QualityConfig cfg, Path configRoot);

    /** Version of the pinned toolset, part of the baseline identity. */
    String toolsetVersion();

    /** Categories with an enabled analyzer under {@code cfg}, so the others score as "not measured". */
    Set<Category> measuredCategories(QualityConfig cfg);

    /**
     * The analyzers that compare the base tree with the head tree (the OpenAPI breaking-change check), under the
     * effective {@code cfg}. Reads the committed content of both trees, so call it before either is built. Their
     * findings are all new; their categories are in {@link PairAnalysis#measured()}, not in
     * {@link #measuredCategories}.
     */
    PairAnalysis comparePair(Path base, Path head, QualityConfig cfg);
}
