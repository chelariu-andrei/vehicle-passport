package dev.qualitygate.ci.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.qualitygate.analysis.application.port.out.MavenRunnerPort;
import dev.qualitygate.analysis.infrastructure.process.LocalProcessMavenRunner;
import dev.qualitygate.ci.application.port.in.RunCiGateUseCase;
import dev.qualitygate.ci.application.service.CiGateService;
import io.quarkus.scheduler.Scheduler;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import java.io.IOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;

@QuarkusTest
@TestProfile(CiProfileIT.CiProfile.class)
class CiProfileIT {

    private static final String DATA_DIR = "target/ci-it-data";

    /** A free port, reserved by asking the OS and releasing it; if Quarkus bound it, a connect would succeed. */
    private static final int HTTP_PORT = freePort();

    public static class CiProfile implements QuarkusTestProfile {
        @Override
        public String getConfigProfile() {
            return "ci";
        }

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "qg.data-dir", DATA_DIR,
                    "quarkus.http.port", String.valueOf(HTTP_PORT),
                    "quarkus.http.test-port", String.valueOf(HTTP_PORT));
        }
    }

    @Inject
    Scheduler scheduler;

    @Inject
    Instance<MavenRunnerPort> mavenRunner;

    @Inject
    Instance<RunCiGateUseCase> ciGate;

    private static int freePort() {
        try (var s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return s.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void ciConfigDisablesHttpDatabaseAndScheduler() {
        var config = ConfigProvider.getConfig();
        assertThat(config.getValue("quarkus.http.host-enabled", String.class)).isEqualTo("false");
        assertThat(config.getValue("quarkus.scheduler.enabled", String.class)).isEqualTo("false");
        assertThat(config.getValue("quarkus.datasource.active", String.class)).isEqualTo("false");
        assertThat(config.getValue("quarkus.hibernate-orm.active", String.class)).isEqualTo("false");
        assertThat(config.getValue("quarkus.flyway.active", String.class)).isEqualTo("false");
        assertThat(config.getValue("qg.database.enabled", String.class)).isEqualTo("false");
    }

    @Test
    void databaseInitializerCreatedNeitherDataDirNorSqliteFile() {
        // DatabaseInitializer creates the data directory and Flyway creates the db file; neither may exist in ci.
        var dir = Path.of(ConfigProvider.getConfig().getValue("qg.data-dir", String.class));
        assertThat(dir).isEqualTo(Path.of(DATA_DIR));
        assertThat(Files.exists(dir)).isFalse();
        assertThat(Files.exists(dir.resolve("quality-gate.db"))).isFalse();
    }

    @Test
    void noHttpServerListening() {
        assertThatThrownBy(() -> {
                    try (var socket = new Socket()) {
                        socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), HTTP_PORT), 1000);
                    }
                })
            .isInstanceOf(ConnectException.class);
    }

    @Test
    void schedulerNotRunning() {
        assertThat(scheduler.isRunning()).isFalse();
    }

    @Test
    void localMavenRunnerAndCiGateResolve() {
        assertThat(mavenRunner.isResolvable()).isTrue();
        assertThat(mavenRunner.get()).isInstanceOf(LocalProcessMavenRunner.class);
        assertThat(ciGate.isResolvable()).isTrue();
        assertThat(ciGate.get()).isInstanceOf(CiGateService.class);
    }
}
