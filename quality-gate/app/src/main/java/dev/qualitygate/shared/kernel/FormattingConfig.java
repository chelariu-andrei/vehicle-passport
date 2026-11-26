package dev.qualitygate.shared.kernel;

/** google-java-format switch and style ({@code google} or {@code aosp}). */
public record FormattingConfig(boolean enabled, String style) {

    public static final String DEFAULT_STYLE = "aosp";

    public static final FormattingConfig OFF = new FormattingConfig(false, DEFAULT_STYLE);

    /** True for the AOSP style (4-space indent, 100 columns), false for the Google style. */
    public boolean aosp() {
        return "aosp".equals(style);
    }
}
