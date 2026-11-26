package dev.qualitygate.ci.application.port.out;

import dev.qualitygate.shared.kernel.ConfigResult;
import java.nio.file.Path;

/** The config feature, as the CI gate sees it. */
public interface ConfigPort {

    /** Reads {@code .quality.yml} (and the files it references) from a checkout root. */
    ConfigResult load(Path checkoutRoot);
}
