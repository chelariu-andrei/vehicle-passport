package dev.qualitygate.shared.kernel;

import java.util.List;

/**
 * A rendered Check run: {@code summary} is markdown, {@code conclusion} a GitHub conclusion
 * (success, failure, neutral), {@code annotations} at most 500, most important first.
 */
public record CheckRendering(String title, String summary, String conclusion, List<CheckAnnotation> annotations) {

    public CheckRendering {
        annotations = List.copyOf(annotations);
    }
}
