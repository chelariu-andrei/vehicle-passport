#!/usr/bin/env bash
# post-check-run.sh <check-dir> <owner/repo> <head-sha> <gate-exit-code>
# Publishes the Check run prepared by `quality-gate ci` (out/check): POST create, PATCH each update-<n> in numeric
# order, PATCH final last. final.json is the completion marker; without it nothing is posted.
#
# The check-dir was written by the gate container, which also ran the PR's Maven build (same uid as the CLI), so its
# files are UNTRUSTED. Nothing from them is sent as-is: every request body is rebuilt here with jq from validated
# fields only (unknown keys dropped, wrong types replaced or dropped, lengths capped). The check name, head_sha,
# status and conclusion never come from the files: name is fixed, head_sha is argument 3, and the conclusion is
# derived from argument 4, the gate's exit code as the workflow saw it (0 success; 3, 4 neutral; anything else,
# including a missing or non-numeric code, failure). At most 10 update files with 50 annotations each (500 total).
#
# The job exit code, not this script, is the gate: any API or payload failure is a ::warning and exit 0.
# DRY_RUN=1 prints the calls and their bodies instead of sending them. Needs GH_TOKEN (checks: write) otherwise.
set -u

CHECK_NAME="Quality Gate (CI)"
MAX_UPDATES=10
MAX_ANNOTATIONS=50

# One line, no workflow-command syntax (::) from API/stderr text, bounded length.
warn() {
    local m="$*"
    m=${m//$'\r'/ }
    m=${m//$'\n'/ }
    m=${m//::/: :}
    printf '::warning::post-check-run: %s\n' "${m:0:300}"
}

if [ "$#" -ne 4 ]; then
    warn "usage: post-check-run.sh <check-dir> <owner/repo> <head-sha> <gate-exit-code>"
    exit 0
fi
dir=$1 repo=$2 sha=$3 rc=$4

case $sha in
    *[!0-9a-f]* | '')
        warn "head sha is not a lowercase hex commit id; Check run not posted"
        exit 0
        ;;
esac
if [ "${#sha}" -ne 40 ]; then
    warn "head sha is not a 40-character commit id; Check run not posted"
    exit 0
fi
case $rc in
    0) conclusion=success ;;
    3 | 4) conclusion=neutral ;;
    *) conclusion=failure ;;
esac

if ! command -v jq > /dev/null 2>&1; then
    warn "jq not found; Check run not posted"
    exit 0
fi
if [ ! -f "$dir/final.json" ] || [ ! -f "$dir/create.json" ]; then
    warn "no complete check payload set in $dir (create.json/final.json); Check run not posted"
    exit 0
fi

# jq definitions shared by every body. out: {title, summary} from .output, strings only, capped.
# ann: one annotation with only the documented keys, validated; invalid ones are dropped.
# shellcheck disable=SC2016 # jq variables, not shell expansions
JQ_DEFS='
def s($n): if type == "string" then .[0:$n] else null end;
def line: if type == "number" and . >= 1 and . < 1000000000 and . == floor then . else null end;
def output_obj: (if type == "object" then .output else null end) | if type == "object" then . else {} end;
def out: output_obj | {title: ((.title | s(255)) // $name), summary: ((.summary | s(60000)) // $name)};
def ann:
  if type != "object" then empty else
    {path: (.path | s(1024)), start_line: (.start_line | line), end_line: (.end_line | line),
     annotation_level: (if (.annotation_level | type) == "string"
                           and (.annotation_level | IN("notice", "warning", "failure"))
                        then .annotation_level else "warning" end),
     title: (.title | s(255)), message: (.message | s(4000))}
    | select(.path != null and .path != "" and .start_line != null and .message != null and .message != "")
    | .end_line = ([(.end_line // .start_line), .start_line] | max)
    | if .title == null then del(.title) else . end
  end;
'

# body <kind> <file>: prints the rebuilt request body (one line) or fails.
body() {
    local kind=$1 file=$2
    case $kind in
        create)
            jq -ce --arg name "$CHECK_NAME" --arg sha "$sha" "$JQ_DEFS"'
                {name: $name, head_sha: $sha, status: "in_progress", output: out}' "$file"
            ;;
        update)
            jq -c --arg name "$CHECK_NAME" --argjson max "$MAX_ANNOTATIONS" "$JQ_DEFS"'
                (output_obj.annotations | if type == "array" then [.[] | ann][0:$max] else [] end) as $a
                | if ($a | length) == 0 then empty else {output: (out + {annotations: $a})} end' "$file"
            ;;
        final)
            jq -ce --arg name "$CHECK_NAME" --arg conclusion "$conclusion" "$JQ_DEFS"'
                {status: "completed", conclusion: $conclusion, output: out}' "$file"
            ;;
    esac
}

updates=()
while IFS= read -r f; do
    updates+=("$f")
done < <(
    for f in "$dir"/update-*.json; do
        [ -f "$f" ] || continue
        n=${f##*/update-}
        n=${n%.json}
        case $n in '' | *[!0-9]* | ?????????*) continue ;; esac
        printf '%010d %s\n' "$((10#$n))" "$f"
    done | sort | cut -d' ' -f2- | head -n "$MAX_UPDATES"
)

create_body=$(body create "$dir/create.json" 2> /dev/null) || {
    warn "create.json is not a valid payload; Check run not posted"
    exit 0
}
final_body=$(body final "$dir/final.json" 2> /dev/null) || {
    warn "final.json is not a valid payload; Check run not posted"
    exit 0
}
update_names=()
update_bodies=()
for f in "${updates[@]}"; do
    b=$(body update "$f" 2> /dev/null) || {
        warn "${f##*/} is not a valid payload; skipped"
        continue
    }
    [ -n "$b" ] || continue
    update_names+=("${f##*/}")
    update_bodies+=("$b")
done

if [ "${DRY_RUN:-}" = 1 ]; then
    echo "POST /repos/$repo/check-runs create.json (head $sha)"
    printf '  body: %s\n' "$create_body"
    for i in "${!update_names[@]}"; do
        echo "PATCH /repos/$repo/check-runs/<id> ${update_names[$i]}"
        printf '  body: %s\n' "${update_bodies[$i]}"
    done
    echo "PATCH /repos/$repo/check-runs/<id> final.json"
    printf '  body: %s\n' "$final_body"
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
id=$(printf '%s' "$create_body" | gh api -X POST "repos/$repo/check-runs" --input - --jq .id 2> "$err") || id=""
case $id in '' | *[!0-9]*)
    warn "creating the Check run failed; not posted: $(cat "$err")"
    exit 0
    ;;
esac
update_names+=(final.json)
update_bodies+=("$final_body")
for i in "${!update_names[@]}"; do
    if ! printf '%s' "${update_bodies[$i]}" | gh api -X PATCH "repos/$repo/check-runs/$id" --input - > /dev/null 2> "$err"; then
        warn "updating Check run $id with ${update_names[$i]} failed; it may be left in progress (the job exit code is the gate): $(cat "$err")"
        exit 0
    fi
done
echo "Check run $id posted ($sha, $conclusion)"
exit 0
