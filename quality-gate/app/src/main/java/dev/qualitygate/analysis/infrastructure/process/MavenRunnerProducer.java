package dev.qualitygate.analysis.infrastructure.process;

import dev.qualitygate.analysis.application.port.out.BinaryToolPort;
import dev.qualitygate.analysis.application.port.out.MavenRunnerPort;
import io.quarkus.arc.lookup.LookupIfProperty;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

/**
 * Provides the local-process Maven runner and binary-tool runner only when {@code qg.maven-runner=local} (set by the
 * {@code ci} profile, where the CLI already runs inside the runner container). Elsewhere no runner is resolvable, so
 * the App never runs PR code or pinned tools as a local process.
 */
@ApplicationScoped
public class MavenRunnerProducer {

    @Produces
    @Singleton
    @LookupIfProperty(name = "qg.maven-runner", stringValue = "local")
    MavenRunnerPort localProcessMavenRunner() {
        return new LocalProcessMavenRunner(System.getenv(), ProcessBuilder::start);
    }

    @Produces
    @Singleton
    @LookupIfProperty(name = "qg.maven-runner", stringValue = "local")
    BinaryToolPort localBinaryToolRunner() {
        return new BinaryToolRunner(System.getenv(), ProcessBuilder::start);
    }
}
