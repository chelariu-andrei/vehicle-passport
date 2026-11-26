package dev.qualitygate.finding.domain.service;

import dev.qualitygate.shared.kernel.RawFinding;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Content-based fingerprints: sha256(tool|rule|file|normalized content|occurrenceIndex).
 * No line numbers, so findings survive unrelated line shifts.
 */
public final class Fingerprinter {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    /** Returns fingerprints in the order of {@code findings}. */
    public List<String> fingerprints(List<RawFinding> findings, Function<String, List<String>> fileLines) {
        int n = findings.size();
        String[] content = new String[n];
        Map<String, List<String>> cache = new HashMap<>();
        for (int i = 0; i < n; i++) {
            content[i] = contentOf(findings.get(i), cache, fileLines);
        }

        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            order.add(i);
        }
        order.sort(Comparator.comparingInt((Integer i) -> {
            Integer line = findings.get(i).line();
            return line == null ? 0 : line;
        }).thenComparingInt(i -> i));

        String[] result = new String[n];
        Map<String, Integer> seen = new HashMap<>();
        for (int i : order) {
            RawFinding f = findings.get(i);
            String key = String.join("|", nz(f.tool()), nz(f.rule()), nz(f.file()), content[i]);
            int occurrence = seen.merge(key, 1, Integer::sum) - 1;
            result[i] = sha256(key + "|" + occurrence);
        }
        return List.of(result);
    }

    private static String contentOf(RawFinding f, Map<String, List<String>> cache,
                                    Function<String, List<String>> fileLines) {
        if (f.file() == null) {
            return normalize(nz(f.message()));
        }
        List<String> lines = cache.computeIfAbsent(f.file(), fileLines);
        if (lines == null || f.line() == null) {
            return normalize(nz(f.message()));
        }
        int start = Math.max(1, f.line());
        if (start > lines.size()) {
            return normalize(nz(f.message()));
        }
        int end = Math.min(lines.size(), f.endLine() == null ? start : Math.max(start, f.endLine()));
        StringBuilder sb = new StringBuilder();
        for (int l = start; l <= end; l++) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(normalize(lines.get(l - 1)));
        }
        return sb.toString();
    }

    private static String normalize(String s) {
        return WHITESPACE.matcher(s.replace("\r", "").trim()).replaceAll(" ");
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static String sha256(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
