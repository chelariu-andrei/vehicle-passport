package dev.qualitygate.ci.api;

import dev.qualitygate.ci.application.port.in.CiArgs;
import dev.qualitygate.ci.application.port.in.ExitCode;
import dev.qualitygate.ci.application.port.in.RunCiGateUseCase;
import io.quarkus.runtime.QuarkusApplication;
import io.quarkus.runtime.annotations.QuarkusMain;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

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
            System.err.println(e.getMessage());
            return ExitCode.ERROR.code();
        }
        if (!useCase.isResolvable()) {
            System.err.println("CI gate is not implemented yet: no RunCiGateUseCase available");
            return ExitCode.ERROR.code();
        }
        return useCase.get().run(parsed).code();
    }
}
