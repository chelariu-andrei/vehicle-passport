package dev.qualitygate.shared.kernel;

import java.util.List;

public record QualityConfig(
        int javaVersion,
        List<String> modules,
        Severity failOn,
        boolean allowForks,
        ToolConfig checkstyle,
        ToolConfig pmd,
        SpotbugsConfig spotbugs,
        boolean architecture,
        List<String> warnings,
        String rawYaml,
        String hash) {}
