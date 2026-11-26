#!/usr/bin/env bash
# relevance.sh <base> <head>: prints "true" when a changed path can affect the gate, else "false".
# Relevant: server/**, contracts/**, quality-gate/**, .quality.yml, .github/workflows/quality-gate.yml.
# A required check must always report, so the workflow never filters by paths; it asks this script instead.
set -euo pipefail
[ "$#" -eq 2 ] || { echo "usage: relevance.sh <base> <head>" >&2; exit 2; }
# --no-renames: a file moved out of (or into) a relevant directory lists both paths.
paths=$(git diff --name-only --no-renames -z "$1" "$2" | tr '\0' '\n')
result=false
while IFS= read -r p; do
    case $p in
        server/* | contracts/* | quality-gate/* | .quality.yml | .github/workflows/quality-gate.yml)
            result=true
            break
            ;;
    esac
done <<< "$paths"
echo "$result"
