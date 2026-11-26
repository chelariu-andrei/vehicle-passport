package dev.qualitygate.shared.kernel;

/** Tool switch plus config reference: "preset:name" or a repo-relative path. */
public record ToolConfig(boolean enabled, String ref) {}
