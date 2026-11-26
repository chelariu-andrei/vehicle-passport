package dev.qualitygate.ci.infrastructure.feature;

import dev.qualitygate.analysis.application.port.in.AnalyzeCheckoutUseCase;
import dev.qualitygate.ci.application.port.out.AnalysisPort;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.CheckoutAnalysis;
import dev.qualitygate.shared.kernel.PairAnalysis;
import dev.qualitygate.shared.kernel.QualityConfig;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.nio.file.Path;
import java.util.Set;

/** ci to analysis: the only way the CI gate builds and analyzes a checkout. */
@ApplicationScoped
public class AnalysisFeatureAdapter implements AnalysisPort {

    private final AnalyzeCheckoutUseCase analysis;

    @Inject
    public AnalysisFeatureAdapter(AnalyzeCheckoutUseCase analysis) {
        this.analysis = analysis;
    }

    @Override
    public CheckoutAnalysis analyze(Path checkout, QualityConfig cfg, Path configRoot) {
        return analysis.analyze(checkout, cfg, configRoot);
    }

    @Override
    public Set<Category> measuredCategories(QualityConfig cfg) {
        return analysis.measuredCategories(cfg);
    }

    @Override
    public PairAnalysis comparePair(Path base, Path head, QualityConfig cfg) {
        return analysis.comparePair(base, head, cfg);
    }

    @Override
    public String toolsetVersion() {
        return analysis.toolsetVersion();
    }
}
