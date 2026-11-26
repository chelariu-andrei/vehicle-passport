package dev.qualitygate.ci.api;

import dev.qualitygate.ci.application.port.in.CiArgs;
import dev.qualitygate.ci.application.port.in.ExitCode;
import dev.qualitygate.ci.application.port.in.RunCiGateUseCase;
import dev.qualitygate.ci.domain.service.ConsoleText;
import io.quarkus.runtime.QuarkusApplication;
import io.quarkus.runtime.annotations.QuarkusMain;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import java.util.function.Consumer;

/** Command-line entry point of the CI gate (run with the {@code ci} profile). */
@QuarkusMain(name = "ci")
public class CiMain implements QuarkusApplication {

    @Inject
    Instance<RunCiGateUseCase> useCase;

    @Override
    public int run(String... args) {
        CiArgs parsed;
        try {
            parsed = CiArgs.parse(args);
        } catch (IllegalArgumentException e) {
            System.err.println(ConsoleText.sanitize(e.getMessage()));
            return ExitCode.ERROR.code();
        }
        if (!useCase.isResolvable()) {
            System.err.println("CI gate is not available: no RunCiGateUseCase");
            return ExitCode.ERROR.code();
        }
        return runGuarded(useCase.get(), parsed, System.err::println);
    }

    /** Any uncaught throwable is an ERROR (2), never a FAILED (1) that would look like a gate verdict. */
    static int runGuarded(RunCiGateUseCase gate, CiArgs args, Consumer<String> stderr) {
        try {
            return gate.run(args).code();
        } catch (Throwable t) {
            stderr.accept("quality-gate: unexpected " + t.getClass().getSimpleName() + ": "
                    + ConsoleText.sanitize(t.getMessage()));
            return ExitCode.ERROR.code();
        }
    }
}
