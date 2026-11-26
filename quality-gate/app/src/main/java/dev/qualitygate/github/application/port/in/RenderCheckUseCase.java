package dev.qualitygate.github.application.port.in;

import dev.qualitygate.shared.kernel.CheckRendering;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateSummary;
import java.util.List;

/** Renders the Check-run title, markdown summary, conclusion and annotations of one gate evaluation. */
public interface RenderCheckUseCase {

    /**
     * @param findings head findings, classified; only NEW ones are annotated
     * @param errors readable error messages (PR-controlled text, escaped by the renderer)
     * @param footerNote trusted markdown appended at the end of the summary
     */
    CheckRendering render(GateSummary summary, List<Finding> findings, List<Finding> fixed,
                          boolean configChangedInPr, List<String> errors, String footerNote);

    /** Markdown with the run's Mermaid pipeline diagram and the top new findings, for the job summary. */
    String renderDiagram(GateSummary summary, List<Finding> findings, List<Finding> fixed, List<String> errors,
                         String diagramNote);
}
