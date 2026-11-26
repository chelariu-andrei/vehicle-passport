package dev.qualitygate.analysis.infrastructure.process;

import java.io.IOException;

/** Seam over {@link ProcessBuilder#start()} so tests can fake processes. */
public interface ProcessLauncher {

    Process start(ProcessBuilder builder) throws IOException;
}
