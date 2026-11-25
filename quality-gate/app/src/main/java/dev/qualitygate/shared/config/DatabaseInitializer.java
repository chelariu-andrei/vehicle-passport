package dev.qualitygate.shared.config;

import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.event.Observes;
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
    Flyway flyway;

    @ConfigProperty(name = "qg.data-dir")
    String dataDir;

    void onStart(@Observes StartupEvent ev) {
        try {
            Files.createDirectories(Path.of(dataDir));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create data directory " + dataDir, e);
        }
        flyway.migrate();
    }
}
