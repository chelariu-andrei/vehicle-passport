package dev.qualitygate.shared.kernel;

import java.util.List;

/**
 * Outcome of analyzing one checkout. {@code findings} are fingerprinted and carry snippets, but are not yet
 * evaluated: status EXISTING, {@code inDiff} and {@code gating} false. {@code error} and {@code logTail} are set
 * only when the build did not succeed.
 */
public record CheckoutAnalysis(
        boolean buildSucceeded,
        String error,
        String logTail,
        List<Finding> findings,
        int testFailures,
        double kloc) {

    public CheckoutAnalysis {
        findings = List.copyOf(findings);
    }

    public static CheckoutAnalysis failed(String error, String logTail) {
        return new CheckoutAnalysis(false, error, logTail, List.of(), 0, 1.0);
    }
}
