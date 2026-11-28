package dev.qualitygate.analysis.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RunnerImageTest {

    @Test
    void java17_usesRunner21() {
        assertThat(RunnerImage.tagFor(17, "1")).contains("qg-runner:21-1");
    }

    @Test
    void java21_usesRunner21() {
        assertThat(RunnerImage.tagFor(21, "1")).contains("qg-runner:21-1");
    }

    @Test
    void java22_usesRunner25() {
        assertThat(RunnerImage.tagFor(22, "1")).contains("qg-runner:25-1");
    }

    @Test
    void java25_usesRunner25() {
        assertThat(RunnerImage.tagFor(25, "7")).contains("qg-runner:25-7");
    }

    @Test
    void java26_hasNoImage() {
        assertThat(RunnerImage.tagFor(26, "1")).isEmpty();
    }

    @Test
    void java11_usesRunner21() {
        assertThat(RunnerImage.tagFor(11, "1")).contains("qg-runner:21-1");
    }

    @Test
    void belowJava8_hasNoImage() {
        assertThat(RunnerImage.tagFor(7, "1")).isEmpty();
    }
}
