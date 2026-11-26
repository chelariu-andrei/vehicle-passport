package dev.qualitygate.ci.application.port.out;

import dev.qualitygate.shared.kernel.CheckRendering;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateSummary;
import java.util.List;
import java.util.Map;

/** What the CI outputs need from the github and report features: the Check content and the SARIF tree. */
public interface ReportRenderPort {

    CheckRendering renderCheck(GateSummary summary, List<Finding> findings, List<Finding> fixed,
                               boolean configChangedInPr, List<String> errors, String footerNote);

    String renderDiagram(GateSummary summary, List<Finding> findings, List<Finding> fixed, List<String> errors,
                         String diagramNote);

    Map<String, Object> sarif(List<Finding> findings, GateSummary summary);
}
