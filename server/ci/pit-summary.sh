#!/usr/bin/env bash
# Markdown summary of a PIT report. Usage: pit-summary.sh <mutations.xml> <threshold-percent>
# Prints counts, mutation score (killed / all mutants) and the first surviving mutants.
# Exits 1 when the score is below the threshold (0 disables the check).
set -uo pipefail

report=${1:?mutations.xml}
threshold=${2:-0}

if [ ! -s "$report" ]; then
  echo "No PIT report was produced."
  exit 1
fi

python3 - "$report" "$threshold" <<'PY'
import sys
import xml.etree.ElementTree as ET

report, threshold = sys.argv[1], float(sys.argv[2])
mutants = ET.parse(report).getroot().findall("mutation")
by_status = {}
for m in mutants:
    by_status[m.get("status")] = by_status.get(m.get("status"), 0) + 1
total = len(mutants)
killed = by_status.get("KILLED", 0) + by_status.get("TIMED_OUT", 0)
score = 100.0 * killed / total if total else 100.0

print("| Mutants | Killed | Survived | No coverage | Other | Mutation score |")
print("|---|---|---|---|---|---|")
survived = by_status.get("SURVIVED", 0)
nocov = by_status.get("NO_COVERAGE", 0)
print(f"| {total} | {killed} | {survived} | {nocov} | {total - killed - survived - nocov} | **{score:.0f}%** |")
print()

alive = [m for m in mutants if m.get("status") == "SURVIVED"]
if alive:
    print(f"Surviving mutants (first {min(len(alive), 15)} of {len(alive)}): a test runs this line but would not notice the change.")
    print()
    print("| File | Line | Mutation |")
    print("|---|---|---|")
    for m in alive[:15]:
        f = m.findtext("sourceFile", "?")
        line = m.findtext("lineNumber", "?")
        desc = (m.findtext("description", "") or "").replace("|", "\\|").replace("\n", " ")
        print(f"| `{f}` | {line} | {desc} |")
    print()

if threshold > 0:
    ok = score >= threshold
    print(f"Threshold {threshold:.0f}%: {'met' if ok else 'NOT met'}.")
    sys.exit(0 if ok else 1)
PY
