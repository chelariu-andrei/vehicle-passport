package dev.qualitygate.config.application.port.out;

import dev.qualitygate.config.domain.model.ParseOutcome;

public interface ConfigParserPort {

    ParseOutcome parse(String yaml);
}
