# Quality Gate analysis runner.
#
# Build from the quality-gate/ directory (presets, toolset.properties and app/ live outside runner/):
#   docker build -f runner/Dockerfile --build-arg JAVA_VERSION=25 --build-arg TOOLSET_VERSION=<toolset.version> \
#       -t qg-runner:25-<toolset.version> .
# Tag: qg-runner:<javaVersion>-<toolset.version> (Toolset.imageTag). Supported JAVA_VERSION: 17, 21, 25.
#
# Targets:
#   (default)  the analysis runner used by the local App: stage `runner`, unchanged. The CLI stages are not built.
#   ci         the runner plus the packaged `quality-gate ci` CLI (CI spec section 5.3):
#                docker build -f runner/Dockerfile --target ci --build-arg JAVA_VERSION=<21|25> \
#                    --build-arg TOOLSET_VERSION=<v> -t qg-runner:<java>-<v> .
#              Entry point /usr/local/bin/quality-gate (runner/quality-gate.sh). The CLI runs on a bundled JRE 25
#              (/opt/qg-jre) because the 21 image (also used for Java 17 targets) cannot run a Java 25 application;
#              Maven keeps using the image's JDK.
ARG JAVA_VERSION=25

# --- CLI build (target ci only): Quarkus fast-jar of app/ with the ci Maven profile --------------------------------
FROM maven:3.9-eclipse-temurin-25 AS cli-build
WORKDIR /build
COPY app/pom.xml app/pom.xml
# Dependencies first, so a source-only change reuses this layer (best effort: package fetches anything missing).
RUN mvn -B -ntp -f app/pom.xml -Pci quarkus:go-offline dependency:go-offline || true
COPY app/src/main app/src/main
RUN mvn -B -ntp -f app/pom.xml -Pci -DskipTests package \
    && test -s app/target/quarkus-app/quarkus-run.jar

# --- JRE 25 for the CLI, pinned by digest (Ubuntu noble, like the maven:3.9-eclipse-temurin-* images) --------------
FROM eclipse-temurin:25.0.5.1_2-jre-noble@sha256:2ec98aa522c472deadfd2b7c5b39bca680e33ef522a53a72f10789bdf89a6bb5 AS cli-jre

# --- Analysis runner (default target) -------------------------------------------------------------------------------
FROM maven:3.9-eclipse-temurin-${JAVA_VERSION} AS runner

ARG JAVA_VERSION
ARG TOOLSET_VERSION=unset

# Core extension that applies the generated .qg/settings.xml qg.plugin.* properties (engine pins, PMD rulesets)
# to the in-memory model. Loaded by every mvn run from ${maven.home}/lib/ext; a no-op without qg.plugin.* properties.
COPY runner/ext/QgPluginOverrides.java /tmp/qg-ext/src/dev/qualitygate/runner/
RUN set -eu; cd /tmp/qg-ext; \
    javac --release 17 -cp "/usr/share/maven/lib/*" -d classes src/dev/qualitygate/runner/QgPluginOverrides.java; \
    mkdir -p classes/META-INF/sisu; \
    echo dev.qualitygate.runner.QgPluginOverrides > classes/META-INF/sisu/javax.inject.Named; \
    jar cf /usr/share/maven/lib/ext/qg-maven-ext.jar -C classes .; \
    rm -rf /tmp/qg-ext

COPY presets/ /qg/presets/
COPY app/src/main/resources/toolset.properties /qg/toolset.properties
COPY runner/prefetch-pom.xml /tmp/qg-prefetch/pom.xml

# Seed the read-only repository with the pinned plugins, engines and FindSecBugs by running them once on a
# one-class project. Every version comes from toolset.properties (as -D user properties).
RUN set -eu; \
    sed -i 's/\r$//' /qg/toolset.properties; \
    test "$(sed -n 's/^toolset.version=//p' /qg/toolset.properties)" = "${TOOLSET_VERSION}" \
      || { echo "TOOLSET_VERSION build arg must equal toolset.version in toolset.properties" >&2; exit 1; }; \
    cd /tmp/qg-prefetch; \
    mkdir -p src/main/java/qg; \
    printf 'package qg;\n\npublic final class Seed {\n    private Seed() {\n    }\n\n    public static int twice(int x) {\n        return x * 2;\n    }\n}\n' > src/main/java/qg/Seed.java; \
    mvn -B -ntp -Dmaven.repo.local=/opt/qg-m2 -Dqg.javaVersion=${JAVA_VERSION} \
        $(grep -E '^[a-z.]+=' /qg/toolset.properties | sed 's/^/-D/') \
        verify checkstyle:check pmd:pmd spotbugs:spotbugs org.cyclonedx:cyclonedx-maven-plugin:makeAggregateBom; \
    test -s target/checkstyle-result.xml; test -s target/pmd.xml; test -s target/spotbugsXml.xml; \
    test -s target/bom.json; \
    cd /; rm -rf /tmp/qg-prefetch /root/.m2; \
    find /opt/qg-m2 -name '_remote.repositories' -o -name '*.lastUpdated' | xargs -r rm -f; \
    chmod -R a+rX /opt/qg-m2 /qg

# Pinned binary tools (slice 2): google-java-format (all-deps jar, run with the image's JRE), osv-scanner, oasdiff.
# Versions come from toolset.properties, sha256 from runner/tools.sha256; the build fails when a download does not
# match. quality-gate/format.sh reads the same two files, so the local action and the gate use the same formatter.
COPY runner/tools.sha256 /qg/tools.sha256
RUN set -eu; \
    sed -i 's/\r$//' /qg/tools.sha256; \
    prop() { sed -n "s/^$1=//p" /qg/toolset.properties; }; \
    gjf=$(prop gjf); osv=$(prop osv); oasdiff=$(prop oasdiff); \
    test -n "$gjf" && test -n "$osv" && test -n "$oasdiff"; \
    case "$(uname -m)" in x86_64) arch=amd64 ;; aarch64|arm64) arch=arm64 ;; \
        *) echo "unsupported architecture $(uname -m)" >&2; exit 1 ;; esac; \
    mkdir /tmp/qg-tools; cd /tmp/qg-tools; \
    curl -fsSL --retry 3 -O "https://github.com/google/google-java-format/releases/download/v${gjf}/google-java-format-${gjf}-all-deps.jar"; \
    curl -fsSL --retry 3 -O "https://github.com/google/osv-scanner/releases/download/v${osv}/osv-scanner_linux_${arch}"; \
    curl -fsSL --retry 3 -O "https://github.com/oasdiff/oasdiff/releases/download/v${oasdiff}/oasdiff_${oasdiff}_linux_${arch}.tar.gz"; \
    grep -E "  (google-java-format-${gjf}-all-deps\.jar|osv-scanner_linux_${arch}|oasdiff_${oasdiff}_linux_${arch}\.tar\.gz)\$" /qg/tools.sha256 > selected.sha256; \
    test "$(wc -l < selected.sha256)" = 3 || { echo "tools.sha256 has no pin for the toolset versions" >&2; exit 1; }; \
    sha256sum -c selected.sha256; \
    install -d -m 0755 -o root -g root /opt/qg-tools; \
    install -m 0644 -o root -g root "google-java-format-${gjf}-all-deps.jar" /opt/qg-tools/google-java-format.jar; \
    printf '#!/bin/sh\nexec java -jar /opt/qg-tools/google-java-format.jar "$@"\n' > /usr/local/bin/gjf; \
    chmod 0755 /usr/local/bin/gjf; chown root:root /usr/local/bin/gjf; \
    install -m 0755 -o root -g root "osv-scanner_linux_${arch}" /usr/local/bin/osv-scanner; \
    tar -xzf "oasdiff_${oasdiff}_linux_${arch}.tar.gz" oasdiff; \
    install -m 0755 -o root -g root oasdiff /usr/local/bin/oasdiff; \
    cd /; rm -rf /tmp/qg-tools

# Unprivileged user. Its ~/.m2 is where the qg-m2 cache volume is mounted (Docker seeds a new named volume from
# this directory, keeping the ownership).
RUN useradd --create-home --uid 10001 --user-group qg \
    && mkdir -p /home/qg/.m2/repository /workspaces \
    && chown -R qg:qg /home/qg/.m2 /workspaces

ENV MAVEN_CONFIG=/home/qg/.m2
LABEL dev.qualitygate.java-version="${JAVA_VERSION}" dev.qualitygate.toolset-version="${TOOLSET_VERSION}"
USER qg
WORKDIR /workspaces

# --- ci: runner + quality-gate CLI ----------------------------------------------------------------------------------
FROM runner AS ci
USER root
COPY --from=cli-jre /opt/java/openjdk /opt/qg-jre
COPY --from=cli-build /build/app/target/quarkus-app /opt/qg-cli
COPY runner/quality-gate.sh /usr/local/bin/quality-gate
RUN set -eu; \
    sed -i 's/\r$//' /usr/local/bin/quality-gate; \
    chmod 0755 /usr/local/bin/quality-gate; \
    chmod -R a+rX /opt/qg-cli /opt/qg-jre; \
    /opt/qg-jre/bin/java -version 2>&1 | grep -q 'version "25'
LABEL dev.qualitygate.cli="quality-gate ci"
USER qg
ENTRYPOINT ["/usr/local/bin/quality-gate"]

# --- Default target: the analysis runner, exactly as before ---------------------------------------------------------
FROM runner
