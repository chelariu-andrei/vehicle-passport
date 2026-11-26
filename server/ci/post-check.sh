#!/usr/bin/env bash
# Publishes a report as its own Check run, so it shows in the "Checks" tab of the pull request.
#   post-check.sh <check-name> <conclusion> <title> <summary.md> [annotations.json]
# Env: GH_TOKEN (checks: write), GITHUB_REPOSITORY, HEAD_SHA. DRY_RUN=1 prints the payload instead of sending.
# annotations.json: [{"path","start_line","end_line","annotation_level","title","message"}]; the first 50 are sent.
# An API failure is only a warning: the job result, not this report, is what gates.
set -uo pipefail

name=${1:?check name}
conclusion=${2:?conclusion}
title=${3:?title}
summary_file=${4:?summary file}
annotations_file=${5:-}

case $conclusion in
  success|failure|neutral|cancelled|skipped|timed_out) ;;
  *) conclusion=neutral ;;
esac

ann='[]'
if [ -n "$annotations_file" ] && [ -s "$annotations_file" ]; then
  ann=$(jq -c '.[0:50]' "$annotations_file")
fi

payload=$(jq -n \
  --arg name "$name" --arg sha "${HEAD_SHA:-}" --arg conclusion "$conclusion" --arg title "$title" \
  --rawfile summary "$summary_file" --argjson ann "$ann" \
  '{name:$name, head_sha:$sha, status:"completed", conclusion:$conclusion,
    output:{title:$title, summary:($summary[0:60000]), annotations:$ann}}')

if [ "${DRY_RUN:-}" = 1 ]; then
  echo "$payload"
  exit 0
fi
if [ -z "${GH_TOKEN:-}" ] || [ -z "${HEAD_SHA:-}" ]; then
  echo "::warning::$name: no token or head sha, the report is only in the job summary."
  exit 0
fi
if ! echo "$payload" | gh api -X POST "repos/${GITHUB_REPOSITORY}/check-runs" --input - >/dev/null; then
  echo "::warning::$name: could not publish the Check run, the report is only in the job summary."
fi
exit 0
