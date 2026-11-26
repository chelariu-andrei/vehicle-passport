package dev.qualitygate.analysis.application.port.in;

import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.CheckoutAnalysis;
import dev.qualitygate.shared.kernel.QualityConfig;
import java.nio.file.Path;
import java.util.Set;

public interface AnalyzeCheckoutUseCase {

    /**
     * Builds and analyzes {@code checkout} with every configured module and enabled analyzer, without touching any
     * persistence. Writes only below {@code <checkout>/.qg/} (plus whatever Maven writes to {@code target/}).
     */
    CheckoutAnalysis analyze(Path checkout, QualityConfig cfg);

    /**
     * Like {@link #analyze(Path, QualityConfig)}, but every repo-path rule file {@code cfg} references (Checkstyle
     * config, PMD ruleset) is read from {@code configRoot}, the checkout the effective config came from, never from
     * {@code checkout}. The files are copied below {@code <checkout>/.qg/effective/}. A reference that is missing,
     * too large or escapes {@code configRoot} fails the analysis with a readable error before Maven runs.
     */
    CheckoutAnalysis analyze(Path checkout, QualityConfig cfg, Path configRoot);

    /** Version of the pinned toolset ({@code toolset.version}) analyses run with. */
    String toolsetVersion();

    /** Categories reported by the analyzers enabled under {@code cfg}; the others are "not measured". */
    Set<Category> measuredCategories(QualityConfig cfg);
}
