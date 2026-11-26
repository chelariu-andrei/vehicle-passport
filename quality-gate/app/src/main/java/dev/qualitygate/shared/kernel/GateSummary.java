package dev.qualitygate.shared.kernel;

/**
 * Headline of one gate evaluation. {@code baseNote} says which baseline was used (or why none was);
 * {@code scores} is null when nothing was evaluated (configuration error, fork skip, analysis error).
 */
public record GateSummary(GateResult gate, String headSha, String baseSha, String baseNote, Scores scores) {
}
