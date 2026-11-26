#!/usr/bin/env bash
# Plain-bash tests for quality-gate/ci/*.sh. Run: bash quality-gate/ci/test/ci-scripts-test.sh
# shellcheck disable=SC2016
set -u
here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
ci=$(cd "$here/.." && pwd)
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

# --- version mapping: same cases as RunnerImageTest (tagFor) -----------------------------------------------------
# shellcheck source=quality-gate/ci/lib.sh
. "$ci/lib.sh" 2>/dev/null || bad "lib.sh is missing"
if declare -F runner_java_for >/dev/null; then
    for pair in 7:none 8:21 11:21 17:21 21:21 22:25 25:25 26:none; do
        v=${pair%%:*} want=${pair##*:}
        got=$(runner_java_for "$v" 2>/dev/null) && rc=0 || rc=$?
        if [ "$want" = none ]; then
            assert_eq "runner_java_for $v fails" 1 "$([ "$rc" -ne 0 ] && echo 1 || echo 0)"
        else
            assert_eq "runner_java_for $v" "$want" "$got"
        fi
    done
    got=$(runner_java_for abc 2>/dev/null) && rc=0 || rc=$?
    assert_eq "runner_java_for non-numeric fails" 1 "$([ "$rc" -ne 0 ] && echo 1 || echo 0)"
else
    bad "runner_java_for is not defined"
fi

# --- java version detection from a checkout ----------------------------------------------------------------------
if declare -F qg_java_version >/dev/null; then
    mkdir -p "$tmp/c1" "$tmp/c2/server" "$tmp/c3"
    printf 'quality:\n  java:\n    version: 22\n' > "$tmp/c1/.quality.yml"
    printf '<project><properties><maven.compiler.release>21</maven.compiler.release></properties></project>' > "$tmp/c2/server/pom.xml"
    assert_eq "yml java version" 22 "$(qg_java_version "$tmp/c1")"
    assert_eq "pom release fallback" 21 "$(qg_java_version "$tmp/c2")"
    assert_eq "default" 25 "$(qg_java_version "$tmp/c3")"
else
    bad "qg_java_version is not defined"
fi

# --- relevance.sh ------------------------------------------------------------------------------------------------
repo=$tmp/repo
git init -q "$repo"
git -C "$repo" config core.autocrlf false
git -C "$repo" config user.email t@example.com
git -C "$repo" config user.name t
mkdir -p "$repo"
echo a > "$repo/README.md"; echo p > "$repo/.keep"
git -C "$repo" add -A && git -C "$repo" commit -qm base
base=$(git -C "$repo" rev-parse HEAD)
relevance() { # path -> true|false
    mkdir -p "$(dirname "$repo/$1")"
    echo x >> "$repo/$1"
    git -C "$repo" add -A && git -C "$repo" commit -qm "touch $1" > /dev/null
    (cd "$repo" && bash "$ci/relevance.sh" "$base" HEAD 2>&1)
    git -C "$repo" reset -q --hard "$base"
}
assert_eq "relevance server" true "$(relevance server/x.java)"
assert_eq "relevance mobile" false "$(relevance mobile/a.ts)"
assert_eq "relevance .quality.yml" true "$(relevance .quality.yml)"
assert_eq "relevance quality-gate" true "$(relevance quality-gate/app/Foo.java)"
assert_eq "relevance workflow" true "$(relevance .github/workflows/quality-gate.yml)"
assert_eq "relevance other workflow" false "$(relevance .github/workflows/mobile.yml)"
assert_eq "relevance docs" false "$(relevance docs/a.md)"
assert_eq "relevance lookalike dir" false "$(relevance server-notes/a.md)"
mkdir -p "$repo/server" "$repo/mobile"; echo y >> "$repo/server/a.java"; echo z >> "$repo/mobile/b.ts"
git -C "$repo" add -A && git -C "$repo" commit -qm both
assert_eq "relevance mixed" true "$(cd "$repo" && bash "$ci/relevance.sh" "$base" HEAD)"
mkdir -p "$repo/server"; git -C "$repo" mv README.md server/README.md
git -C "$repo" commit -qm mv
assert_eq "relevance rename into server" true "$(cd "$repo" && bash "$ci/relevance.sh" "$base" HEAD)"
(cd "$repo" && bash "$ci/relevance.sh" "$base" nonexistent-ref > /dev/null 2>&1) && rc=0 || rc=$?
assert_eq "relevance bad ref fails" 1 "$([ "$rc" -ne 0 ] && echo 1 || echo 0)"

# --- post-check-run.sh -------------------------------------------------------------------------------------------
chk=$tmp/check
mkdir -p "$chk"
echo '{"name":"Quality Gate (CI)"}' > "$chk/create.json"
for n in 1 2 3 10; do echo "{\"n\":$n}" > "$chk/update-$n.json"; done
echo '{"status":"completed"}' > "$chk/final.json"
dry=$(DRY_RUN=1 bash "$ci/post-check-run.sh" "$chk" o/r abc123 2>&1) && rc=0 || rc=$?
assert_eq "dry run exit" 0 "$rc"
order=$(printf '%s\n' "$dry" | sed -n 's/.*\(create\|update-[0-9]*\|final\)\.json.*/\1/p' | paste -sd, -)
assert_eq "call order (numeric)" "create,update-1,update-2,update-3,update-10,final" "$order"
assert_contains "dry run POST" "POST /repos/o/r/check-runs" "$dry"
assert_contains "dry run PATCH" "PATCH /repos/o/r/check-runs/" "$dry"

nt=$(env -u GH_TOKEN bash "$ci/post-check-run.sh" "$chk" o/r abc123 2>&1) && rc=0 || rc=$?
assert_eq "no token exit" 0 "$rc"
assert_contains "no token warning" "::warning" "$nt"

mkdir -p "$tmp/empty"
ne=$(DRY_RUN=1 bash "$ci/post-check-run.sh" "$tmp/empty" o/r abc123 2>&1) && rc=0 || rc=$?
assert_eq "missing create.json exit" 0 "$rc"
assert_contains "missing create.json warning" "::warning" "$ne"

mkdir -p "$tmp/nofinal"
cp "$chk/create.json" "$tmp/nofinal/"
nf=$(DRY_RUN=1 bash "$ci/post-check-run.sh" "$tmp/nofinal" o/r abc123 2>&1) && rc=0 || rc=$?
assert_eq "incomplete set exit" 0 "$rc"
assert_contains "incomplete set warning (no final.json)" "::warning" "$nf"

# API failure: stderr text is in the warning, on one line, without workflow-command syntax; exit 0.
mkdir -p "$tmp/fakebin"
printf '#!/bin/sh\nprintf "boom ::error::injected\nsecond line\n" >&2\nexit 1\n' > "$tmp/fakebin/gh"
chmod +x "$tmp/fakebin/gh"
fw=$(PATH="$tmp/fakebin:$PATH" GH_TOKEN=x bash "$ci/post-check-run.sh" "$chk" o/r abc123 2>&1) && rc=0 || rc=$?
assert_eq "gh failure exit" 0 "$rc"
assert_contains "gh failure includes stderr" "boom" "$fw"
assert_eq "gh failure warning is one line" 1 "$(printf '%s\n' "$fw" | wc -l | tr -d ' ')"
assert_eq "gh failure no injected command" 0 "$(printf '%s' "$fw" | grep -c '::error::')"

# --- workflow isolation (grep-based) -----------------------------------------------------------------------------
wf=$ci/../../.github/workflows/quality-gate.yml
if [ -f "$wf" ]; then
    run_line=$(grep -n '^ *docker run ' "$wf" | head -n 1 | cut -d: -f1)
    after=$(tail -n "+$run_line" "$wf")
    assert_eq "no script runs from \$SRC after docker run" 0 "$(printf '%s\n' "$after" | grep -c 'SRC/quality-gate/ci')"
    assert_eq "no git after docker run" 0 "$(printf '%s\n' "$after" | grep -cE '^[^#]*\bgit (-C [^ ]+ )?[a-z]')"
    assert_eq "head checkout is never mounted" 0 "$(grep -c -- '-v "\$PWD' "$wf")"
    assert_eq "base worktree is never mounted" 0 "$(grep -c 'cd \.\. && pwd)/base:' "$wf")"
    assert_eq "publish uses the pre-copied script" 1 "$(grep -c 'qg-scripts/post-check-run.sh' "$wf")"
    assert_eq "merge_group trigger present" 1 "$(grep -c '^  merge_group:' "$wf")"
else
    bad "workflow file missing"
fi

# --- export: ignores the tree's own .gitattributes, drops .git, keeps symlinks as links ----------------------------
if declare -F qg_export_tree >/dev/null; then
    ex=$tmp/exrepo
    git init -q "$ex"
    git -C "$ex" config core.autocrlf false
    printf '* export-ignore\n' > "$ex/.gitattributes"
    mkdir -p "$ex/server/sub"
    echo 'class A {}' > "$ex/server/sub/A.java"
    echo '$Format:%H$' > "$ex/server/stamp.txt"
    ln -s A.java "$ex/server/sub/link" 2>/dev/null || true
    git -C "$ex" add -A && git -C "$ex" commit -qm x
    qg_export_tree "$ex" "$tmp/exdest"
    assert_eq "export keeps export-ignored file" 1 "$([ -f "$tmp/exdest/server/sub/A.java" ] && echo 1 || echo 0)"
    assert_eq "export is not subst-expanded" '$Format:%H$' "$(cat "$tmp/exdest/server/stamp.txt")"
    assert_eq "export drops .git" 0 "$([ -e "$tmp/exdest/.git" ] && echo 1 || echo 0)"
    if [ -L "$ex/server/sub/link" ]; then
        assert_eq "export keeps symlinks as links" 1 "$([ -L "$tmp/exdest/server/sub/link" ] && echo 1 || echo 0)"
    fi
    # Sanity of the premise: git archive would have dropped everything.
    assert_eq "premise: git archive honours export-ignore" 0 "$(git -C "$ex" archive HEAD | tar -t | grep -c 'A.java')"
else
    bad "qg_export_tree is not defined"
fi
if [ -f "$wf" ]; then
    assert_eq "workflow never runs git archive" 0 "$(grep -v '^ *#' "$wf" | grep -c 'git .*archive')"
    assert_eq "workflow exports head with qg_export_tree" 1 "$(grep -c 'qg_export_tree "\$PWD" "\$work/head"' "$wf")"
fi

echo "ci-scripts-test: $((checks - fails))/$checks checks passed"
[ "$fails" -eq 0 ]
