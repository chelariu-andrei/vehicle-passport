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
#                 ${TMPDIR:-/tmp}/qg-home-<uid> (an arbitrary --user uid has no passwd entry and HOME=/).
#   QG_M2_REPO    writable local Maven repository, e.g. a mounted cache directory. Default: $HOME/.m2/repository.
#                 The read-only seed /opt/qg-m2 is chained behind it (-Dmaven.repo.local.tail, see MavenCommandBuilder).
#   QG_JAVA_OPTS  extra JVM options for the CLI (word-split), e.g. -Xmx1g.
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

if [ -n "${QG_HOME-}" ]; then
    HOME=$QG_HOME
elif [ -z "${HOME-}" ] || [ ! -d "$HOME" ] || [ ! -w "$HOME" ]; then
    HOME="${TMPDIR:-/tmp}/qg-home-$(id -u)"
fi
mkdir -p -m 700 "$HOME"
export HOME

repo=${QG_M2_REPO:-$HOME/.m2/repository}
mkdir -p "$repo"
if [ ! -w "$repo" ]; then
    echo "quality-gate: Maven repository $repo is not writable for uid $(id -u); set QG_M2_REPO" >&2
    exit 2
fi
# MAVEN_* passes the CLI's environment whitelist, so the child mvn sees it (Maven 3.9 reads MAVEN_ARGS).
export MAVEN_ARGS="-Dmaven.repo.local=$repo${MAVEN_ARGS:+ $MAVEN_ARGS}"

# shellcheck disable=SC2086 # QG_JAVA_OPTS is a list of options
exec /opt/qg-jre/bin/java -Dquarkus.profile=ci ${QG_JAVA_OPTS-} -jar /opt/qg-cli/quarkus-run.jar "$@"
