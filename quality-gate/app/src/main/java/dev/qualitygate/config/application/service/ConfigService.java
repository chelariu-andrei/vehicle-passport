package dev.qualitygate.config.application.service;

import dev.qualitygate.config.application.port.in.LoadConfigUseCase;
import dev.qualitygate.config.application.port.out.ConfigParserPort;
import dev.qualitygate.config.domain.model.ParseOutcome;
import dev.qualitygate.config.domain.model.ParsedConfig;
import dev.qualitygate.shared.kernel.ConfigResult;
import dev.qualitygate.shared.kernel.ContractConfig;
import dev.qualitygate.shared.kernel.FormattingConfig;
import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.Severity;
import dev.qualitygate.shared.kernel.SpotbugsConfig;
import dev.qualitygate.shared.kernel.ToolConfig;
import jakarta.enterprise.context.ApplicationScoped;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

@ApplicationScoped
public class ConfigService implements LoadConfigUseCase {

    static final String CONFIG_FILE = ".quality.yml";
    static final int DEFAULT_JAVA = 21;
    private static final String PRESET_PREFIX = "preset:";
    private static final String DEFAULT_PRESET = "preset:default";
    private static final Pattern RELEASE =
        Pattern.compile("<(?:maven\\.compiler\\.)?release>\\s*(\\d+)\\s*</");

    private final ConfigParserPort parser;

    public ConfigService(ConfigParserPort parser) {
        this.parser = parser;
    }

    @Override
    public ConfigResult load(Path root) {
        Path realRoot = realPath(root);
        Path file = root.resolve(CONFIG_FILE);
        String raw = "";
        ParsedConfig p = ParsedConfig.empty();
        if (Files.exists(file)) {
            Path realFile = confine(realRoot, CONFIG_FILE);
            if (realFile == null) {
                return new ConfigResult.Invalid(List.of(CONFIG_FILE + ": path escapes repository"));
            }
            raw = read(realFile);
            ParseOutcome out = parser.parse(raw);
            if (!out.errors().isEmpty()) {
                return new ConfigResult.Invalid(out.errors());
            }
            p = out.config();
        }

        List<String> errors = new ArrayList<>();
        List<String> modules = p.modules();
        if (modules == null || modules.isEmpty()) {
            modules = detectModules(root, errors);
        }
        for (String m : modules) {
            Path pom = confine(realRoot, m) == null ? null : confine(realRoot, pomOf(m));
            if (pom == null) {
                errors.add("quality.java.modules: path escapes repository: " + m);
            } else if (!Files.isRegularFile(pom)) {
                errors.add("quality.java.modules: no pom.xml in module: " + m);
            }
        }

        ToolConfig checkstyle = new ToolConfig(
            flag(p.checkstyleEnabled(), true), orDefault(p.checkstyleConfig()));
        ToolConfig pmd = new ToolConfig(flag(p.pmdEnabled(), true), orDefault(p.pmdRulesets()));
        List<Path> referenced = new ArrayList<>();
        checkRef(root, realRoot, "checkstyle.config", checkstyle, errors, referenced);
        checkRef(root, realRoot, "pmd.rulesets", pmd, errors, referenced);
        String style = p.formattingStyle() != null ? p.formattingStyle().trim() : FormattingConfig.DEFAULT_STYLE;
        if (!"google".equals(style) && !"aosp".equals(style)) {
            errors.add("quality.formatting.style: must be google or aosp, got: " + p.formattingStyle());
        }
        String openapi = p.contractsOpenapi() != null ? p.contractsOpenapi().trim() : ContractConfig.DEFAULT_OPENAPI;
        if (confine(realRoot, openapi) == null) {
            errors.add("contracts.openapi: path escapes repository: " + openapi);
        }
        if (!errors.isEmpty()) {
            return new ConfigResult.Invalid(errors);
        }

        int java = p.javaVersion() != null ? p.javaVersion() : detectJava(realRoot, modules);
        StringBuilder hashInput = new StringBuilder(raw);
        for (Path r : referenced) {
            hashInput.append('\0').append(read(r));
        }
        QualityConfig cfg = new QualityConfig(
            java,
            List.copyOf(modules),
            p.failOn() != null ? p.failOn() : Severity.MAJOR,
            flag(p.allowForks(), false),
            checkstyle,
            pmd,
            new SpotbugsConfig(
                flag(p.spotbugsEnabled(), true),
                flag(p.findsecbugs(), true),
                p.spotbugsThreshold() != null ? p.spotbugsThreshold() : "medium"),
            flag(p.architectureEnabled(), true),
            new FormattingConfig(flag(p.formattingEnabled(), false), style),
            new ToolConfig(flag(p.dependenciesEnabled(), false), ""),
            new ContractConfig(flag(p.contractsEnabled(), false), openapi),
            List.copyOf(p.warnings()),
            raw,
            sha256(hashInput.toString()));
        return new ConfigResult.Ok(cfg);
    }

    private static void checkRef(Path root, Path realRoot, String key, ToolConfig tool, List<String> errors, List<Path> referenced) {
        if (!tool.enabled() || tool.ref().startsWith(PRESET_PREFIX)) {
            return;
        }
        Path real = confine(realRoot, tool.ref());
        if (real == null) {
            errors.add(key + ": path escapes repository: " + tool.ref());
            return;
        }
        if (Files.isRegularFile(real)) {
            referenced.add(real);
        } else {
            errors.add(key + ": file not found: " + tool.ref());
        }
    }

    private static String pomOf(String module) {
        return module + "/pom.xml";
    }

    /**
     * Returns the candidate (resolved against the real root) if it stays inside the root, else null.
     * Rejects absolute refs and ".." escapes lexically, then follows symlinks of existing paths.
     */
    private static Path confine(Path realRoot, String ref) {
        try {
            Path rel = Path.of(ref);
            if (rel.isAbsolute() || rel.getRoot() != null || ref.startsWith("/") || ref.startsWith("\\")) {
                return null;
            }
            for (String segment : ref.split("[/\\\\]")) {
                if ("..".equals(segment)) {
                    return null;
                }
            }
            Path candidate = realRoot.resolve(rel).normalize();
            if (!candidate.startsWith(realRoot)) {
                return null;
            }
            if (Files.exists(candidate)) {
                Path real = candidate.toRealPath();
                return real.startsWith(realRoot) ? real : null;
            }
            return candidate;
        } catch (InvalidPathException | IOException e) {
            return null;
        }
    }

    private static Path realPath(Path root) {
        try {
            return root.toRealPath();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<String> detectModules(Path root, List<String> errors) {
        if (Files.isRegularFile(root.resolve("pom.xml"))) {
            return List.of(".");
        }
        List<String> found = new ArrayList<>();
        try (Stream<Path> s = Files.list(root)) {
            s.filter(d -> Files.isDirectory(d) && Files.isRegularFile(d.resolve("pom.xml")))
                .map(d -> d.getFileName().toString())
                .sorted()
                .forEach(found::add);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (found.size() == 1) {
            return found;
        }
        errors.add(found.isEmpty()
            ? "no pom.xml found at the repo root or in a first-level directory; set quality.java.modules in .quality.yml"
            : "multiple modules found " + found
                + "; set quality.java.modules in .quality.yml to choose which to analyze");
        return List.of();
    }

    private static int detectJava(Path realRoot, List<String> modules) {
        for (String m : modules) {
            Matcher matcher = RELEASE.matcher(read(confine(realRoot, pomOf(m))));
            if (matcher.find()) {
                return Integer.parseInt(matcher.group(1));
            }
        }
        return DEFAULT_JAVA;
    }

    private static boolean flag(Boolean v, boolean def) {
        return v != null ? v : def;
    }

    private static String orDefault(String ref) {
        return ref == null || ref.isBlank() ? DEFAULT_PRESET : ref.trim();
    }

    private static String read(Path p) {
        try {
            return Files.readString(p, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
