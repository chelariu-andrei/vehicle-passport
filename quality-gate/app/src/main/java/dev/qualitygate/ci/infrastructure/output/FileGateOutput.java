package dev.qualitygate.ci.infrastructure.output;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import dev.qualitygate.ci.application.port.in.CiArgs;
import dev.qualitygate.ci.application.port.out.GateOutputPort;
import dev.qualitygate.ci.application.port.out.ReportRenderPort;
import dev.qualitygate.ci.domain.model.CiGateReport;
import dev.qualitygate.shared.kernel.CheckRendering;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateSummary;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.Scores;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Writes the CI outputs under {@code --out}: {@code report.json}, {@code report.sarif}, {@code summary.md},
 * {@code logs/} and the Check-run payloads in {@code check/}. File names are fixed; nothing from the PR is ever used
 * as a path, so no output can be redirected outside {@code --out}. JSON is produced by Jackson from maps, never by
 * string concatenation. When {@code --github-annotations} is set, the only stdout output is the capped, escaped
 * workflow-command lines.
 */
@ApplicationScoped
public class FileGateOutput implements GateOutputPort {

    static final String FOOTER = "Full report: artifact quality-gate-report";
    static final String BOOTSTRAP_NOTE = "bootstrap: analyzer built from PR head";

    private final ReportRenderPort render;
    private final PrintStream stdout;
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    @Inject
    public FileGateOutput(ReportRenderPort render) {
        this(render, System.out);
    }

    FileGateOutput(ReportRenderPort render, PrintStream stdout) {
        this.render = render;
        this.stdout = stdout;
    }

    @Override
    public void write(CiGateReport report, CiArgs args) {
        GateSummary summary = report.summary();
        String footer = report.bootstrap() ? FOOTER + "\n\n" + BOOTSTRAP_NOTE : FOOTER;
        CheckRendering check = render.renderCheck(summary, report.findings(), report.fixed(),
                report.configChangedInPr(), report.errors(), footer);

        Path out = args.out().toAbsolutePath().normalize();
        try {
            Files.createDirectories(out);
            Path logs = Files.createDirectories(out.resolve("logs"));
            Path checkDir = Files.createDirectories(out.resolve("check"));

            writeText(out.resolve("summary.md"), check.summary());
            writeJson(out.resolve("report.json"), reportJson(report));
            writeJson(out.resolve("report.sarif"), render.sarif(report.findings(), summary));
            if (!report.errors().isEmpty()) {
                writeText(logs.resolve("errors.txt"), String.join("\n", report.errors()) + "\n");
            }
            String headSha = args.headSha().isBlank() ? summary.headSha() : args.headSha();
            for (Map.Entry<String, Map<String, Object>> e : CheckRunPayloads.payloads(check, headSha).entrySet()) {
                writeJson(checkDir.resolve(e.getKey()), e.getValue());
            }
        } catch (IOException e) {
            throw new UncheckedIOException("cannot write the CI outputs to " + out, e);
        }

        if (args.githubAnnotations()) {
            WorkflowCommands.annotations(report.findings(), true).forEach(stdout::println);
            stdout.flush();
        }
    }

    private void writeJson(Path target, Object value) throws IOException {
        writeText(target, json.writeValueAsString(value) + "\n");
    }

    /** Temp file in the same directory, then move: a reader never sees a half-written file. */
    private static void writeText(Path target, String content) throws IOException {
        Path tmp = Files.createTempFile(target.getParent(), ".tmp-", ".part");
        try {
            Files.writeString(tmp, content, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static Map<String, Object> reportJson(CiGateReport report) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("toolsetVersion", report.toolsetVersion());
        root.put("summary", summaryJson(report.summary()));
        root.put("configChangedInPr", report.configChangedInPr());
        root.put("bootstrap", report.bootstrap());
        root.put("testFailures", report.testFailures());
        root.put("errors", report.errors());
        root.put("findings", findings(report.findings()));
        root.put("fixed", findings(report.fixed()));
        return root;
    }

    private static Map<String, Object> summaryJson(GateSummary s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("gate", s.gate().name());
        m.put("headSha", s.headSha());
        m.put("baseSha", s.baseSha());
        m.put("baseNote", s.baseNote());
        Scores scores = s.scores();
        if (scores != null) {
            Map<String, Object> sc = new LinkedHashMap<>();
            sc.put("overall", scores.overall());
            Map<String, Object> byCat = new LinkedHashMap<>();
            scores.byCategory().entrySet().stream().sorted(Map.Entry.comparingByKey())
                    .forEach(e -> byCat.put(e.getKey().name(), e.getValue()));
            sc.put("byCategory", byCat);
            sc.put("measured", scores.measured().stream().map(Enum::name).sorted().toList());
            m.put("scores", sc);
        }
        return m;
    }

    private static List<Object> findings(List<Finding> findings) {
        List<Object> list = new ArrayList<>();
        for (Finding f : findings) {
            RawFinding raw = f.raw();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("fingerprint", f.fingerprint());
            m.put("status", f.status().name());
            m.put("inDiff", f.inDiff());
            m.put("gating", f.gating());
            m.put("tool", raw.tool());
            m.put("rule", raw.rule());
            m.put("ruleUrl", raw.ruleUrl());
            m.put("category", raw.category().name());
            m.put("severity", raw.severity().name());
            m.put("file", raw.file());
            m.put("line", raw.line());
            m.put("endLine", raw.endLine());
            m.put("message", raw.message());
            m.put("snippet", f.snippet());
            m.put("snippetStartLine", f.snippetStartLine());
            m.put("autoFixable", f.autoFixable());
            m.put("remediation", f.remediation());
            m.put("evidence", raw.rawEntry());
            list.add(m);
        }
        return list;
    }
}
