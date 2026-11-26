#!/usr/bin/env bash
# Plain-bash tests for quality-gate/format.sh. No network and no real google-java-format: the download is a file://
# release directory and `java` is a stub that emulates `gjf --dry-run/--replace` (a file is "unformatted" when it
# contains the word BAD). Run: bash quality-gate/ci/test/format-test.sh
# shellcheck disable=SC2016 # the Dockerfile text we grep for contains a literal ${gjf}
set -u
here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
qg=$(cd "$here/../.." && pwd)
fails=0
checks=0
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

ok() { checks=$((checks + 1)); }
bad() { checks=$((checks + 1)); fails=$((fails + 1)); echo "FAIL: $1" >&2; }
assert_eq() { # name expected actual
    if [ "$2" = "$3" ]; then ok; else bad "$1: expected [$2] got [$3]"; fi
}
assert_contains() { # name needle haystack
    case $3 in *"$2"*) ok ;; *) bad "$1: [$2] not in [$3]" ;; esac
}
assert_not_contains() { # name needle haystack
    case $3 in *"$2"*) bad "$1: [$2] unexpectedly in [$3]" ;; *) ok ;; esac
}

sha256_of() {
    if command -v sha256sum > /dev/null 2>&1; then sha256sum "$1" | cut -d' ' -f1; else shasum -a 256 "$1" | cut -d' ' -f1; fi
}

# --- the real pins agree with each other (single source of truth) -------------------------------------------------
gjf=$(sed -n 's/^gjf=//p' "$qg/app/src/main/resources/toolset.properties" | tr -d '\r')
assert_eq "toolset.properties pins gjf as a version" 1 "$(printf '%s' "$gjf" | grep -Ec '^[0-9]+(\.[0-9]+)+$')"
assert_eq "tools.sha256 has the pinned gjf jar" 1 \
    "$(tr -d '\r' < "$qg/runner/tools.sha256" | grep -Ec "^[0-9a-f]{64}  google-java-format-$gjf-all-deps\.jar\$")"
assert_eq "Dockerfile installs gjf from the same files" 1 \
    "$(grep -qF 'google-java-format-${gjf}-all-deps.jar' "$qg/runner/Dockerfile" && echo 1)"

# file:// URL of a directory, in the form the local curl understands (a native curl on Windows needs C:/...).
file_url() {
    if command -v cygpath > /dev/null 2>&1; then echo "file:///$(cygpath -m "$1")"; else echo "file://$1"; fi
}

# --- a sandbox repository with the script, stub pins, a stub release and a stub java ------------------------------
new_repo() { # name -> prints the repo root
    local r=$tmp/$1
    mkdir -p "$r/quality-gate/app/src/main/resources" "$r/quality-gate/runner" "$r/releases/v9.9.9"
    cp "$qg/format.sh" "$r/quality-gate/format.sh"
    printf 'toolset.version=2\ngjf=9.9.9\n' > "$r/quality-gate/app/src/main/resources/toolset.properties"
    printf 'stub jar bytes\n' > "$r/releases/v9.9.9/google-java-format-9.9.9-all-deps.jar"
    printf '%s  google-java-format-9.9.9-all-deps.jar\n' \
        "$(sha256_of "$r/releases/v9.9.9/google-java-format-9.9.9-all-deps.jar")" > "$r/quality-gate/runner/tools.sha256"
    mkdir -p "$r/fakejava/bin"
    cat > "$r/fakejava/bin/java" << 'EOF'
#!/usr/bin/env bash
echo "$*" >> "$FAKE_LOG"
shift 2 # -jar <jar>
dry=0 sec=0 rep=0 files=()
for a in "$@"; do
    case $a in
        --aosp) ;;
        --dry-run) dry=1 ;;
        --set-exit-if-changed) sec=1 ;;
        --replace) rep=1 ;;
        @*) while IFS= read -r l || [ -n "$l" ]; do files+=("$l"); done < "${a#@}" ;;
        *) files+=("$a") ;;
    esac
done
changed=0
for f in "${files[@]}"; do
    if grep -q BAD "$f"; then
        changed=1
        [ "$dry" = 1 ] && echo "$f"
        [ "$rep" = 1 ] && sed -i.bak 's/BAD/GOOD/' "$f" && rm -f "$f.bak"
    fi
done
[ "$changed" = 1 ] && [ "$sec" = 1 ] && exit 1
exit 0
EOF
    chmod +x "$r/fakejava/bin/java"
    mkdir -p "$r/server/src/main/java/a" "$r/server/src/test/java/a" "$r/other/src/main/java/b" "$r/server/target/gen"
    printf 'class Good {}\n' > "$r/server/src/main/java/a/Good.java"
    printf 'class BAD {}\n' > "$r/server/src/main/java/a/Bad.java"
    printf 'class Good {}\n' > "$r/server/src/test/java/a/GoodTest.java"
    printf 'class BAD {}\n' > "$r/other/src/main/java/b/OtherBad.java"
    printf 'class BAD {}\n' > "$r/server/target/gen/Generated.java"
    printf '%s\n' "$r"
}

# Runs format.sh in the repo; sets out (stdout+stderr), rc and the stub's call log.
fmt() { # repo args...
    local r=$1
    shift
    : > "$r/calls.log"
    out=$(cd "$r" && JAVA_HOME="$r/fakejava" FAKE_LOG="$r/calls.log" QG_CACHE_DIR="$r/cache" \
        QG_GJF_BASE_URL="$(file_url "$r/releases")" bash "$r/quality-gate/format.sh" "$@" 2>&1)
    rc=$?
    calls=$(cat "$r/calls.log")
}

# --- check: default module `server`, aosp default, lists offending files, exit 1 ---------------------------------
r=$(new_repo basic)
fmt "$r" check
assert_eq "check exits 1 when a file is unformatted" 1 "$rc"
assert_contains "check lists the offending file" "server/src/main/java/a/Bad.java" "$out"
assert_not_contains "check does not list formatted files" "Good.java" "$out"
assert_not_contains "default module is server only" "OtherBad.java" "$out"
assert_not_contains "target/ is ignored" "Generated.java" "$out"
assert_contains "check points at apply" "quality-gate/format.sh apply" "$out"
assert_contains "aosp is the default style" "--aosp" "$calls"
assert_contains "check is a dry run" "--dry-run --set-exit-if-changed" "$calls"
assert_eq "the jar was downloaded and cached" 1 "$([ -f "$r/cache/google-java-format-9.9.9-all-deps.jar" ] && echo 1 || echo 0)"
assert_eq "check does not touch files" "class BAD {}" "$(cat "$r/server/src/main/java/a/Bad.java")"

# --- cached jar: no second download -------------------------------------------------------------------------------
rm -rf "$r/releases"
fmt "$r" check
assert_eq "cached jar is reused without network" 1 "$rc"

# --- apply --------------------------------------------------------------------------------------------------------
fmt "$r" apply
assert_eq "apply exits 0" 0 "$rc"
assert_contains "apply names the rewritten file" "server/src/main/java/a/Bad.java" "$out"
assert_contains "apply uses --replace" "--replace" "$calls"
assert_eq "apply rewrote the file" "class GOOD {}" "$(cat "$r/server/src/main/java/a/Bad.java")"
assert_eq "apply left other modules alone" "class BAD {}" "$(cat "$r/other/src/main/java/b/OtherBad.java")"
fmt "$r" check
assert_eq "check is clean after apply" 0 "$rc"
assert_contains "clean check says so" "formatted" "$out"

# --- .quality.yml: style and modules -------------------------------------------------------------------------------
r=$(new_repo yml)
printf 'quality:\n  java:\n    modules: [server, other]\n  formatting:\n    enabled: true\n    style: google\n' > "$r/.quality.yml"
fmt "$r" check
assert_eq "yml modules: exit 1" 1 "$rc"
assert_contains "yml modules include server" "server/src/main/java/a/Bad.java" "$out"
assert_contains "yml modules include other" "other/src/main/java/b/OtherBad.java" "$out"
assert_not_contains "style google passes no --aosp" "--aosp" "$calls"

printf 'quality:\n  java:\n    modules:\n      - other\n  formatting:\n    style: aosp\n' > "$r/.quality.yml"
fmt "$r" check
assert_contains "block-list modules" "other/src/main/java/b/OtherBad.java" "$out"
assert_not_contains "block-list modules exclude server" "server/src" "$out"
assert_contains "style aosp passes --aosp" "--aosp" "$calls"

printf 'quality:\n  formatting:\n    style: kr\n' > "$r/.quality.yml"
fmt "$r" check
assert_eq "unknown style exits 2" 2 "$rc"
assert_contains "unknown style is explained" "google or aosp" "$out"

# --- explicit paths ---------------------------------------------------------------------------------------------------
r=$(new_repo paths)
fmt "$r" check server/src/main/java/a/Good.java
assert_eq "path argument: formatted file exits 0" 0 "$rc"
fmt "$r" check other/src
assert_eq "path argument: directory exits 1" 1 "$rc"
assert_contains "path argument: directory lists its file" "other/src/main/java/b/OtherBad.java" "$out"
fmt "$r" check "$r/server/src/main/java/a/Bad.java"
assert_contains "absolute path is shown repo-relative" "  server/src/main/java/a/Bad.java" "$out"
mkdir -p "$r/server/src/main/java/my dir"
printf 'class BAD {}\n' > "$r/server/src/main/java/my dir/Spaced.java"
fmt "$r" check
assert_contains "a path with whitespace is checked too" "server/src/main/java/my dir/Spaced.java" "$out"
fmt "$r" apply
assert_eq "a path with whitespace is applied" "class GOOD {}" "$(cat "$r/server/src/main/java/my dir/Spaced.java")"
fmt "$r" check nope
assert_eq "missing path exits 2" 2 "$rc"

# --- integrity: a jar that does not match the pinned sha256 is never run -------------------------------------------
r=$(new_repo tampered)
printf '0000000000000000000000000000000000000000000000000000000000000000  google-java-format-9.9.9-all-deps.jar\n' \
    > "$r/quality-gate/runner/tools.sha256"
fmt "$r" check
assert_eq "sha256 mismatch exits 2" 2 "$rc"
assert_contains "sha256 mismatch is explained" "sha256" "$out"
assert_eq "the stub java was never run" "" "$calls"
assert_eq "the bad jar is not left in the cache" 0 "$([ -f "$r/cache/google-java-format-9.9.9-all-deps.jar" ] && echo 1 || echo 0)"

# a cached jar that no longer matches is replaced by a fresh verified download
r=$(new_repo stale)
mkdir -p "$r/cache"
printf 'corrupted\n' > "$r/cache/google-java-format-9.9.9-all-deps.jar"
fmt "$r" check
assert_eq "stale cached jar is re-downloaded" 1 "$rc"

# --- usage ----------------------------------------------------------------------------------------------------------
r=$(new_repo usage)
fmt "$r"
assert_eq "no mode exits 2" 2 "$rc"
fmt "$r" fix
assert_eq "unknown mode exits 2" 2 "$rc"

echo "format-test: $((checks - fails))/$checks checks passed"
[ "$fails" -eq 0 ]
