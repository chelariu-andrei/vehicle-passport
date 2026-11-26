package dev.qualitygate.analysis.infrastructure.toolset;

import dev.qualitygate.analysis.application.port.out.ToolsetPort;
import dev.qualitygate.shared.kernel.Toolset;
import jakarta.enterprise.context.ApplicationScoped;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Properties;

/** Loads {@code toolset.properties} from the classpath once; it is the single place tool versions are pinned. */
@ApplicationScoped
public class ClasspathToolsetAdapter implements ToolsetPort {

    static final String RESOURCE = "toolset.properties";

    private final Toolset toolset = load();

    @Override
    public Toolset toolset() {
        return toolset;
    }

    static Toolset load() {
        try (InputStream in = ClasspathToolsetAdapter.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException(RESOURCE + " not found on the classpath");
            }
            Properties props = new Properties();
            props.load(in);
            return Toolset.fromProperties(props);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
