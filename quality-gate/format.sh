#!/usr/bin/env bash
# Format the Java sources of this repository with the same google-java-format the Quality Gate uses.
#
#   quality-gate/format.sh check [path...]    list the files that are not formatted, exit 1 when there are any
#   quality-gate/format.sh apply [path...]    rewrite those files in place
#
# Without paths it covers src/**/*.java of every module listed in .quality.yml (quality.java.modules, default
# `server`). With paths (files or directories, relative to the current directory) it covers the Java files there.
#
# Single source of truth: the version is `gjf` in app/src/main/resources/toolset.properties and the sha256 is in
# runner/tools.sha256 (the files the runner image is built from). The style is quality.formatting.style of
# .quality.yml (google | aosp, default aosp). The jar is downloaded once to ~/.cache/quality-gate, verified, and run
# with the local `java` (Java 17 or newer). Works in Git Bash on Windows, Linux and macOS.
#
# Environment (all optional):
#   QG_CACHE_DIR      where the jar is cached (default ~/.cache/quality-gate)
#   QG_REPO_ROOT      repository root (default: git top level, else the parent of quality-gate/)
#   QG_GJF_BASE_URL   release download base (default https://github.com/google/google-java-format/releases/download)
#
# Exit codes: 0 formatted (check) or done (apply); 1 check found unformatted files; 2 usage or tool error.
set -u

here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
toolset=$here/app/src/main/resources/toolset.properties
shafile=$here/runner/tools.sha256
default_style=aosp
default_modules=server

die() {
    echo "format.sh: $*" >&2
    exit 2
}

usage() {
    echo "usage: quality-gate/format.sh check|apply [path...]" >&2
    exit 2
}

[ $# -ge 1 ] || usage
mode=$1
shift
case $mode in
    check | apply) ;;
    *) usage ;;
esac

# A path as the local java understands it (Git Bash passes POSIX paths to a Windows java).
native_path() {
    if command -v cygpath > /dev/null 2>&1; then
        cygpath -m "$1"
    else
        printf '%s\n' "$1"
    fi
}

sha256_of() {
    if command -v sha256sum > /dev/null 2>&1; then
        sha256sum "$1" | cut -d' ' -f1
    elif command -v shasum > /dev/null 2>&1; then
        shasum -a 256 "$1" | cut -d' ' -f1
    else
        die "neither sha256sum nor shasum is available"
    fi
}

# --- pinned version and checksum ----------------------------------------------------------------------------------
[ -f "$toolset" ] || die "missing $toolset"
[ -f "$shafile" ] || die "missing $shafile"
version=$(sed -n 's/^gjf=//p' "$toolset" | tr -d '\r[:space:]')
[ -n "$version" ] || die "no gjf pin in $toolset"
jar_name=google-java-format-$version-all-deps.jar
expected=$(tr -d '\r' < "$shafile" | awk -v f="$jar_name" '$2 == f { print $1 }')
[ -n "$expected" ] || die "no sha256 for $jar_name in $shafile"

# --- repository root, style, modules ------------------------------------------------------------------------------
root=${QG_REPO_ROOT:-}
if [ -z "$root" ]; then
    root=$(git -C "$here" rev-parse --show-toplevel 2> /dev/null) || root=$(cd "$here/.." && pwd)
fi
root=$(cd "$root" 2> /dev/null && pwd) || die "repository root ${root:-?} does not exist"

# Flattens the YAML subset .quality.yml uses (nested maps, inline [a, b] lists, - item lists) to `dotted.key=value`
# lines; list values are comma-joined.
yaml_flat() {
    awk '
        function trim(s) { gsub(/^[ \t]+|[ \t]+$/, "", s); return s }
        function unquote(s) { s = trim(s); if (s ~ /^".*"$/ || s ~ /^'"'"'.*'"'"'$/) s = substr(s, 2, length(s) - 2); return s }
        function path(n,   i, p) { p = ""; for (i = 1; i <= n; i++) p = p (i > 1 ? "." : "") key[i]; return p }
        {
            line = $0
            sub(/\r$/, "", line)
            sub(/[ \t]+#.*$/, "", line)
            if (line ~ /^[ \t]*(#.*)?$/) next
            match(line, /^[ \t]*/); ind = RLENGTH; text = substr(line, ind + 1)
            if (text ~ /^-[ \t]/ || text == "-") {
                while (depth > 0 && indent[depth] > ind) depth--
                if (depth > 0) { p = path(depth); list[p] = list[p] (list[p] == "" ? "" : ",") unquote(substr(text, 2)); order[p] = 1 }
                next
            }
            pos = index(text, ":")
            if (pos == 0) next
            k = trim(substr(text, 1, pos - 1)); v = trim(substr(text, pos + 1))
            while (depth > 0 && indent[depth] >= ind) depth--
            depth++; indent[depth] = ind; key[depth] = k
            p = path(depth)
            if (v ~ /^\[.*\]$/) {
                v = substr(v, 2, length(v) - 2); n = split(v, parts, ",")
                out = ""
                for (i = 1; i <= n; i++) if (trim(parts[i]) != "") out = out (out == "" ? "" : ",") unquote(parts[i])
                print p "=" out
            } else if (v != "") {
                print p "=" unquote(v)
            }
        }
        END { for (p in list) print p "=" list[p] }
    '
}

style=$default_style
modules=$default_modules
if [ -f "$root/.quality.yml" ]; then
    flat=$(yaml_flat < "$root/.quality.yml")
    s=$(printf '%s\n' "$flat" | sed -n 's/^quality\.formatting\.style=//p' | head -n 1)
    m=$(printf '%s\n' "$flat" | sed -n 's/^quality\.java\.modules=//p' | head -n 1)
    [ -z "$s" ] || style=$s
    [ -z "$m" ] || modules=$m
fi
case $style in
    google) style_flags=() ;;
    aosp) style_flags=(--aosp) ;;
    *) die "quality.formatting.style must be google or aosp, got: $style" ;;
esac

# --- the formatter jar ----------------------------------------------------------------------------------------------
cache=${QG_CACHE_DIR:-$HOME/.cache/quality-gate}
jar=$cache/$jar_name
if [ -f "$jar" ] && [ "$(sha256_of "$jar")" != "$expected" ]; then
    echo "format.sh: cached $jar does not match the pinned sha256, downloading again" >&2
    rm -f "$jar"
fi
if [ ! -f "$jar" ]; then
    command -v curl > /dev/null 2>&1 || die "curl is required to download $jar_name"
    mkdir -p "$cache" || die "cannot create $cache"
    base=${QG_GJF_BASE_URL:-https://github.com/google/google-java-format/releases/download}
    tmp_jar=$(mktemp "$cache/.download-XXXXXX") || die "cannot write to $cache"
    echo "format.sh: downloading $jar_name" >&2
    if ! curl -fsSL --retry 3 -o "$tmp_jar" "$base/v$version/$jar_name"; then
        rm -f "$tmp_jar"
        die "download of $base/v$version/$jar_name failed"
    fi
    if [ "$(sha256_of "$tmp_jar")" != "$expected" ]; then
        rm -f "$tmp_jar"
        die "sha256 of the downloaded $jar_name does not match runner/tools.sha256; refusing to run it"
    fi
    mv "$tmp_jar" "$jar" || die "cannot install $jar"
fi

java_bin=java
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
    java_bin=$JAVA_HOME/bin/java
fi
command -v "$java_bin" > /dev/null 2>&1 || die "java not found; install a JDK (17 or newer) or set JAVA_HOME"

# --- the files ----------------------------------------------------------------------------------------------------
invoked_from=$PWD
cd "$root" || die "cannot enter $root"
files=()
add_tree() { # directory or file, relative to the root or absolute
    local p=$1
    if [ -d "$p" ]; then
        while IFS= read -r f; do files+=("$f"); done < <(find "$p" -type f -name '*.java' ! -path '*/target/*' | LC_ALL=C sort)
    elif [ -f "$p" ]; then
        case $p in *.java) files+=("$p") ;; *) echo "format.sh: skipping non-Java file $p" >&2 ;; esac
    else
        die "no such file or directory: $p"
    fi
}
if [ $# -gt 0 ]; then
    for arg in "$@"; do
        case $arg in
            /* | [A-Za-z]:*) abs=$arg ;;
            *) abs=$invoked_from/$arg ;;
        esac
        # repo-relative when below the root, so the listed paths read the same on every machine
        add_tree "${abs#"$root"/}"
    done
else
    IFS=',' read -r -a mods <<< "$modules"
    for mod in "${mods[@]}"; do
        mod=${mod#./}
        if [ "$mod" = "." ] || [ -z "$mod" ]; then dir=src; else dir=$mod/src; fi
        [ -d "$dir" ] && add_tree "$dir"
    done
fi
if [ ${#files[@]} -eq 0 ]; then
    echo "format.sh: no Java files to format"
    exit 0
fi

# google-java-format splits an @args file on whitespace, so paths with whitespace are passed as arguments.
argsfile=$(mktemp "${TMPDIR:-/tmp}/qg-format-XXXXXX") || die "cannot create a temporary file"
errfile=$(mktemp "${TMPDIR:-/tmp}/qg-format-err-XXXXXX") || die "cannot create a temporary file"
trap 'rm -f "$argsfile" "$errfile"' EXIT
direct=()
for f in "${files[@]}"; do
    case $f in
        *[[:space:]]*) direct+=("$f") ;;
        *) printf '%s\n' "$f" >> "$argsfile" ;;
    esac
done
args=()
[ -s "$argsfile" ] && args+=("@$(native_path "$argsfile")")

run_gjf() { # extra flags...; stdout is gjf's, stderr goes to $errfile
    "$java_bin" -jar "$(native_path "$jar")" ${style_flags[@]+"${style_flags[@]}"} "$@" ${direct[@]+"${direct[@]}"} ${args[@]+"${args[@]}"} 2> "$errfile"
}

changed=$(run_gjf --dry-run --set-exit-if-changed)
rc=$?
changed=$(printf '%s\n' "$changed" | tr -d '\r' | sed 's|\\|/|g' | sed '/^$/d')
if [ -s "$errfile" ] || { [ "$rc" -ne 0 ] && [ "$rc" -ne 1 ]; }; then
    echo "format.sh: google-java-format failed (exit $rc):" >&2
    cat "$errfile" >&2
    exit 2
fi

if [ -z "$changed" ]; then
    echo "All ${#files[@]} Java file(s) are formatted ($style style, google-java-format $version)."
    exit 0
fi
count=$(printf '%s\n' "$changed" | wc -l | tr -d '[:space:]')

if [ "$mode" = check ]; then
    echo "Not formatted ($count of ${#files[@]} file(s), $style style, google-java-format $version):"
    printf '%s\n' "$changed" | sed 's/^/  /'
    echo "Fix them with: quality-gate/format.sh apply"
    exit 1
fi

# apply: rewrite only the files that would change
: > "$argsfile"
direct=()
while IFS= read -r f; do
    case $f in
        *[[:space:]]*) direct+=("$f") ;;
        *) printf '%s\n' "$f" >> "$argsfile" ;;
    esac
done <<< "$changed"
args=()
[ -s "$argsfile" ] && args+=("@$(native_path "$argsfile")")
run_gjf --replace > /dev/null
rc=$?
if [ -s "$errfile" ] || [ "$rc" -ne 0 ]; then
    echo "format.sh: google-java-format failed (exit $rc):" >&2
    cat "$errfile" >&2
    exit 2
fi
echo "Formatted $count file(s) ($style style, google-java-format $version):"
printf '%s\n' "$changed" | sed 's/^/  /'
exit 0
