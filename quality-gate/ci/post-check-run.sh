#!/usr/bin/env bash
# post-check-run.sh <check-dir> <owner/repo> <head-sha>
# Publishes the Check run prepared by `quality-gate ci` (out/check): POST create.json, PATCH update-<n>.json in numeric
# order, PATCH final.json last. final.json is the completion marker; without it nothing is posted.
# The job exit code, not this script, is the gate: any API failure is a ::warning and exit 0.
# DRY_RUN=1 prints the calls instead of sending them. Needs GH_TOKEN (checks: write) otherwise.
set -u
if [ "$#" -ne 3 ]; then
    echo "::warning::post-check-run: usage: post-check-run.sh <check-dir> <owner/repo> <head-sha>"
    exit 0
fi
dir=$1 repo=$2 sha=$3

# One line, no workflow-command syntax (::) from API/stderr text, bounded length.
warn() {
    local m="$*"
    m=${m//$'\r'/ }
    m=${m//$'\n'/ }
    m=${m//::/: :}
    printf '::warning::post-check-run: %s\n' "${m:0:300}"
}

if [ ! -f "$dir/final.json" ] || [ ! -f "$dir/create.json" ]; then
    warn "no complete check payload set in $dir (create.json/final.json); Check run not posted"
    exit 0
fi

updates=()
while IFS= read -r f; do
    updates+=("$f")
done < <(
    for f in "$dir"/update-*.json; do
        [ -f "$f" ] || continue
        n=${f##*/update-}
        n=${n%.json}
        case $n in '' | *[!0-9]*) continue ;; esac
        printf '%010d %s\n' "$((10#$n))" "$f"
    done | sort | cut -d' ' -f2-
)

if [ "${DRY_RUN:-}" = 1 ]; then
    echo "POST /repos/$repo/check-runs create.json (head $sha)"
    for f in "${updates[@]}"; do
        echo "PATCH /repos/$repo/check-runs/<id> ${f##*/}"
    done
    echo "PATCH /repos/$repo/check-runs/<id> final.json"
    exit 0
fi

if [ -z "${GH_TOKEN:-}" ]; then
    warn "GH_TOKEN is not set; Check run not posted"
    exit 0
fi
if ! command -v gh > /dev/null 2>&1; then
    warn "gh CLI not found; Check run not posted"
    exit 0
fi

err=$(mktemp) || { warn "mktemp failed; Check run not posted"; exit 0; }
trap 'rm -f "$err"' EXIT
id=$(gh api -X POST "repos/$repo/check-runs" --input "$dir/create.json" --jq .id 2> "$err") || id=""
case $id in '' | *[!0-9]*)
    warn "creating the Check run failed; not posted: $(cat "$err")"
    exit 0
    ;;
esac
for f in "${updates[@]}" "$dir/final.json"; do
    if ! gh api -X PATCH "repos/$repo/check-runs/$id" --input "$f" > /dev/null 2> "$err"; then
        warn "updating Check run $id with ${f##*/} failed; it may be left in progress (the job exit code is the gate): $(cat "$err")"
        exit 0
    fi
done
echo "Check run $id posted ($sha)"
exit 0
