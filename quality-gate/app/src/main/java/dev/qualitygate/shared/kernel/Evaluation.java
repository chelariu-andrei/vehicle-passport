package dev.qualitygate.shared.kernel;

import java.util.List;

/** Outcome of evaluating a run's findings against its baseline. */
public record Evaluation(GateResult gate, List<Finding> classified, List<Finding> fixed, Scores scores) {
}
