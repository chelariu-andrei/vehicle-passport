package dev.qualitygate.config.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.config.infrastructure.yaml.YamlConfigParser;
import dev.qualitygate.shared.kernel.ConfigResult;
import dev.qualitygate.shared.kernel.QualityConfig;
import dev.qualitygate.shared.kernel.Severity;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfigServiceTest {

    private final ConfigService service = new ConfigService(new YamlConfigParser());

    @TempDir
    Path root;

    @TempDir
    Path outside;

    private void write(String rel, String content) throws IOException {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, content);
    }

    private QualityConfig ok(ConfigResult r) {
        assertThat(r).isInstanceOf(ConfigResult.Ok.class);
        return ((ConfigResult.Ok) r).config();
    }

    private static final String FULL = """
        quality:
          java:
            version: 25
            modules: [server]
          gate:
            fail_on: CRITICAL
          pull_requests:
            allow_forks: true
          checkstyle:
            enabled: true
            config: preset:default
          pmd:
            enabled: false
            rulesets: preset:default
          spotbugs:
            enabled: true
            findsecbugs: false
            threshold: high
          architecture:
            enabled: false
        """;

    @Test
    void absentFile_defaultsAndDetectsSingleModule() throws IOException {
        write("server/pom.xml",
            "<project><properties><maven.compiler.release>25</maven.compiler.release></properties></project>");
        QualityConfig c = ok(service.load(root));
        assertThat(c.modules()).containsExactly("server");
        assertThat(c.javaVersion()).isEqualTo(25);
        assertThat(c.failOn()).isEqualTo(Severity.MAJOR);
        assertThat(c.allowForks()).isFalse();
        assertThat(c.checkstyle().enabled()).isTrue();
        assertThat(c.checkstyle().ref()).isEqualTo("preset:default");
        assertThat(c.pmd().ref()).isEqualTo("preset:default");
        assertThat(c.spotbugs().findsecbugs()).isTrue();
        assertThat(c.spotbugs().threshold()).isEqualTo("medium");
        assertThat(c.architecture()).isTrue();
    }

    @Test
    void absentFile_withoutReleaseProperty_defaultsToJava21() throws IOException {
        write("pom.xml", "<project/>");
        QualityConfig c = ok(service.load(root));
        assertThat(c.javaVersion()).isEqualTo(21);
    }

    @Test
    void ambiguousModules_invalidWithHowToFix() throws IOException {
        write("a/pom.xml", "<project/>");
        write("b/pom.xml", "<project/>");
        ConfigResult r = service.load(root);
        assertThat(r).isInstanceOf(ConfigResult.Invalid.class);
        assertThat(String.join("\n", ((ConfigResult.Invalid) r).errors())).contains("quality.java.modules");
    }

    @Test
    void fullExample_parsesAllFields() throws IOException {
        write("server/pom.xml", "<project/>");
        write(".quality.yml", FULL);
        QualityConfig c = ok(service.load(root));
        assertThat(c.javaVersion()).isEqualTo(25);
        assertThat(c.modules()).containsExactly("server");
        assertThat(c.failOn()).isEqualTo(Severity.CRITICAL);
        assertThat(c.allowForks()).isTrue();
        assertThat(c.checkstyle().enabled()).isTrue();
        assertThat(c.pmd().enabled()).isFalse();
        assertThat(c.spotbugs().findsecbugs()).isFalse();
        assertThat(c.spotbugs().threshold()).isEqualTo("high");
        assertThat(c.architecture()).isFalse();
        assertThat(c.warnings()).isEmpty();
        assertThat(c.rawYaml()).isEqualTo(FULL);
        assertThat(c.hash()).hasSize(64);
    }

    @Test
    void unknownKeysOutsideTheGate_warnNotFail() throws IOException {
        write("server/pom.xml", "<project/>");
        write(".quality.yml",
            "quality:\n  java:\n    modules: [server]\n  secrets:\n    enabled: true\n  testing:\n    jacoco: true\n");
        QualityConfig c = ok(service.load(root));
        assertThat(c.warnings()).containsExactly("unknown key ignored: quality.secrets",
            "unknown key ignored: quality.testing");
    }

    @Test
    void slice2Keys_defaultOffAndAosp() throws IOException {
        write("server/pom.xml", "<project/>");
        QualityConfig c = ok(service.load(root));
        assertThat(c.formatting().enabled()).isFalse();
        assertThat(c.formatting().style()).isEqualTo("aosp");
        assertThat(c.dependencies().enabled()).isFalse();
        assertThat(c.contracts().enabled()).isFalse();
        assertThat(c.contracts().openapi()).isEqualTo("contracts/openapi.yaml");
    }

    @Test
    void slice2Keys_parsed() throws IOException {
        write("server/pom.xml", "<project/>");
        write(".quality.yml", """
            quality:
              java:
                modules: [server]
              formatting:
                enabled: true
                style: google
              dependencies:
                enabled: true
              contracts:
                enabled: true
                openapi: api/spec.yaml
            """);
        QualityConfig c = ok(service.load(root));
        assertThat(c.formatting().enabled()).isTrue();
        assertThat(c.formatting().style()).isEqualTo("google");
        assertThat(c.dependencies().enabled()).isTrue();
        assertThat(c.contracts().enabled()).isTrue();
        assertThat(c.contracts().openapi()).isEqualTo("api/spec.yaml");
        assertThat(c.warnings()).isEmpty();
    }

    @Test
    void unknownFormattingStyle_invalid() throws IOException {
        write("server/pom.xml", "<project/>");
        write(".quality.yml", "quality:\n  java:\n    modules: [server]\n  formatting:\n    style: kr\n");
        assertThat(errors(service.load(root))).contains("quality.formatting.style: must be google or aosp, got: kr");
    }

    @Test
    void openapiPathEscapingCheckout_invalid() throws IOException {
        write("server/pom.xml", "<project/>");
        write(".quality.yml", """
            quality:
              java:
                modules: [server]
              contracts:
                openapi: ../spec.yaml
            """);
        assertThat(errors(service.load(root))).contains("contracts.openapi: path escapes repository: ../spec.yaml");
    }

    @Test
    void missingRepoPathCheckstyle_invalid() throws IOException {
        write("server/pom.xml", "<project/>");
        write(".quality.yml",
            "quality:\n  java:\n    modules: [server]\n  checkstyle:\n    config: config/checkstyle.xml\n");
        ConfigResult r = service.load(root);
        assertThat(r).isInstanceOf(ConfigResult.Invalid.class);
        assertThat(((ConfigResult.Invalid) r).errors())
            .contains("checkstyle.config: file not found: config/checkstyle.xml");
    }

    @Test
    void hashChangesWhenReferencedFileChanges() throws IOException {
        write("server/pom.xml", "<project/>");
        write(".quality.yml",
            "quality:\n  java:\n    modules: [server]\n  checkstyle:\n    config: config/checkstyle.xml\n");
        write("config/checkstyle.xml", "<module name=\"A\"/>");
        String h1 = ok(service.load(root)).hash();
        assertThat(ok(service.load(root)).hash()).isEqualTo(h1);
        write("config/checkstyle.xml", "<module name=\"B\"/>");
        assertThat(ok(service.load(root)).hash()).isNotEqualTo(h1);
    }

    private String errors(ConfigResult r) {
        assertThat(r).isInstanceOf(ConfigResult.Invalid.class);
        return String.join(" | ", ((ConfigResult.Invalid) r).errors());
    }

    private static String slashes(Path p) {
        return p.toAbsolutePath().toString().replace(java.io.File.separatorChar, '/');
    }

    private void checkstyleRef(String ref) throws IOException {
        write("server/pom.xml", "<project/>");
        write(".quality.yml", """
            quality:
              java:
                modules: [server]
              checkstyle:
                config: '%s'
            """.formatted(ref));
    }

    @Test
    void refWithDotDot_invalid() throws IOException {
        Files.writeString(root.getParent().resolve("outside.xml"), "<module name=\"X\"/>");
        checkstyleRef("../outside.xml");
        assertThat(errors(service.load(root)))
            .contains("checkstyle.config: path escapes repository: ../outside.xml");
    }

    @Test
    void absoluteRef_invalid() throws IOException {
        Path f = outside.resolve("c.xml");
        Files.writeString(f, "<module name=\"X\"/>");
        String ref = slashes(f);
        checkstyleRef(ref);
        assertThat(errors(service.load(root))).contains("checkstyle.config: path escapes repository: " + ref);
    }

    @Test
    void symlinkEscape_invalid() throws IOException {
        Path target = outside.resolve("c.xml");
        Files.writeString(target, "<module name=\"X\"/>");
        checkstyleRef("link.xml");
        try {
            Files.createSymbolicLink(root.resolve("link.xml"), target);
        } catch (IOException | UnsupportedOperationException | SecurityException e) {
            Assumptions.abort("cannot create symlinks here: " + e);
        }
        assertThat(errors(service.load(root))).contains("checkstyle.config: path escapes repository: link.xml");
    }

    @Test
    void moduleWithDotDotOrAbsolute_invalid() throws IOException {
        Files.createDirectories(root.getParent().resolve("other"));
        Files.writeString(root.getParent().resolve("other/pom.xml"), "<project/>");
        write(".quality.yml", """
            quality:
              java:
                modules: ['../other']
            """);
        assertThat(errors(service.load(root))).contains("quality.java.modules: path escapes repository: ../other");

        Files.writeString(outside.resolve("pom.xml"), "<project/>");
        String abs = slashes(outside);
        write(".quality.yml", """
            quality:
              java:
                modules: ['%s']
            """.formatted(abs));
        assertThat(errors(service.load(root))).contains("quality.java.modules: path escapes repository: " + abs);
    }

    @Test
    void qualityYmlSymlinkedOutside_invalid() throws IOException {
        Path target = outside.resolve("q.yml");
        Files.writeString(target, """
            quality:
              java:
                modules: [server]
            """);
        write("server/pom.xml", "<project/>");
        try {
            Files.createSymbolicLink(root.resolve(".quality.yml"), target);
        } catch (IOException | UnsupportedOperationException | SecurityException e) {
            Assumptions.abort("cannot create symlinks here: " + e);
        }
        assertThat(errors(service.load(root))).contains(".quality.yml: path escapes repository");
    }

    @Test
    void dotDotAfterSegment_invalid() throws IOException {
        write("config/b.xml", "<module name=\"A\"/>");
        Files.createDirectories(root.resolve("a"));
        checkstyleRef("a/../config/b.xml");
        assertThat(errors(service.load(root)))
            .contains("checkstyle.config: path escapes repository: a/../config/b.xml");
    }

    @Test
    void moduleDotDotAfterSegment_invalid() throws IOException {
        write("server/pom.xml", "<project/>");
        write("a/keep.txt", "x");
        write(".quality.yml", """
            quality:
              java:
                modules: ['a/../server']
            """);
        assertThat(errors(service.load(root))).contains("quality.java.modules: path escapes repository: a/../server");
    }

    @Test
    void symlinkedDirThenDotDot_invalid() throws IOException {
        write("config/b.xml", "<module name=\"A\"/>");
        Files.writeString(outside.resolve("b.xml"), "<module name=\"X\"/>");
        checkstyleRef("a/../b.xml");
        try {
            Files.createSymbolicLink(root.resolve("a"), outside);
        } catch (IOException | UnsupportedOperationException | SecurityException e) {
            Assumptions.abort("cannot create symlinks here: " + e);
        }
        assertThat(errors(service.load(root))).contains("checkstyle.config: path escapes repository: a/../b.xml");
    }
}
