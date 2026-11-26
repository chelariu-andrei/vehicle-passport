package dev.qualitygate.ci.application.port.in;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class CiArgsTest {

    @Test
    void configFromDefaultsToBaseThenHead() {
        var withBase = CiArgs.parse(new String[] {
            "--head", "h", "--base", "b", "--out", "o", "--mode", "pull_request", "--diff", "d.diff"});
        assertThat(withBase.configFrom()).isEqualTo(Path.of("b"));
        assertThat(withBase.mode()).isEqualTo(CiArgs.Mode.PULL_REQUEST);
        assertThat(withBase.diff()).contains(Path.of("d.diff"));

        var headOnly = CiArgs.parse(new String[] {"--head", "h", "--out", "o", "--mode", "push"});
        assertThat(headOnly.configFrom()).isEqualTo(Path.of("h"));
        assertThat(headOnly.base()).isEmpty();

        var explicit = CiArgs.parse(new String[] {
            "--head", "h", "--base", "b", "--config-from", "c", "--out", "o", "--mode", "pull_request",
            "--diff", "d", "--fork", "--bootstrap", "--github-annotations", "--head-sha", "H", "--base-sha", "B"});
        assertThat(explicit.configFrom()).isEqualTo(Path.of("c"));
        assertThat(explicit.fork() && explicit.bootstrap() && explicit.githubAnnotations()).isTrue();
        assertThat(explicit.headSha()).isEqualTo("H");
        assertThat(explicit.baseSha()).isEqualTo("B");
    }

    @Test
    void pullRequestWithoutBase_rejected() {
        assertThatThrownBy(() -> CiArgs.parse(new String[] {
                "--head", "h", "--out", "o", "--mode", "pull_request", "--diff", "d"}))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("--base");
    }

    @Test
    void pullRequestWithoutDiff_rejected() {
        assertThatThrownBy(() -> CiArgs.parse(new String[] {
                "--head", "h", "--base", "b", "--out", "o", "--mode", "pull_request"}))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("--diff");
    }

    @Test
    void unknownFlag_rejected() {
        assertThatThrownBy(() -> CiArgs.parse(new String[] {"--head", "h", "--out", "o", "--nope"}))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("--nope");
    }

    @Test
    void pushModeNeedsOnlyHeadAndOut() {
        var a = CiArgs.parse(new String[] {"--head", "h", "--out", "o", "--mode", "push"});
        assertThat(a.mode()).isEqualTo(CiArgs.Mode.PUSH);
        assertThatThrownBy(() -> CiArgs.parse(new String[] {"--out", "o", "--mode", "push"}))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CiArgs.parse(new String[] {"--head", "h", "--mode", "push"}))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void missingMode_rejected() {
        assertThatThrownBy(() -> CiArgs.parse(new String[] {"--head", "h", "--out", "o"}))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("--mode");
    }

    @Test
    void badModeValue_rejected() {
        assertThatThrownBy(() -> CiArgs.parse(new String[] {"--head", "h", "--out", "o", "--mode", "pull-request"}))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("--mode");
    }

    @Test
    void duplicateFlag_rejected() {
        assertThatThrownBy(() -> CiArgs.parse(new String[] {
                "--head", "h", "--head", "h2", "--out", "o", "--mode", "push"}))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Duplicate argument --head");
        assertThatThrownBy(() -> CiArgs.parse(new String[] {
                "--head", "h", "--out", "o", "--mode", "push", "--fork", "--fork"}))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Duplicate argument --fork");
    }

    @Test
    void flagFollowedByFlag_missingValue() {
        assertThatThrownBy(() -> CiArgs.parse(new String[] {"--head", "--out", "o", "--mode", "push"}))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Missing value for --head");
    }

    @Test
    void missingValueAtEnd_rejected() {
        assertThatThrownBy(() -> CiArgs.parse(new String[] {"--head", "h", "--out", "o", "--mode"}))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Missing value for --mode");
        assertThatThrownBy(() -> CiArgs.parse(new String[] {"--head", "", "--out", "o", "--mode", "push"}))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("--head");
    }
}
