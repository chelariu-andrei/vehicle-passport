#!/usr/bin/env bash
# Every backend feature that exposes an HTTP API must have behaviour (Cucumber) coverage:
#   server/src/main/java/com/vehiclepassport/server/<feature>/api/*Resource.java
# requires at least one .feature file with at least one Scenario under
#   server/src/integration-test/resources/features/<feature>/
# Prints a markdown table (for the job summary) and exits 1 when a feature has no scenario.
set -uo pipefail

root=${1:-server}
main="$root/src/main/java/com/vehiclepassport/server"
features="$root/src/integration-test/resources/features"
missing=0

echo "| Feature | Resources | Feature files | Scenarios | Result |"
echo "|---|---|---|---|---|"
for api in "$main"/*/api; do
  [ -d "$api" ] || continue
  feature=$(basename "$(dirname "$api")")
  resources=$(find "$api" -maxdepth 1 -name '*Resource.java' | wc -l)
  [ "$resources" -gt 0 ] || continue
  files=0
  scenarios=0
  if [ -d "$features/$feature" ]; then
    files=$(find "$features/$feature" -name '*.feature' | wc -l)
    scenarios=$(find "$features/$feature" -name '*.feature' -print0 | xargs -0 -r cat | grep -cE '^\s*(Scenario|Scenario Outline):' || true)
  fi
  if [ "$scenarios" -gt 0 ]; then result="ok"; else result="MISSING"; missing=1; fi
  echo "| $feature | $resources | $files | $scenarios | $result |"
done

if [ "$missing" -ne 0 ]; then
  echo
  echo "Every feature with a *Resource needs at least one Cucumber scenario under $features/<feature>/." >&2
  exit 1
fi
