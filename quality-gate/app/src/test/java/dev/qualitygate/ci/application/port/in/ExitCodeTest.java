package dev.qualitygate.ci.application.port.in;

import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.shared.kernel.GateResult;
import org.junit.jupiter.api.Test;

class ExitCodeTest {

    @Test
    void mapping() {
        assertThat(ExitCode.of(GateResult.PASSED).code()).isEqualTo(0);
        assertThat(ExitCode.of(GateResult.FAILED).code()).isEqualTo(1);
        assertThat(ExitCode.of(GateResult.ERROR).code()).isEqualTo(2);
        assertThat(ExitCode.of(GateResult.NO_BASELINE).code()).isEqualTo(3);
        assertThat(ExitCode.of(GateResult.SKIPPED_FORK).code()).isEqualTo(4);
        assertThat(ExitCode.PASSED.code()).isZero();
    }
}
