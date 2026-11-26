#!/bin/sh
# quality-gate: entry point of the runner image's `ci` target (installed as /usr/local/bin/quality-gate).
#
#   docker run [--user <uid>:<gid>] <image> [quality-gate] [ci] --mode pull_request|push --head <dir> ... (CiArgs)
#   docker run <image> --version          prints toolset.version=<v> (from /qg/toolset.properties)
#
# The CLI (Quarkus fast-jar in /opt/qg-cli, main = @QuarkusMain(name = "ci")) runs on the bundled JRE 25 in
# /opt/qg-jre, so it also works in the Java 21 image. JAVA_HOME and PATH stay the image's JDK: Maven, started by the
# CLI as a local process, builds the project with the requested Java version.
#
# Environment:
#   QG_HOME       writable HOME for the CLI and Maven. Default: $HOME when it is a writable directory, else
#                 a fresh mktemp -d directory ${TMPDIR:-/tmp}/qg-home-XXXXXXXX per run (an arbitrary --user uid has
#                 no passwd entry and HOME=/).
#   QG_M2_REPO    writable local Maven repository, e.g. a mounted cache directory. Default: $HOME/.m2/repository.
#                 No whitespace (it travels in MAVEN_ARGS).
#                 The read-only seed /opt/qg-m2 is chained behind it (-Dmaven.repo.local.tail, see MavenCommandBuilder).
#   QG_JAVA_OPTS  extra JVM options for the CLI (word-split), e.g. -Xmx512m -Dqg.analysis-timeout=12m (system
#                 properties override application.properties; qg.analysis-timeout is per Maven run).
#   MAVEN_BASEDIR always replaced by a fresh empty directory (see below), so the repo's .mvn/ is never read.
set -eu

if [ "${1-}" = quality-gate ]; then
    shift
fi
if [ "${1-}" = ci ]; then
    shift
fi

if [ "${1-}" = --version ]; then
    echo "toolset.version=$(sed -n 's/^toolset\.version=//p' /qg/toolset.properties)"
    exit 0
fi

fail() {
    echo "quality-gate: $*" >&2
    exit 2
}

if [ -n "${QG_HOME-}" ]; then
    HOME=$QG_HOME
    mkdir -p "$HOME" || fail "cannot create QG_HOME $HOME"
elif [ -z "${HOME-}" ] || [ ! -d "$HOME" ] || [ ! -w "$HOME" ]; then
    # A fresh private directory per run (mktemp -d: unpredictable name, mode 0700), never a pre-planted path.
    HOME=$(mktemp -d "${TMPDIR:-/tmp}/qg-home-XXXXXXXX") || fail "cannot create a private HOME under ${TMPDIR:-/tmp}"
fi
export HOME

repo=${QG_M2_REPO:-$HOME/.m2/repository}
case $repo in
    *[[:space:]]*) fail "Maven repository path must not contain whitespace: '$repo'; set QG_M2_REPO or QG_HOME" ;;
esac
mkdir -p "$repo" || fail "cannot create Maven repository $repo"
if [ ! -w "$repo" ]; then
    fail "Maven repository $repo is not writable for uid $(id -u); set QG_M2_REPO"
fi
# MAVEN_* passes the CLI's environment whitelist, so the child mvn sees it (Maven 3.9 reads MAVEN_ARGS).
export MAVEN_ARGS="-Dmaven.repo.local=$repo${MAVEN_ARGS:+ $MAVEN_ARGS}"

# The analyzed repository's .mvn/ (maven.config, jvm.config, extensions.xml) is PR-controlled: it could add -D
# options, JVM flags or build extensions that switch the analysis off. The mvn launcher reads .mvn/ from MAVEN_BASEDIR
# when it is set (else from the nearest ancestor of the -f pom that has one), so point it at a fresh empty directory.
# Always overridden, never taken from the caller. ${maven.multiModuleProjectDirectory} then names this directory.
MAVEN_BASEDIR=$(mktemp -d "${TMPDIR:-/tmp}/qg-mvn-base-XXXXXXXX") || fail "cannot create an empty MAVEN_BASEDIR"
export MAVEN_BASEDIR

# QG_JAVA_OPTS is a list of options: word-split on purpose, but never glob-expanded.
set -f
# shellcheck disable=SC2086
# -XX:+DisableAttachMechanism: Maven (PR code, same uid) cannot attach to the CLI JVM to rewrite its results.
exec /opt/qg-jre/bin/java -XX:+DisableAttachMechanism -Dquarkus.profile=ci ${QG_JAVA_OPTS-} -jar /opt/qg-cli/quarkus-run.jar "$@"
