package dev.qualitygate.analysis.application.port.in;

import dev.qualitygate.shared.kernel.CheckoutAnalysis;
import dev.qualitygate.shared.kernel.QualityConfig;
import java.nio.file.Path;

public interface AnalyzeCheckoutUseCase {

    /**
     * Builds and analyzes {@code checkout} with every configured module and enabled analyzer, without touching any
     * persistence. Writes only below {@code <checkout>/.qg/} (plus whatever Maven writes to {@code target/}).
     */
    CheckoutAnalysis analyze(Path checkout, QualityConfig cfg);

    /** Version of the pinned toolset ({@code toolset.version}) analyses run with. */
    String toolsetVersion();
}
