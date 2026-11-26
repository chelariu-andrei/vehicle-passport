package dev.qualitygate.shared.kernel;

/** One Check-run annotation. {@code level} is {@code failure} (gating) or {@code warning}. */
public record CheckAnnotation(String path, int startLine, int endLine, String level, String title, String message) {
}
