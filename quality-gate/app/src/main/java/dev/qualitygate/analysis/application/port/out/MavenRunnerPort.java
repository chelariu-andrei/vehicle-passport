package dev.qualitygate.analysis.application.port.out;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/** Runs {@code mvn} with the given arguments in a working directory. */
public interface MavenRunnerPort {

    MavenResult run(Path workdir, List<String> argv, Duration timeout);

    record MavenResult(int exitCode, boolean timedOut, String logTail100, String fullLog) {}
}
