package dev.qualitygate.config.infrastructure.yaml;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import dev.qualitygate.config.application.port.out.ConfigParserPort;
import dev.qualitygate.config.domain.model.ParseOutcome;
import dev.qualitygate.config.domain.model.ParsedConfig;
import dev.qualitygate.shared.kernel.Severity;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@ApplicationScoped
public class YamlConfigParser implements ConfigParserPort {

    private final ObjectMapper mapper = new ObjectMapper(new YAMLFactory());

    @Override
    public ParseOutcome parse(String yaml) {
        Root root;
        try {
            root = mapper.readValue(yaml, Root.class);
        } catch (Exception e) {
            return ParseOutcome.invalid(List.of("invalid YAML: " + firstLine(e.getMessage())));
        }
        if (root == null) {
            return ParseOutcome.ok(ParsedConfig.empty());
        }
        List<String> warnings = new ArrayList<>();
        root.unknown.forEach(k -> warnings.add("unknown key ignored: " + k));
        Quality q = root.quality == null ? new Quality() : root.quality;
        q.unknown.forEach(k -> warnings.add("unknown key ignored: quality." + k));

        Severity failOn = null;
        if (q.gate != null && q.gate.failOn != null) {
            try {
                failOn = Severity.valueOf(q.gate.failOn.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return ParseOutcome.invalid(List.of("quality.gate.fail_on: unknown severity: " + q.gate.failOn));
            }
        }
        Java j = q.java;
        Checkstyle cs = q.checkstyle;
        Pmd pmd = q.pmd;
        Spotbugs sb = q.spotbugs;
        Formatting fmt = q.formatting;
        Dependencies dep = q.dependencies;
        Contracts con = q.contracts;
        return ParseOutcome.ok(new ParsedConfig(
                j == null ? null : j.version,
                j == null ? null : j.modules,
                failOn,
                q.pullRequests == null ? null : q.pullRequests.allowForks,
                cs == null ? null : cs.enabled,
                cs == null ? null : cs.config,
                pmd == null ? null : pmd.enabled,
                pmd == null ? null : pmd.rulesets,
                sb == null ? null : sb.enabled,
                sb == null ? null : sb.findsecbugs,
                sb == null ? null : sb.threshold,
                q.architecture == null ? null : q.architecture.enabled,
                fmt == null ? null : fmt.enabled,
                fmt == null ? null : fmt.style,
                dep == null ? null : dep.enabled,
                con == null ? null : con.enabled,
                con == null ? null : con.openapi,
                warnings));
    }

    private static String firstLine(String s) {
        if (s == null) {
            return "unreadable";
        }
        int i = s.indexOf('\n');
        return i < 0 ? s : s.substring(0, i);
    }

    static class Base {
        final List<String> unknown = new ArrayList<>();

        @JsonAnySetter
        void unknown(String key, Object value) {
            unknown.add(key);
        }
    }

    static class Root extends Base {
        public Quality quality;
    }

    static class Quality extends Base {
        public Java java;
        public Gate gate;
        @JsonProperty("pull_requests")
        public PullRequests pullRequests;
        public Checkstyle checkstyle;
        public Pmd pmd;
        public Spotbugs spotbugs;
        public Architecture architecture;
        public Formatting formatting;
        public Dependencies dependencies;
        public Contracts contracts;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static class Java {
        public Integer version;
        public List<String> modules;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static class Gate {
        @JsonProperty("fail_on")
        public String failOn;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static class PullRequests {
        @JsonProperty("allow_forks")
        public Boolean allowForks;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static class Checkstyle {
        public Boolean enabled;
        public String config;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static class Pmd {
        public Boolean enabled;
        public String rulesets;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static class Spotbugs {
        public Boolean enabled;
        public Boolean findsecbugs;
        public String threshold;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static class Architecture {
        public Boolean enabled;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static class Formatting {
        public Boolean enabled;
        public String style;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static class Dependencies {
        public Boolean enabled;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static class Contracts {
        public Boolean enabled;
        public String openapi;
    }
}
