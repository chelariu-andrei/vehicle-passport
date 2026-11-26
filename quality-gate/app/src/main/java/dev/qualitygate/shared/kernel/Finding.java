package dev.qualitygate.shared.kernel;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record Finding(
        UUID id,
        String fingerprint,
        RawFinding raw,
        List<String> snippet,
        int snippetStartLine,
        BaselineStatus status,
        boolean inDiff,
        boolean gating,
        String firstSeenSha,
        Instant firstSeenAt,
        boolean autoFixable,
        String remediation) {
}
