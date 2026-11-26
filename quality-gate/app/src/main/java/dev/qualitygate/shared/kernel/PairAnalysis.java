package dev.qualitygate.shared.kernel;

import java.util.List;
import java.util.Set;

/**
 * Outcome of the analyzers that compare the base and the head tree (the OpenAPI breaking-change check). {@code findings}
 * are fingerprinted like those of a checkout analysis but have no baseline counterpart, so they all classify as NEW.
 * {@code measured} lists the categories that were really compared (a skipped comparison measures nothing);
 * {@code notes} say what was skipped and why. {@code error} is set only when {@code succeeded} is false.
 */
public record PairAnalysis(
        boolean succeeded,
        String error,
        List<Finding> findings,
        List<String> notes,
        Set<Category> measured) {

    public PairAnalysis {
        findings = List.copyOf(findings);
        notes = List.copyOf(notes);
        measured = Set.copyOf(measured);
    }

    /** No pair analyzer ran (none enabled, or no baseline to compare against). */
    public static PairAnalysis none() {
        return new PairAnalysis(true, null, List.of(), List.of(), Set.of());
    }

    public static PairAnalysis failed(String error) {
        return new PairAnalysis(false, error, List.of(), List.of(), Set.of());
    }
}
