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
        FormattingConfig formatting,
        ToolConfig dependencies,
        ContractConfig contracts,
        List<String> warnings,
        String rawYaml,
        String hash) {

    /** A config with every slice 2 analyzer off (formatting, dependencies, contracts). */
    public QualityConfig(int javaVersion, List<String> modules, Severity failOn, boolean allowForks,
                         ToolConfig checkstyle, ToolConfig pmd, SpotbugsConfig spotbugs, boolean architecture,
                         List<String> warnings, String rawYaml, String hash) {
        this(javaVersion, modules, failOn, allowForks, checkstyle, pmd, spotbugs, architecture,
                FormattingConfig.OFF, new ToolConfig(false, ""), ContractConfig.OFF, warnings, rawYaml, hash);
    }
}
