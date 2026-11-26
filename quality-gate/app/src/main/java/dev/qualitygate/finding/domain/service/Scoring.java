package dev.qualitygate.finding.domain.service;

import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.Scores;
import dev.qualitygate.shared.kernel.Severity;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

/** Category score = max(0, round(100 - 10 * penalty / KLOC)), KLOC minimum 1. Overall = mean of measured. */
public final class Scoring {

    public Scores score(java.util.List<Finding> all, double kloc, Set<Category> measured) {
        double k = Math.max(1.0, kloc);
        Map<Category, Double> penalty = new EnumMap<>(Category.class);
        for (Finding f : all) {
            Category c = f.raw().category();
            if (measured.contains(c)) {
                penalty.merge(c, weight(f.raw().severity()), Double::sum);
            }
        }
        Map<Category, Integer> byCategory = new EnumMap<>(Category.class);
        for (Category c : measured) {
            byCategory.put(c, (int) Math.max(0, Math.round(100 - 10 * penalty.getOrDefault(c, 0.0) / k)));
        }
        int overall = byCategory.isEmpty() ? 100
                : (int) Math.round(byCategory.values().stream().mapToInt(Integer::intValue).average().orElse(100));
        return new Scores(Map.copyOf(byCategory), overall, Set.copyOf(measured));
    }

    private static double weight(Severity s) {
        return switch (s) {
            case BLOCKER -> 10;
            case CRITICAL -> 5;
            case MAJOR -> 2;
            case MINOR -> 0.5;
            case INFO -> 0;
        };
    }
}
