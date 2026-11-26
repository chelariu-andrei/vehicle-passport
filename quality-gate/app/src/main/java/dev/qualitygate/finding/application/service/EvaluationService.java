package dev.qualitygate.finding.application.service;

import dev.qualitygate.finding.application.port.in.EvaluateFindingsUseCase;
import dev.qualitygate.finding.domain.model.Evaluation;
import dev.qualitygate.finding.domain.service.BaselineDiff;
import dev.qualitygate.finding.domain.service.DiffScope;
import dev.qualitygate.finding.domain.service.Gate;
import dev.qualitygate.finding.domain.service.Scoring;
import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateResult;
import dev.qualitygate.shared.kernel.PrDiff;
import dev.qualitygate.shared.kernel.Severity;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@ApplicationScoped
public class EvaluationService implements EvaluateFindingsUseCase {

    private final BaselineDiff baselineDiff = new BaselineDiff();
    private final DiffScope diffScope = new DiffScope();
    private final Gate gate = new Gate();
    private final Scoring scoring = new Scoring();

    @Override
    public Evaluation evaluate(List<Finding> head, List<Finding> base, PrDiff diff, Severity failOn,
                               double kloc, Set<Category> measured) {
        if (base == null) {
            List<Finding> existing = head.stream().map(EvaluationService::asExisting).toList();
            List<Finding> scoped = diffScope.apply(existing, null, failOn);
            return new Evaluation(GateResult.NO_BASELINE, scoped, List.of(),
                    scoring.score(scoped, kloc, measured));
        }
        Set<String> baseFingerprints = base.stream().map(Finding::fingerprint).collect(Collectors.toSet());
        Set<String> headFingerprints = head.stream().map(Finding::fingerprint).collect(Collectors.toSet());
        List<Finding> classified = diffScope.apply(baselineDiff.classify(head, baseFingerprints), diff, failOn);
        List<Finding> fixed = baselineDiff.fixed(base, headFingerprints);
        GateResult result = diff == null ? GateResult.PASSED : gate.evaluate(classified);
        return new Evaluation(result, classified, fixed, scoring.score(classified, kloc, measured));
    }

    private static Finding asExisting(Finding f) {
        return new Finding(f.id(), f.fingerprint(), f.raw(), f.snippet(), f.snippetStartLine(),
                BaselineStatus.EXISTING, false, false, f.firstSeenSha(), f.firstSeenAt(), f.autoFixable(),
                f.remediation());
    }
}
