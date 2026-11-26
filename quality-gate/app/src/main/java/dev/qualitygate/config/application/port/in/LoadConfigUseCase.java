package dev.qualitygate.config.application.port.in;

import dev.qualitygate.shared.kernel.ConfigResult;
import java.nio.file.Path;

public interface LoadConfigUseCase {

    /** Reads .quality.yml from the checkout root, applying defaults and module detection. */
    ConfigResult load(Path checkoutRoot);
}
