package dev.qualitygate.report.domain.service;

import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateSummary;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.SafeText;
import dev.qualitygate.shared.kernel.Severity;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SARIF 2.1.0 of NEW and EXISTING findings (parent spec 9.3). Pure: builds a map/list tree, the caller serializes
 * it with a JSON library, so PR-controlled text is never concatenated into JSON.
 */
public class SarifExporter {

    static final String SCHEMA = "https://json.schemastore.org/sarif-2.1.0.json";
    static final String FINGERPRINT_KEY = "qualityGate/v1";

    public Map<String, Object> export(List<Finding> findings, GateSummary summary) {
        Map<String, Integer> ruleIndex = new LinkedHashMap<>();
        List<Object> rules = new ArrayList<>();
        List<Object> results = new ArrayList<>();
        for (Finding f : findings) {
            RawFinding raw = f.raw();
            String id = raw.tool() + "/" + raw.rule();
            Integer idx = ruleIndex.get(id);
            if (idx == null) {
                idx = rules.size();
                ruleIndex.put(id, idx);
                rules.add(rule(id, raw));
            }
            results.add(result(f, id, idx));
        }
        Map<String, Object> driver = new LinkedHashMap<>();
        driver.put("name", "Quality Gate");
        driver.put("rules", rules);
        Map<String, Object> run = new LinkedHashMap<>();
        run.put("tool", obj("driver", driver));
        run.put("originalUriBaseIds", obj("%SRCROOT%", obj("description", obj("text", "Repository root"))));
        run.put("results", results);
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("gate", summary.gate().name());
        props.put("headSha", summary.headSha());
        run.put("properties", props);
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("$schema", SCHEMA);
        root.put("version", "2.1.0");
        root.put("runs", List.of(run));
        return root;
    }

    private static Map<String, Object> rule(String id, RawFinding raw) {
        Map<String, Object> rule = new LinkedHashMap<>();
        rule.put("id", id);
        rule.put("name", raw.rule());
        if (raw.ruleUrl() != null && !raw.ruleUrl().isBlank()) {
            rule.put("helpUri", raw.ruleUrl());
        }
        rule.put("defaultConfiguration", obj("level", level(raw.severity())));
        return rule;
    }

    private static Map<String, Object> result(Finding f, String ruleId, int ruleIndex) {
        RawFinding raw = f.raw();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ruleId", ruleId);
        r.put("ruleIndex", ruleIndex);
        r.put("level", level(raw.severity()));
        r.put("message", obj("text", raw.message() == null ? "" : SafeText.scrub(raw.message())));
        if (SafeText.isRepoRelativePath(raw.file())) {
            Map<String, Object> physical = new LinkedHashMap<>();
            physical.put("artifactLocation", obj("uri", encodeUri(raw.file()), "uriBaseId", "%SRCROOT%"));
            if (raw.line() != null && raw.line() >= 1) {
                Map<String, Object> region = new LinkedHashMap<>();
                region.put("startLine", raw.line());
                if (raw.endLine() != null && raw.endLine() >= raw.line()) {
                    region.put("endLine", raw.endLine());
                }
                physical.put("region", region);
            }
            r.put("locations", List.of(obj("physicalLocation", physical)));
        }
        r.put("partialFingerprints", obj(FINGERPRINT_KEY, f.fingerprint()));
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("status", f.status().name());
        props.put("category", raw.category().name());
        props.put("severity", raw.severity().name());
        props.put("gating", f.gating());
        r.put("properties", props);
        return r;
    }

    /** Insertion-ordered map of alternating key/value arguments: deterministic JSON. */
    static Map<String, Object> obj(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    /** RFC 3986 percent-encoding of a repo-relative path: unreserved characters and / stay, the rest is UTF-8. */
    static String encodeUri(String path) {
        StringBuilder sb = new StringBuilder();
        for (byte b : SafeText.scrub(path).replace('\\', '/').getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xFF;
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '.' || c == '_' || c == '~' || c == '/') {
                sb.append((char) c);
            } else {
                sb.append('%').append(Character.toUpperCase(Character.forDigit(c >> 4, 16)))
                        .append(Character.toUpperCase(Character.forDigit(c & 0xF, 16)));
            }
        }
        return sb.toString();
    }

    private static String level(Severity s) {
        return switch (s) {
            case BLOCKER, CRITICAL -> "error";
            case MAJOR -> "warning";
            case MINOR, INFO -> "note";
        };
    }
}
