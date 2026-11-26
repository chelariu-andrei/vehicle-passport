package dev.qualitygate.analysis.infrastructure.process;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * The environment every child process of the analysis sees: {@code PATH}, {@code JAVA_HOME}, {@code MAVEN_*},
 * {@code HOME} and {@code LANG}, nothing else (no GITHUB_*, ACTIONS_*, RUNNER_*, tokens). Key matching is
 * case-sensitive on POSIX and case-insensitive on Windows. A missing {@code LANG} defaults to {@code C.UTF-8}.
 */
final class ProcessEnv {

    private static final String DEFAULT_LANG = "C.UTF-8";

    private ProcessEnv() {
    }

    static Map<String, String> whitelisted(Map<String, String> parentEnv) {
        boolean windows = isWindows();
        Map<String, String> env = windows ? new TreeMap<>(String.CASE_INSENSITIVE_ORDER) : new LinkedHashMap<>();
        parentEnv.forEach((k, v) -> {
            if (k.equals("PATH") || k.equals("JAVA_HOME") || k.startsWith("MAVEN_") || k.equals("HOME")
                    || k.equals("LANG") || (windows && isWhitelistedIgnoreCase(k))) {
                env.putIfAbsent(k, v);
            }
        });
        env.putIfAbsent("LANG", DEFAULT_LANG);
        return env;
    }

    static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private static boolean isWhitelistedIgnoreCase(String k) {
        String n = k.toUpperCase(Locale.ROOT);
        return n.equals("PATH") || n.equals("JAVA_HOME") || n.startsWith("MAVEN_") || n.equals("HOME")
                || n.equals("LANG");
    }
}
