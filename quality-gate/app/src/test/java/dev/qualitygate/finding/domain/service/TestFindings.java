package dev.qualitygate.finding.domain.service;

import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.Severity;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class TestFindings {

    private TestFindings() {
    }

    static Finding finding(String fp, Category cat, Severity sev, String file, int line) {
        RawFinding raw = new RawFinding("t", "R", null, cat, sev, file, line, line, "m", Map.of());
        return new Finding(UUID.randomUUID(), fp, raw, List.of(), line, BaselineStatus.NEW, false, false,
                null, null, false, null);
    }

    static Finding finding(String fp, Category cat, Severity sev) {
        return finding(fp, cat, sev, "A.java", 5);
    }
}
