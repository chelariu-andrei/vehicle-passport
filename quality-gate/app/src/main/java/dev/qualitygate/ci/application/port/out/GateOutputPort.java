package dev.qualitygate.ci.application.port.out;

import dev.qualitygate.ci.application.port.in.CiArgs;
import dev.qualitygate.ci.domain.model.CiGateReport;

/** Writes the outputs of one CI run (files, summary, annotations). Called exactly once per run. */
public interface GateOutputPort {

    void write(CiGateReport report, CiArgs args);
}
