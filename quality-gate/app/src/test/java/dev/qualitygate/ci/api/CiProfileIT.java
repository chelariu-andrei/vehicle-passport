package dev.qualitygate.ci.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.quarkus.scheduler.Scheduler;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

@QuarkusTest
@TestProfile(CiProfileIT.CiProfile.class)
class CiProfileIT {

    public static class CiProfile implements QuarkusTestProfile {
        @Override
        public String getConfigProfile() {
            return "ci";
        }
    }

    @Inject
    Scheduler scheduler;

    @Test
    void noDatabaseFileCreated() throws IOException {
        try (Stream<Path> s = Files.walk(Path.of("."), 4)) {
            assertThat(s.filter(p -> p.getFileName().toString().endsWith(".db"))
                            .filter(p -> !p.toString().contains("target")))
                .isEmpty();
        }
    }

    @Test
    void noHttpPortBound() throws IOException {
        // 8787 is the production port; the test port is 0 only under %test, which the ci profile does not enable.
        try (var socket = new ServerSocket(8787, 1, java.net.InetAddress.getLoopbackAddress())) {
            assertThat(socket.isBound()).isTrue();
        }
    }

    @Test
    void schedulerNotRunning() {
        assertThat(scheduler.isRunning()).isFalse();
    }
}
