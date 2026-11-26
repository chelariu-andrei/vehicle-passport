package dev.qualitygate.analysis.application.port.out;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/** Runs a pinned binary tool (not Maven) as a local process in a working directory. */
public interface BinaryToolPort {

    ToolResult run(Path workdir, List<String> argv, Duration timeout);

    /** Output is bounded: {@code stdout} is cut at 16 MiB and {@code stderr} at 64 KiB. */
    record ToolResult(int exitCode, boolean timedOut, String stdout, String stderr) {}
}
