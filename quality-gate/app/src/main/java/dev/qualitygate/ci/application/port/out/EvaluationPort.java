package dev.qualitygate.ci.application.port.out;

import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.Evaluation;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.PrDiff;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.Severity;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/** The finding feature (fingerprints, baseline diff, diff scope, gate, scores), as the CI gate sees it. */
public interface EvaluationPort {

    /** Same contract as {@code EvaluateFindingsUseCase.evaluate}: {@code base} null means no baseline. */
    Evaluation evaluate(List<Finding> head, List<Finding> base, PrDiff diff, Severity failOn, double kloc,
                        Set<Category> measured);

    /**
     * Content fingerprints in the order of {@code findings}.
     *
     * @param fileLines lines of a repo-relative file, or null when it cannot be read
     */
    List<String> fingerprints(List<RawFinding> findings, Function<String, List<String>> fileLines);
}
