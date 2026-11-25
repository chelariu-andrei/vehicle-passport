package dev.qualitygate.shared.config;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;
import java.time.Duration;
import java.util.Optional;

@ConfigMapping(prefix = "qg")
public interface QgConfig {

    @WithDefault("./data")
    String dataDir();

    /** AES-GCM key material for secrets at rest (QG_SECRET_KEY). */
    Optional<String> secretKey();

    @WithDefault("qg-workspace")
    String workspaceVolume();

    @WithDefault("qg-cache")
    String cacheVolume();

    @WithDefault("quality-gate-runner")
    String runnerImagePrefix();

    @WithDefault("20m")
    Duration analysisTimeout();

    @WithDefault("4g")
    String memory();

    @WithDefault("2")
    String cpus();

    @WithDefault("1")
    int concurrency();

    @WithDefault("10m")
    String reconcileInterval();

    @WithDefault("http://127.0.0.1:8787")
    String publicDashboardUrl();
}
