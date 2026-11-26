package dev.qualitygate.report.application.service;

import dev.qualitygate.report.application.port.in.ExportSarifUseCase;
import dev.qualitygate.report.domain.service.SarifExporter;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateSummary;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;
import java.util.Map;

@ApplicationScoped
public class ExportSarifService implements ExportSarifUseCase {

    private final SarifExporter exporter = new SarifExporter();

    @Override
    public Map<String, Object> export(List<Finding> findings, GateSummary summary) {
        return exporter.export(findings, summary);
    }
}
