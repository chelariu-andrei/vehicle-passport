package dev.qualitygate.ci.infrastructure.output;

import dev.qualitygate.ci.application.port.in.CiArgs;
import dev.qualitygate.ci.application.port.out.GateOutputPort;
import dev.qualitygate.ci.domain.model.CiGateReport;
import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;

/**
 * Placeholder until the file and Check-run outputs exist: writes nothing, so a run is reported by its exit code
 * only. It deliberately does not print the report: finding messages and Maven logs are PR-controlled, and printing
 * them unescaped would allow workflow-command injection. Any other {@link GateOutputPort} bean replaces it.
 */
@DefaultBean
@ApplicationScoped
public class NoOpGateOutput implements GateOutputPort {

    @Override
    public void write(CiGateReport report, CiArgs args) {
        // intentionally empty
    }
}
