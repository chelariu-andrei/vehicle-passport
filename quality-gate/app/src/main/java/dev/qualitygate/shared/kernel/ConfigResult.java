package dev.qualitygate.shared.kernel;

import java.util.List;

public sealed interface ConfigResult permits ConfigResult.Ok, ConfigResult.Invalid {

    record Ok(QualityConfig config) implements ConfigResult {}

    record Invalid(List<String> errors) implements ConfigResult {}
}
