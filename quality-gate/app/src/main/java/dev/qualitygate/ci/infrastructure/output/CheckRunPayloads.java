package dev.qualitygate.ci.infrastructure.output;

import dev.qualitygate.shared.kernel.CheckAnnotation;
import dev.qualitygate.shared.kernel.CheckRendering;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The request bodies the workflow's publish step sends to the Checks API: {@code create.json} (POST), then one
 * {@code update-<n>.json} (PATCH) per 50 annotations, then {@code final.json} (PATCH with the conclusion). Updates
 * repeat title and summary because GitHub requires them whenever annotations are sent.
 */
public final class CheckRunPayloads {

    public static final String CHECK_NAME = "Quality Gate (CI)";
    public static final int BATCH = 50;

    private CheckRunPayloads() {
    }

    public static Map<String, Map<String, Object>> payloads(CheckRendering r, String headSha) {
        Map<String, Map<String, Object>> files = new LinkedHashMap<>();
        Map<String, Object> create = new LinkedHashMap<>();
        create.put("name", CHECK_NAME);
        create.put("head_sha", headSha);
        create.put("status", "in_progress");
        Map<String, Object> createOut = new LinkedHashMap<>();
        createOut.put("title", r.title());
        createOut.put("summary", "Quality Gate (CI) is running.");
        create.put("output", createOut);
        files.put("create.json", create);

        List<CheckAnnotation> all = r.annotations();
        int n = 1;
        for (int from = 0; from < all.size(); from += BATCH) {
            List<Object> batch = new ArrayList<>();
            for (CheckAnnotation a : all.subList(from, Math.min(all.size(), from + BATCH))) {
                batch.add(annotation(a));
            }
            Map<String, Object> output = output(r);
            output.put("annotations", batch);
            Map<String, Object> update = new LinkedHashMap<>();
            update.put("output", output);
            files.put("update-" + n++ + ".json", update);
        }

        Map<String, Object> fin = new LinkedHashMap<>();
        fin.put("status", "completed");
        fin.put("conclusion", r.conclusion());
        fin.put("output", output(r));
        files.put("final.json", fin);
        return files;
    }

    private static Map<String, Object> output(CheckRendering r) {
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("title", r.title());
        output.put("summary", r.summary());
        return output;
    }

    private static Map<String, Object> annotation(CheckAnnotation a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("path", a.path());
        m.put("start_line", a.startLine());
        m.put("end_line", a.endLine());
        m.put("annotation_level", a.level());
        m.put("title", a.title());
        m.put("message", a.message());
        return m;
    }
}
