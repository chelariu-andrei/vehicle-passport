package dev.qualitygate.ci.application.port.in;

import java.nio.file.Path;
import java.util.Optional;

public record CiArgs(
        Path head,
        Optional<Path> base,
        Path configFrom,
        Mode mode,
        Path out,
        Optional<Path> diff,
        boolean fork,
        boolean bootstrap,
        boolean githubAnnotations,
        String headSha,
        String baseSha) {

    public enum Mode {
        PULL_REQUEST,
        PUSH
    }

    public static CiArgs parse(String[] argv) {
        Path head = null;
        Path base = null;
        Path configFrom = null;
        Path out = null;
        Path diff = null;
        Mode mode = null;
        java.util.Set<String> seen = new java.util.HashSet<>();
        boolean fork = false;
        boolean bootstrap = false;
        boolean annotations = false;
        String headSha = "";
        String baseSha = "";
        for (int i = 0; i < argv.length; i++) {
            String flag = argv[i];
            if (flag.startsWith("--") && !seen.add(flag)) {
                throw new IllegalArgumentException("Duplicate argument " + flag);
            }
            switch (flag) {
                case "--fork" -> fork = true;
                case "--bootstrap" -> bootstrap = true;
                case "--github-annotations" -> annotations = true;
                case "--head", "--base", "--config-from", "--mode", "--out", "--diff", "--head-sha", "--base-sha" -> {
                    if (i + 1 >= argv.length || argv[i + 1].startsWith("--")) {
                        throw new IllegalArgumentException("Missing value for " + flag);
                    }
                    String value = argv[++i];
                    if (value.isBlank()) {
                        throw new IllegalArgumentException("Empty value for " + flag);
                    }
                    switch (flag) {
                        case "--head" -> head = Path.of(value);
                        case "--base" -> base = Path.of(value);
                        case "--config-from" -> configFrom = Path.of(value);
                        case "--out" -> out = Path.of(value);
                        case "--diff" -> diff = Path.of(value);
                        case "--head-sha" -> headSha = value;
                        case "--base-sha" -> baseSha = value;
                        default -> mode = parseMode(value);
                    }
                }
                default -> throw new IllegalArgumentException("Unknown argument: " + flag);
            }
        }
        if (head == null) {
            throw new IllegalArgumentException("--head is required");
        }
        if (out == null) {
            throw new IllegalArgumentException("--out is required");
        }
        if (mode == null) {
            throw new IllegalArgumentException("--mode is required (pull_request|push)");
        }
        if (mode == Mode.PULL_REQUEST) {
            if (base == null) {
                throw new IllegalArgumentException("--mode pull_request requires --base");
            }
            if (diff == null) {
                throw new IllegalArgumentException("--mode pull_request requires --diff");
            }
        }
        Path config = configFrom != null ? configFrom : (base != null ? base : head);
        return new CiArgs(head, Optional.ofNullable(base), config, mode, out, Optional.ofNullable(diff),
                fork, bootstrap, annotations, headSha, baseSha);
    }

    private static Mode parseMode(String value) {
        return switch (value) {
            case "pull_request" -> Mode.PULL_REQUEST;
            case "push" -> Mode.PUSH;
            default -> throw new IllegalArgumentException("Unknown --mode: " + value);
        };
    }
}
