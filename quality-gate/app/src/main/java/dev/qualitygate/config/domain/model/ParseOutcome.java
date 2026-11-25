package dev.qualitygate.config.domain.model;

import java.util.List;

public record ParseOutcome(ParsedConfig config, List<String> errors) {

    public static ParseOutcome ok(ParsedConfig config) {
        return new ParseOutcome(config, List.of());
    }

    public static ParseOutcome invalid(List<String> errors) {
        return new ParseOutcome(null, errors);
    }
}
