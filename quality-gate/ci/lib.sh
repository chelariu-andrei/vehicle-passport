#!/usr/bin/env bash
# Shared helpers for the quality-gate workflow. Source it; it defines functions only.

# Runner image Java version for a project's Java version. Mirrors RunnerImage.tagFor of the app:
# 8..21 -> 21, 22..25 -> 25; below 8, above 25 or non-numeric: no image (prints to stderr, returns 1).
runner_java_for() {
    local v=${1-}
    case $v in
        '' | *[!0-9]*)
            echo "not a Java version: '$v'" >&2
            return 1
            ;;
    esac
    v=$((10#$v))
    if [ "$v" -ge 8 ] && [ "$v" -le 21 ]; then
        echo 21
    elif [ "$v" -ge 22 ] && [ "$v" -le 25 ]; then
        echo 25
    else
        echo "no runner image for Java $v (supported: 8..25)" >&2
        return 1
    fi
}

# Java version of a checkout, as ConfigService decides it for this repository: quality.java.version in .quality.yml,
# else the first <maven.compiler.release> or <release> of server/pom.xml (the module ConfigService detects here when
# .quality.yml lists none), else 21 (ConfigService.DEFAULT_JAVA). Picks the runner image only; the gate itself reads
# the version again from the config.
qg_java_version() {
    local dir=$1 v=""
    if [ -f "$dir/.quality.yml" ]; then
        v=$(awk '
            /^[^[:space:]#]/ { inq = ($0 ~ /^quality:/); inj = 0; next }
            inq && /^  [A-Za-z]/ { inj = ($0 ~ /^  java:/); next }
            inq && inj && /^    version:/ { sub(/^    version:[[:space:]]*/, ""); sub(/[[:space:]#].*$/, ""); print; exit }
        ' "$dir/.quality.yml")
    fi
    if [ -z "$v" ] && [ -f "$dir/server/pom.xml" ]; then
        v=$(sed -n -E 's:.*<(maven\.compiler\.)?release>[[:space:]]*([0-9]+)[[:space:]]*</.*:\2:p' "$dir/server/pom.xml" | head -n 1)
    fi
    echo "${v:-21}"
}

# toolset.version from a checkout's quality-gate/ (the version that keys the image and Maven caches).
qg_toolset_version() {
    sed -n 's/^toolset\.version=//p' "$1/quality-gate/app/src/main/resources/toolset.properties" | tr -d '\r' | head -n 1
}

# qg_export_tree <src-dir> <dest-dir>: copy a checked-out working tree without any git metadata (top-level .git dir or
# file). Deliberately NOT `git archive`: that honours the tree's own .gitattributes (export-ignore, export-subst), so a
# PR could hide or alter files the gate analyzes. Symlinks are copied as links, never followed.
qg_export_tree() {
    local src=$1 dest=$2
    mkdir -p "$dest" || return 1
    (cd "$src" && tar --exclude=./.git -cf - .) | tar -xf - -C "$dest"
}
