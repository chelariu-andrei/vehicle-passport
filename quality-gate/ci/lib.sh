#!/usr/bin/env bash
# Shared helpers for the quality-gate workflow. Source it; it defines functions only.

# Runner image Java version for a project's Java version. Same rule as RunnerImage.tagFor (RunnerImageTest):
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

# Java version of a checkout: quality.java.version in .quality.yml, else maven.compiler.release of server/pom.xml
# (the default module), else 25 (ConfigService.DEFAULT_JAVA).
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
        v=$(sed -n 's:.*<maven.compiler.release>\([0-9][0-9]*\)</maven.compiler.release>.*:\1:p' "$dir/server/pom.xml" | head -n 1)
    fi
    echo "${v:-25}"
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
