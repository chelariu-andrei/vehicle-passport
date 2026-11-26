package dev.qualitygate.ci.application.port.in;


/** Runs one CI gate evaluation and reports the process exit code. */
public interface RunCiGateUseCase {

    ExitCode run(CiArgs args);
}
