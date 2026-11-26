package dev.qualitygate.shared.kernel;

/** OpenAPI breaking-change check switch and the repo-relative path of the spec. */
public record ContractConfig(boolean enabled, String openapi) {

    public static final String DEFAULT_OPENAPI = "contracts/openapi.yaml";

    public static final ContractConfig OFF = new ContractConfig(false, DEFAULT_OPENAPI);
}
