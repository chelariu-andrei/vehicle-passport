package dev.qualitygate.shared.config;

import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.flywaydb.core.Flyway;

/** SQLite creates the database file but not its directory: create it, then run the Flyway migrations. */
@Singleton
public class DatabaseInitializer {

    @Inject
    Instance<Flyway> flyway;

    /** Off under the {@code ci} profile, which has no datasource. */
    @ConfigProperty(name = "qg.database.enabled", defaultValue = "true")
    boolean enabled;

    @ConfigProperty(name = "qg.data-dir")
    String dataDir;

    void onStart(@Observes StartupEvent ev) {
        if (!enabled) {
            return;
        }
        try {
            Files.createDirectories(Path.of(dataDir));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create data directory " + dataDir, e);
        }
        flyway.get().migrate();
    }
}
