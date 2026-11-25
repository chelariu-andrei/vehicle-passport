package dev.qualitygate.shared.kernel;

public enum Severity {
    BLOCKER, CRITICAL, MAJOR, MINOR, INFO;

    /** True when this severity is the same as or more severe than {@code other}. */
    public boolean atLeast(Severity other) {
        return ordinal() <= other.ordinal();
    }
}
