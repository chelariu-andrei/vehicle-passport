# Quality Gate analysis runner.
#
# Build from the quality-gate/ directory (presets and toolset.properties live outside runner/):
#   docker build -f runner/Dockerfile --build-arg JAVA_VERSION=25 --build-arg TOOLSET_VERSION=<toolset.version> \
#       -t qg-runner:25-<toolset.version> .
# Tag: qg-runner:<javaVersion>-<toolset.version> (Toolset.imageTag). Supported JAVA_VERSION: 17, 21, 25.
ARG JAVA_VERSION=25
FROM maven:3.9-eclipse-temurin-${JAVA_VERSION}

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
        verify checkstyle:check pmd:pmd spotbugs:spotbugs; \
    test -s target/checkstyle-result.xml; test -s target/pmd.xml; test -s target/spotbugsXml.xml; \
    cd /; rm -rf /tmp/qg-prefetch /root/.m2; \
    find /opt/qg-m2 -name '_remote.repositories' -o -name '*.lastUpdated' | xargs -r rm -f; \
    chmod -R a+rX /opt/qg-m2 /qg

# Unprivileged user. Its ~/.m2 is where the qg-m2 cache volume is mounted (Docker seeds a new named volume from
# this directory, keeping the ownership).
RUN useradd --create-home --uid 10001 --user-group qg \
    && mkdir -p /home/qg/.m2/repository /workspaces \
    && chown -R qg:qg /home/qg/.m2 /workspaces

ENV MAVEN_CONFIG=/home/qg/.m2
LABEL dev.qualitygate.java-version="${JAVA_VERSION}" dev.qualitygate.toolset-version="${TOOLSET_VERSION}"
USER qg
WORKDIR /workspaces
