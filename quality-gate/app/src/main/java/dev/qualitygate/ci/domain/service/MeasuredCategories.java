package dev.qualitygate.ci.domain.service;

import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.QualityConfig;
import java.util.EnumSet;
import java.util.Set;

/**
 * Categories that have an enabled analyzer under a config, so that the others score as "not measured". Mirrors the
 * category mapping of the analyzer adapters: Checkstyle reports CODE_STYLE; PMD and SpotBugs report CODE_STYLE, BUG
 * and SECURITY; ArchUnit reports ARCHITECTURE.
 */
public final class MeasuredCategories {

    private MeasuredCategories() {
    }

    public static Set<Category> of(QualityConfig cfg) {
        Set<Category> measured = EnumSet.noneOf(Category.class);
        if (cfg.checkstyle() != null && cfg.checkstyle().enabled()) {
            measured.add(Category.CODE_STYLE);
        }
        if ((cfg.pmd() != null && cfg.pmd().enabled()) || (cfg.spotbugs() != null && cfg.spotbugs().enabled())) {
            measured.add(Category.CODE_STYLE);
            measured.add(Category.BUG);
            measured.add(Category.SECURITY);
        }
        if (cfg.architecture()) {
            measured.add(Category.ARCHITECTURE);
        }
        return Set.copyOf(measured);
    }
}
