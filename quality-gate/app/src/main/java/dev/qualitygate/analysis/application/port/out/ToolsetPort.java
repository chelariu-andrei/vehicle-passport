package dev.qualitygate.analysis.application.port.out;

import dev.qualitygate.shared.kernel.Toolset;

/** Supplies the pinned analysis tool versions (toolset.properties). */
public interface ToolsetPort {

    Toolset toolset();
}
