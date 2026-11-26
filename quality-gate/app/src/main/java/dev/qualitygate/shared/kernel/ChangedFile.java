package dev.qualitygate.shared.kernel;

/** A file changed by a PR. {@code patch} null means the whole file counts as changed. */
public record ChangedFile(String path, String previousPath, String patch) {
}
