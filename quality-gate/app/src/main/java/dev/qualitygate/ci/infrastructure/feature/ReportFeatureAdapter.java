package dev.qualitygate.ci.infrastructure.feature;

import dev.qualitygate.ci.application.port.out.ReportRenderPort;
import dev.qualitygate.github.application.port.in.RenderCheckUseCase;
import dev.qualitygate.report.application.port.in.ExportSarifUseCase;
import dev.qualitygate.shared.kernel.CheckRendering;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateSummary;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;

/** ci to github and report: the only way the CI gate renders the Check content and SARIF. */
@ApplicationScoped
public class ReportFeatureAdapter implements ReportRenderPort {

    private final RenderCheckUseCase check;
    private final ExportSarifUseCase sarif;

    @Inject
    public ReportFeatureAdapter(RenderCheckUseCase check, ExportSarifUseCase sarif) {
        this.check = check;
        this.sarif = sarif;
    }

    @Override
    public CheckRendering renderCheck(GateSummary summary, List<Finding> findings, List<Finding> fixed,
                                      boolean configChangedInPr, List<String> errors, String footerNote) {
        return check.render(summary, findings, fixed, configChangedInPr, errors, footerNote);
    }

    @Override
    public String renderDiagram(GateSummary summary, List<Finding> findings, List<Finding> fixed,
                                List<String> errors, String diagramNote) {
        return check.renderDiagram(summary, findings, fixed, errors, diagramNote);
    }

    @Override
    public Map<String, Object> sarif(List<Finding> findings, GateSummary summary) {
        return sarif.export(findings, summary);
    }
}
