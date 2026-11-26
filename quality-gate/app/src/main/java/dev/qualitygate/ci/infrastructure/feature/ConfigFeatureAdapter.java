package dev.qualitygate.ci.infrastructure.feature;

import dev.qualitygate.ci.application.port.out.ConfigPort;
import dev.qualitygate.config.application.port.in.LoadConfigUseCase;
import dev.qualitygate.shared.kernel.ConfigResult;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.nio.file.Path;

/** ci to config: the only way the CI gate reads configuration. */
@ApplicationScoped
public class ConfigFeatureAdapter implements ConfigPort {

    private final LoadConfigUseCase config;

    @Inject
    public ConfigFeatureAdapter(LoadConfigUseCase config) {
        this.config = config;
    }

    @Override
    public ConfigResult load(Path checkoutRoot) {
        return config.load(checkoutRoot);
    }
}
