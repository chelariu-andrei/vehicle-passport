package dev.qualitygate.report.application.port.in;

import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateSummary;
import java.util.List;
import java.util.Map;

/** Exports findings as a SARIF 2.1.0 document, as a plain map/list tree the caller serializes. */
public interface ExportSarifUseCase {

    Map<String, Object> export(List<Finding> findings, GateSummary summary);
}
