package dev.qualitygate.analysis.application.port.out;

import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.RawFinding;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/**
 * An analyzer that compares the base tree with the head tree instead of reading a report of one tree (the OpenAPI
 * breaking-change check). It runs once per gate, only when a baseline exists, and its findings are all new: there is
 * nothing to fingerprint-match them against.
 */
public interface PairAnalyzerPort {

    /** "oasdiff". */
    String tool();

    /** Categories this analyzer reports; they count as measured only for a comparison that really ran. */
    Set<Category> categories();

    boolean enabled(QualityConfig cfg);

    /**
     * Compares the two checkouts. {@code cfg} is the effective (base) configuration, so a pull request cannot move
     * the thing that is compared. Throws when the tool cannot do its job (fail closed).
     *
     * @return the findings, plus the notes of what was skipped; {@code compared} is false when nothing was compared
     */
    PairResult compare(Path baseRoot, Path headRoot, QualityConfig cfg);

    record PairResult(List<RawFinding> findings, List<String> notes, boolean compared) {

        public PairResult {
            findings = List.copyOf(findings);
            notes = List.copyOf(notes);
        }

        public static PairResult skipped(String note) {
            return new PairResult(List.of(), List.of(note), false);
        }
    }
}
