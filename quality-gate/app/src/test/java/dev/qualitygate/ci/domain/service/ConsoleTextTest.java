package dev.qualitygate.ci.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ConsoleTextTest {

    @Test
    void workflowCommandCannotBeForged() {
        String out = ConsoleText.sanitize("x\n::set-output name=a::b");

        assertThat(out).doesNotContain("\n").doesNotContain("::").contains("set-output name=a");
    }

    @Test
    void controlCharsAndPercentEscaped() {
        String out = ConsoleText.sanitize("a\r\nb\u0000c%0A::stop-commands::t");

        assertThat(out).doesNotContain("\r").doesNotContain("\n").doesNotContain("\u0000")
                .doesNotContain("%0A").doesNotContain("::");
        assertThat(out).contains("%250A");
    }

    @Test
    void leadingDoubleColonAfterSpaces_neutralised() {
        assertThat(ConsoleText.sanitize("   ::error::x")).doesNotContain("::");
    }

    @Test
    void nullAndLongInput() {
        assertThat(ConsoleText.sanitize(null)).isEmpty();
        assertThat(ConsoleText.sanitize("a".repeat(10_000))).hasSizeLessThanOrEqualTo(ConsoleText.MAX_LENGTH + 20);
    }
}
