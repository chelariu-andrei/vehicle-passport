package dev.qualitygate.shared.kernel;

import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

/**
 * Pinned analysis tool versions (toolset.properties). {@code version} names the whole set and is part of the runner
 * image tag; {@code versions} maps keys such as {@code checkstyle.plugin} to exact versions.
 */
public record Toolset(String version, Map<String, String> versions) {

    public static final String VERSION_KEY = "toolset.version";

    public Toolset {
        versions = Map.copyOf(versions);
    }

    public static Toolset fromProperties(Properties props) {
        String version = props.getProperty(VERSION_KEY);
        if (version == null || version.isBlank()) {
            throw new IllegalArgumentException("missing " + VERSION_KEY);
        }
        Map<String, String> versions = new TreeMap<>();
        for (String key : props.stringPropertyNames()) {
            if (!VERSION_KEY.equals(key)) {
                versions.put(key, props.getProperty(key).trim());
            }
        }
        return new Toolset(version.trim(), versions);
    }

    /** Exact version for {@code key}; fails loudly when the pin is missing. */
    public String get(String key) {
        String v = versions.get(key);
        if (v == null || v.isBlank()) {
            throw new IllegalStateException("toolset.properties has no pin for " + key);
        }
        return v;
    }

    /** Runner image tag for a Java version, e.g. {@code qg-runner:25-1}. */
    public String imageTag(int javaVersion) {
        return "qg-runner:" + javaVersion + "-" + version;
    }
}
