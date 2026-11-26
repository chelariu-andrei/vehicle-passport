package dev.qualitygate.ci.application.port.in;

import dev.qualitygate.shared.kernel.GateResult;

public enum ExitCode {
    PASSED(0),
    FAILED(1),
    ERROR(2),
    NO_BASELINE(3),
    SKIPPED_FORK(4);

    private final int code;

    ExitCode(int code) {
        this.code = code;
    }

    public int code() {
        return code;
    }

    public static ExitCode of(GateResult result) {
        return switch (result) {
            case PASSED -> PASSED;
            case FAILED -> FAILED;
            case ERROR -> ERROR;
            case NO_BASELINE -> NO_BASELINE;
            case SKIPPED_FORK -> SKIPPED_FORK;
        };
    }
}
