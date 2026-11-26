package dev.qualitygate.config.domain.model;

import dev.qualitygate.shared.kernel.Severity;
import java.util.List;

/** Raw values from .quality.yml; null means "not set, use the default". */
public record ParsedConfig(
        Integer javaVersion,
        List<String> modules,
        Severity failOn,
        Boolean allowForks,
        Boolean checkstyleEnabled,
        String checkstyleConfig,
        Boolean pmdEnabled,
        String pmdRulesets,
        Boolean spotbugsEnabled,
        Boolean findsecbugs,
        String spotbugsThreshold,
        Boolean architectureEnabled,
        Boolean formattingEnabled,
        String formattingStyle,
        Boolean dependenciesEnabled,
        Boolean contractsEnabled,
        String contractsOpenapi,
        List<String> warnings) {

    public static ParsedConfig empty() {
        return new ParsedConfig(null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, List.of());
    }
}
