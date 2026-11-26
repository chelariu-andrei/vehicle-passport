package dev.qualitygate.finding.domain.model;

import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateResult;
import dev.qualitygate.shared.kernel.Scores;
import java.util.List;

/** Outcome of evaluating a run's findings against its baseline. */
public record Evaluation(GateResult gate, List<Finding> classified, List<Finding> fixed, Scores scores) {
}
