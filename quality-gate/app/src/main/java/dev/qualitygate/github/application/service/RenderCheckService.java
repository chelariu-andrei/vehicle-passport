package dev.qualitygate.github.application.service;

import dev.qualitygate.github.application.port.in.RenderCheckUseCase;
import dev.qualitygate.github.domain.service.CheckRenderer;
import dev.qualitygate.github.domain.service.PipelineDiagram;
import dev.qualitygate.shared.kernel.CheckRendering;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateSummary;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;

@ApplicationScoped
public class RenderCheckService implements RenderCheckUseCase {

    private final CheckRenderer renderer = new CheckRenderer();
    private final PipelineDiagram diagram = new PipelineDiagram();

    @Override
    public CheckRendering render(GateSummary summary, List<Finding> findings, List<Finding> fixed,
                                 boolean configChangedInPr, List<String> errors, String footerNote) {
        return renderer.render(summary, findings, fixed, configChangedInPr, errors, footerNote);
    }

    @Override
    public String renderDiagram(GateSummary summary, List<Finding> findings, List<Finding> fixed,
                                List<String> errors, String diagramNote) {
        return diagram.render(summary, findings, fixed, errors, diagramNote);
    }
}
