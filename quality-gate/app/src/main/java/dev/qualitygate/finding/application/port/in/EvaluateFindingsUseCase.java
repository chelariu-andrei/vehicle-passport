package dev.qualitygate.finding.application.port.in;

import dev.qualitygate.finding.domain.model.Evaluation;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.PrDiff;
import dev.qualitygate.shared.kernel.Severity;
import java.util.List;
import java.util.Set;

public interface EvaluateFindingsUseCase {

    /**
     * @param head     fingerprinted findings of the run
     * @param base     baseline findings already re-fingerprinted for renames, or null when there is no baseline
     * @param diff     PR diff, or null for a push run
     * @param failOn   minimum severity that gates
     * @param kloc     thousands of non-blank lines analyzed
     * @param measured categories that have an enabled analyzer
     */
    Evaluation evaluate(List<Finding> head, List<Finding> base, PrDiff diff, Severity failOn, double kloc,
                        Set<Category> measured);
}
