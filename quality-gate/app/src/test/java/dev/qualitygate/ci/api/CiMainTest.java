package dev.qualitygate.ci.api;

import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.ci.application.port.in.CiArgs;
import dev.qualitygate.ci.application.port.in.ExitCode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class CiMainTest {

    private static final CiArgs ARGS = CiArgs.parse(new String[] {"--head", "h", "--out", "o", "--mode", "push"});

    static final class TestError extends Error {
        TestError(String message) {
            super(message);
        }
    }

    @Test
    void uncaughtError_mapsToExitError_neverFailed() {
        List<String> stderr = new ArrayList<>();

        int code = CiMain.runGuarded(a -> {
            throw new TestError("x\n::set-output name=a::b");
        }, ARGS, stderr::add);

        assertThat(code).isEqualTo(ExitCode.ERROR.code()).isEqualTo(2);
        assertThat(stderr).singleElement().satisfies(l -> assertThat(l).contains("TestError")
                .doesNotContain("\n").doesNotContain("::"));
    }

    @Test
    void uncaughtRuntimeException_mapsToExitError() {
        assertThat(CiMain.runGuarded(a -> {
            throw new IllegalStateException("boom");
        }, ARGS, l -> { })).isEqualTo(2);
    }

    @Test
    void normalResult_passedThrough() {
        assertThat(CiMain.runGuarded(a -> ExitCode.NO_BASELINE, ARGS, l -> { })).isEqualTo(3);
    }
}
