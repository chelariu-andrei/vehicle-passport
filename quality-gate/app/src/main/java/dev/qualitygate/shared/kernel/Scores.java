package dev.qualitygate.shared.kernel;

import java.util.Map;
import java.util.Set;

/** Scores of measured categories only; unmeasured categories are absent from {@code byCategory}. */
public record Scores(Map<Category, Integer> byCategory, int overall, Set<Category> measured) {
}
