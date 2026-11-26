package dev.qualitygate.report.domain.service;

import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateSummary;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.Severity;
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
        run.put("tool", Map.of("driver", driver));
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
        rule.put("defaultConfiguration", Map.of("level", level(raw.severity())));
        return rule;
    }

    private static Map<String, Object> result(Finding f, String ruleId, int ruleIndex) {
        RawFinding raw = f.raw();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ruleId", ruleId);
        r.put("ruleIndex", ruleIndex);
        r.put("level", level(raw.severity()));
        r.put("message", Map.of("text", raw.message() == null ? "" : raw.message()));
        if (raw.file() != null) {
            Map<String, Object> physical = new LinkedHashMap<>();
            physical.put("artifactLocation", Map.of("uri", raw.file(), "uriBaseId", "%SRCROOT%"));
            if (raw.line() != null && raw.line() >= 1) {
                Map<String, Object> region = new LinkedHashMap<>();
                region.put("startLine", raw.line());
                if (raw.endLine() != null && raw.endLine() >= raw.line()) {
                    region.put("endLine", raw.endLine());
                }
                physical.put("region", region);
            }
            r.put("locations", List.of(Map.of("physicalLocation", physical)));
        }
        r.put("partialFingerprints", Map.of(FINGERPRINT_KEY, f.fingerprint()));
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("status", f.status().name());
        props.put("category", raw.category().name());
        props.put("severity", raw.severity().name());
        props.put("gating", f.gating());
        r.put("properties", props);
        return r;
    }

    private static String level(Severity s) {
        return switch (s) {
            case BLOCKER, CRITICAL -> "error";
            case MAJOR -> "warning";
            case MINOR, INFO -> "note";
        };
    }
}
