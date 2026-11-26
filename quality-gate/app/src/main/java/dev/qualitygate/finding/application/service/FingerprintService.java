package dev.qualitygate.finding.application.service;

import dev.qualitygate.finding.application.port.in.FingerprintFindingsUseCase;
import dev.qualitygate.finding.domain.service.Fingerprinter;
import dev.qualitygate.shared.kernel.RawFinding;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;
import java.util.function.Function;

@ApplicationScoped
public class FingerprintService implements FingerprintFindingsUseCase {

    private final Fingerprinter fingerprinter = new Fingerprinter();

    @Override
    public List<String> fingerprints(List<RawFinding> findings, Function<String, List<String>> fileLines) {
        return fingerprinter.fingerprints(findings, fileLines);
    }
}
