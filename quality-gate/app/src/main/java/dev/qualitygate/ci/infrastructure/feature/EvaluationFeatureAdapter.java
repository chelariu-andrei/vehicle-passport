package dev.qualitygate.ci.infrastructure.feature;

import dev.qualitygate.ci.application.port.out.EvaluationPort;
import dev.qualitygate.finding.application.port.in.EvaluateFindingsUseCase;
import dev.qualitygate.finding.application.port.in.FingerprintFindingsUseCase;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.Evaluation;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.PrDiff;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.Severity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/** ci to finding: the only way the CI gate fingerprints and evaluates findings. */
@ApplicationScoped
public class EvaluationFeatureAdapter implements EvaluationPort {

    private final EvaluateFindingsUseCase evaluation;
    private final FingerprintFindingsUseCase fingerprints;

    @Inject
    public EvaluationFeatureAdapter(EvaluateFindingsUseCase evaluation, FingerprintFindingsUseCase fingerprints) {
        this.evaluation = evaluation;
        this.fingerprints = fingerprints;
    }

    @Override
    public Evaluation evaluate(List<Finding> head, List<Finding> base, PrDiff diff, Severity failOn, double kloc,
                               Set<Category> measured) {
        return evaluation.evaluate(head, base, diff, failOn, kloc, measured);
    }

    @Override
    public List<String> fingerprints(List<RawFinding> findings, Function<String, List<String>> fileLines) {
        return fingerprints.fingerprints(findings, fileLines);
    }
}
