package dev.qualitygate.analysis.infrastructure.adapter.contract;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.qualitygate.analysis.application.port.out.BinaryToolPort;
import dev.qualitygate.analysis.application.port.out.BinaryToolPort.ToolResult;
import dev.qualitygate.analysis.application.port.out.PairAnalyzerPort;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.RawFinding;
import dev.qualitygate.shared.kernel.Severity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * OpenAPI breaking changes: {@code oasdiff breaking <base-spec> <head-spec> --format json}. The spec path is
 * {@code contracts.openapi} of the effective (base) configuration, resolved inside each checkout and confined to it.
 *
 * <p>oasdiff exits 0 when it finds breaking changes (only {@code --fail-on} changes that), so the findings come from
 * the JSON on standard output; any other exit code fails the comparison. External references of the spec are
 * switched off ({@code --allow-external-refs=false}): the head spec is pull-request content and must not make the CI
 * runner fetch URLs or read files outside the checkout.
 *
 * <p>Levels: ERR is CRITICAL, WARN is MINOR, INFO is INFO. A spec that is new (missing in the base) is skipped with a
 * note; one that existed in the base and is missing in the head is a CRITICAL finding.
 */
@ApplicationScoped
public class OasdiffAdapter implements PairAnalyzerPort {

    public static final String RULE_REMOVED = "ContractRemoved";
    private static final Duration TIMEOUT = Duration.ofMinutes(2);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final Supplier<BinaryToolPort> binaryTools;

    @Inject
    public OasdiffAdapter(Instance<BinaryToolPort> binaryTools) {
        this(binaryTools::get);
    }

    /** The runner is resolved per comparison, so an application without a binary tool runner still starts. */
    public OasdiffAdapter(Supplier<BinaryToolPort> binaryTools) {
        this.binaryTools = binaryTools;
    }

    @Override
    public String tool() {
        return "oasdiff";
    }

    @Override
    public Set<Category> categories() {
        return EnumSet.of(Category.CONTRACT);
    }

    @Override
    public boolean enabled(QualityConfig cfg) {
        return cfg.contracts() != null && cfg.contracts().enabled();
    }

    @Override
    public PairResult compare(Path baseRoot, Path headRoot, QualityConfig cfg) {
        String spec = cfg.contracts().openapi();
        Path base = confined(baseRoot, spec);
        Path head = confined(headRoot, spec);
        boolean inBase = Files.isRegularFile(base);
        boolean inHead = Files.isRegularFile(head);
        String file = relative(spec);
        if (!inBase) {
            return PairResult.skipped("contract check skipped: " + file + " does not exist in the base"
                    + (inHead ? " (a new spec has nothing to be compared with)" : " nor in the head"));
        }
        if (!inHead) {
            Map<String, String> raw = new LinkedHashMap<>();
            raw.put("file", file);
            return new PairResult(List.of(new RawFinding("oasdiff", RULE_REMOVED, null, Category.CONTRACT,
                    Severity.CRITICAL, file, null, null,
                    "The OpenAPI spec " + file + " exists in the base but was removed in the head", raw)),
                    List.of(), true);
        }

        ToolResult r = binaryTools.get().run(headRoot.toAbsolutePath().normalize(),
                List.of("oasdiff", "breaking", base.toString(), head.toString(), "--format", "json",
                        "--allow-external-refs=false"), TIMEOUT);
        if (r.timedOut()) {
            throw new IllegalStateException("oasdiff timed out after " + TIMEOUT.toMinutes() + " min");
        }
        if (r.exitCode() != 0) {
            throw new IllegalStateException("oasdiff exited with code " + r.exitCode() + ": " + firstChars(r.stderr()));
        }
        return new PairResult(parse(r.stdout(), file), List.of(), true);
    }

    static List<RawFinding> parse(String json, String file) {
        JsonNode root;
        try {
            root = JSON.readTree(json == null ? "" : json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("oasdiff printed something that is not JSON: " + e.getOriginalMessage(), e);
        }
        if (root == null || root.isMissingNode()) {
            throw new IllegalStateException("oasdiff printed nothing; expected a JSON array");
        }
        if (root.isNull()) {
            return List.of(); // older releases print null for "no changes"
        }
        if (!root.isArray()) {
            throw new IllegalStateException("oasdiff printed JSON that is not an array");
        }
        List<RawFinding> out = new ArrayList<>();
        for (JsonNode change : root) {
            String id = change.path("id").asText("");
            if (id.isEmpty()) {
                throw new IllegalStateException("oasdiff printed a change without an id");
            }
            String text = change.path("text").asText(id);
            String operation = change.path("operation").asText("");
            String path = change.path("path").asText("");
            String where = (operation + " " + path).strip();
            Map<String, String> raw = new LinkedHashMap<>();
            raw.put("id", id);
            raw.put("level", change.path("level").asText(""));
            raw.put("operation", operation);
            raw.put("path", path);
            raw.put("section", change.path("section").asText(""));
            JsonNode line = change.path("baseSource").path("line");
            if (line.isNumber()) {
                // a line of the BASE spec: it says nothing about the head file, so it is evidence, not the finding line
                raw.put("baseLine", line.asText());
            }
            out.add(new RawFinding("oasdiff", id, null, Category.CONTRACT, severity(change.path("level")), file, null,
                    null, where.isEmpty() ? text : where + ": " + text, raw));
        }
        return out;
    }

    /** oasdiff prints the level as a number (1 INFO, 2 WARN, 3 ERR); older output used the names. */
    static Severity severity(JsonNode level) {
        String l = level.asText("").toUpperCase(Locale.ROOT);
        return switch (l) {
            case "3", "ERR", "ERROR" -> Severity.CRITICAL;
            case "2", "WARN", "WARNING" -> Severity.MINOR;
            case "1", "INFO" -> Severity.INFO;
            default -> throw new IllegalStateException("oasdiff printed an unknown level: " + level);
        };
    }

    /** The spec path inside {@code root}; rejects absolute paths, {@code ..} and links that leave the checkout. */
    private static Path confined(Path root, String spec) {
        Path realRoot;
        Path resolved;
        try {
            Path normalizedRoot = root.toAbsolutePath().normalize();
            realRoot = normalizedRoot.toRealPath();
            String rel = relative(spec);
            if (rel.isEmpty() || rel.startsWith("/") || rel.matches("^[A-Za-z]:.*")
                    || List.of(rel.split("/")).contains("..")) {
                throw new IllegalArgumentException("contracts.openapi: path escapes repository: " + spec);
            }
            resolved = normalizedRoot.resolve(rel).normalize();
            if (!resolved.startsWith(normalizedRoot)) {
                throw new IllegalArgumentException("contracts.openapi: path escapes repository: " + spec);
            }
            if (Files.exists(resolved, LinkOption.NOFOLLOW_LINKS) && !resolved.toRealPath().startsWith(realRoot)) {
                throw new IllegalArgumentException("contracts.openapi: path escapes repository: " + spec);
            }
        } catch (InvalidPathException | IOException e) {
            throw new IllegalArgumentException("contracts.openapi: cannot resolve " + spec + ": " + e.getMessage(), e);
        }
        return resolved;
    }

    private static String relative(String spec) {
        String rel = spec == null ? "" : spec.replace('\\', '/');
        while (rel.startsWith("./")) {
            rel = rel.substring(2);
        }
        return rel;
    }

    private static String firstChars(String text) {
        String t = text == null ? "" : text.strip();
        return t.length() <= 600 ? t : t.substring(0, 600) + "...";
    }
}
