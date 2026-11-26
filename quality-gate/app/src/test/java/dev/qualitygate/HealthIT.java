package dev.qualitygate;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.analysis.application.port.out.MavenRunnerPort;
import io.agroal.api.AgroalDataSource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import java.sql.SQLException;
import org.junit.jupiter.api.Test;

@QuarkusTest
class HealthIT {

    @Inject
    AgroalDataSource dataSource;

    @Inject
    Instance<MavenRunnerPort> mavenRunner;

    @Test
    void readinessIsUp() {
        given().when().get("/q/health/ready").then().statusCode(200);
    }

    @Test
    void flywayAppliedSchema() throws SQLException {
        try (var c = dataSource.getConnection();
                var s = c.createStatement();
                var rs = s.executeQuery("select count(*) from finding")) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getLong(1)).isZero();
        }
    }

    @Test
    void noLocalMavenRunnerOutsideCiProfile() {
        assertThat(mavenRunner.isResolvable()).isFalse();
    }
}
