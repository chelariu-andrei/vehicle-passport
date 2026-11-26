package dev.qualitygate.analysis.infrastructure.feature;

import dev.qualitygate.analysis.application.port.out.FingerprintPort;
import dev.qualitygate.finding.application.port.in.FingerprintFindingsUseCase;
import dev.qualitygate.shared.kernel.RawFinding;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.List;
import java.util.function.Function;

/** analysis to finding: the only way the analysis feature reaches fingerprinting. */
@ApplicationScoped
public class FindingFeatureAdapter implements FingerprintPort {

    private final FingerprintFindingsUseCase fingerprints;

    @Inject
    public FindingFeatureAdapter(FingerprintFindingsUseCase fingerprints) {
        this.fingerprints = fingerprints;
    }

    @Override
    public List<String> fingerprints(List<RawFinding> findings, Function<String, List<String>> fileLines) {
        return fingerprints.fingerprints(findings, fileLines);
    }
}
