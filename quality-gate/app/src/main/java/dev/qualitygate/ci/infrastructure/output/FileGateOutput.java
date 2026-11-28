package dev.qualitygate.ci.infrastructure.output;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;
import dev.qualitygate.ci.application.port.in.CiArgs;
import dev.qualitygate.ci.application.port.out.GateOutputPort;
import dev.qualitygate.ci.application.port.out.ReportRenderPort;
import dev.qualitygate.ci.domain.model.CiGateReport;
import dev.qualitygate.shared.kernel.CheckRendering;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.GateSummary;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.SafeText;
import dev.qualitygate.shared.kernel.Scores;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.LinkOption;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.TreeMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Writes the CI outputs under {@code --out}: {@code report.json}, {@code report.sarif}, {@code summary.md},
 * {@code logs/} and the Check-run payloads in {@code check/}. File names are fixed; nothing from the PR is ever used
 * as a path, so no output can be redirected outside {@code --out}. JSON is produced by Jackson from maps, never by
 * string concatenation, with unpaired surrogates scrubbed and a fixed {@code \n} line separator so the bytes are
 * deterministic. When {@code --github-annotations} is set, the only stdout output is the capped, escaped
 * workflow-command lines.
 *
 * <p><b>Check-set protocol</b> (relied on by the workflow's post-check-run step): the previous {@code check/}
 * directory, {@code logs/errors.txt} and stale {@code check.tmp-*} directories are deleted first (symlinks are
 * removed, never followed). The whole set ({@code create.json}, {@code update-<n>.json}, {@code final.json}) is then
 * built in a fresh {@code check.tmp-<random>/} directory inside {@code --out} and renamed to {@code check/} in one
 * step. So {@code check/final.json} exists if and only if the set is complete and belongs to this run; on any
 * failure the temp directory is removed and no {@code check/} directory is left.
 */
@ApplicationScoped
public class FileGateOutput implements GateOutputPort {

    static final String FOOTER = "Full report: artifact quality-gate-report";
    static final String BOOTSTRAP_NOTE = "bootstrap: analyzer built from PR head";
    private static final int MAX_LOG_ERRORS = 1000;
    private static final int MAX_LOG_ERROR_LENGTH = 4000;

    private final ReportRenderPort render;
    private final PrintStream stdout;
    private final Runnable beforeCheckCommit;
    private final ObjectWriter json;

    @Inject
    public FileGateOutput(ReportRenderPort render) {
        this(render, System.out);
    }

    FileGateOutput(ReportRenderPort render, PrintStream stdout) {
        this(render, stdout, () -> { });
    }

    /** @param beforeCheckCommit runs after the check set is built, before it is renamed (test hook) */
    FileGateOutput(ReportRenderPort render, PrintStream stdout, Runnable beforeCheckCommit) {
        this.render = render;
        this.stdout = stdout;
        this.beforeCheckCommit = beforeCheckCommit;
        SimpleModule scrub = new SimpleModule().addSerializer(String.class, new StdSerializer<String>(String.class) {
            @Override
            public void serialize(String value, JsonGenerator gen, SerializerProvider provider) throws IOException {
                gen.writeString(SafeText.scrub(value));
            }
        });
        DefaultIndenter indent = new DefaultIndenter("  ", "\n");
        DefaultPrettyPrinter printer = new DefaultPrettyPrinter();
        printer.indentObjectsWith(indent);
        printer.indentArraysWith(indent);
        this.json = new ObjectMapper().registerModule(scrub).writer(printer);
    }

    private static final int MAX_CHECK_SUMMARY = 60000;
    private static final String DIAGRAM_NOTE = "Interactive diagram of the whole pipeline: artifact "
            + "`quality-gate-diagram` (open `pipeline.html`).";

    @Override
    public void write(CiGateReport report, CiArgs args) {
        GateSummary summary = report.summary();
        String headSha = args.headSha() != null && !args.headSha().isBlank() ? args.headSha() : summary.headSha();
        if (headSha == null || headSha.isBlank()) {
            throw new IllegalStateException("cannot write the Check-run payloads: head sha is unknown "
                    + "(pass --head-sha)");
        }
        String footer = report.bootstrap() ? FOOTER + "\n\n" + BOOTSTRAP_NOTE : FOOTER;
        CheckRendering rendered = render.renderCheck(summary, report.findings(), report.fixed(),
                report.configChangedInPr(), report.errors(), footer);
        // The diagram leads the summary, in the Check run and in the job summary alike.
        String diagram = SafeText.scrub(render.renderDiagram(summary, report.findings(), report.fixed(),
                report.errors(), DIAGRAM_NOTE));
        CheckRendering check = new CheckRendering(rendered.title(),
                SafeText.cut(diagram + "\n\n" + rendered.summary(), MAX_CHECK_SUMMARY), rendered.conclusion(),
                rendered.annotations());

        Path out = args.out().toAbsolutePath().normalize();
        Path checkDir = out.resolve("check");
        Path tmpCheck = null;
        try {
            Files.createDirectories(out);
            deleteTree(checkDir);
            deleteTree(out.resolve("logs").resolve("errors.txt"));
            try (DirectoryStream<Path> stale = Files.newDirectoryStream(out, "check.tmp-*")) {
                for (Path p : stale) {
                    deleteTree(p);
                }
            }
            Path logs = Files.createDirectories(out.resolve("logs"));

            writeText(out.resolve("summary.md"), check.summary());
            writeJson(out.resolve("report.json"), reportJson(report));
            writeJson(out.resolve("report.sarif"), render.sarif(report.findings(), summary));
            if (!report.errors().isEmpty()) {
                StringBuilder sb = new StringBuilder();
                for (String e : report.errors().subList(0, Math.min(report.errors().size(), MAX_LOG_ERRORS))) {
                    sb.append(SafeText.cut(e, MAX_LOG_ERROR_LENGTH)).append('\n');
                }
                writeText(logs.resolve("errors.txt"), sb.toString());
            }

            tmpCheck = Files.createTempDirectory(out, "check.tmp-");
            for (Map.Entry<String, Map<String, Object>> e : CheckRunPayloads.payloads(check, headSha).entrySet()) {
                writeJson(tmpCheck.resolve(e.getKey()), e.getValue());
            }
            beforeCheckCommit.run();
            try {
                Files.move(tmpCheck, checkDir, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmpCheck, checkDir);
            }
            tmpCheck = null;
        } catch (IOException e) {
            cleanupCheck(tmpCheck, checkDir);
            throw new UncheckedIOException("cannot write the CI outputs to " + out, e);
        } catch (RuntimeException e) {
            cleanupCheck(tmpCheck, checkDir);
            throw e;
        }

        if (args.githubAnnotations()) {
            WorkflowCommands.annotations(report.findings(), true).forEach(stdout::println);
            stdout.flush();
        }
    }

    private static void cleanupCheck(Path tmpCheck, Path checkDir) {
        try {
            if (tmpCheck != null) {
                deleteTree(tmpCheck);
            }
            deleteTree(checkDir);
        } catch (IOException ignored) {
            // best effort: the original failure is the one that matters
        }
    }

    /** Deletes a file or directory tree without following symbolic links (a link itself is removed). */
    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private void writeJson(Path target, Object value) throws IOException {
        writeText(target, json.writeValueAsString(value) + "\n");
    }

    /** Temp file in the same directory, then move: a reader never sees a half-written file. */
    private static void writeText(Path target, String content) throws IOException {
        Path tmp = Files.createTempFile(target.getParent(), ".tmp-", ".part");
        try {
            Files.writeString(tmp, SafeText.scrub(content), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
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
            m.put("evidence", raw.rawEntry() == null ? Map.of() : new TreeMap<>(raw.rawEntry()));
            list.add(m);
        }
        return list;
    }
}
