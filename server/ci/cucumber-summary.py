"""Markdown summary of a Cucumber JSON report.  Usage: cucumber-summary.py <cucumber.json> [annotations.json]

One row per feature (scenarios passed / failed / other), then the failing scenarios.
"""
import json
import os
import sys

path = sys.argv[1]
annotations_path = sys.argv[2] if len(sys.argv) > 2 else None

print("### Behaviour scenarios\n")
if not os.path.exists(path):
    print("No Cucumber report was produced.")
    sys.exit(0)

features, failed_list = [], []
for feature in json.load(open(path)):
    ok = bad = other = 0
    for el in feature.get("elements", []):
        if el.get("type") == "background":
            continue
        statuses = [s.get("result", {}).get("status") for s in el.get("steps", [])]
        if any(s == "failed" for s in statuses):
            bad += 1
            failed_list.append((feature.get("uri", ""), el.get("line", 1), el.get("name", "")))
        elif statuses and all(s == "passed" for s in statuses):
            ok += 1
        else:
            other += 1
    features.append((feature.get("name") or feature.get("uri", "?"), feature.get("uri", ""), ok, bad, other))

total_ok = sum(f[2] for f in features)
total_bad = sum(f[3] for f in features)
total_other = sum(f[4] for f in features)
print(f"**{total_ok + total_bad + total_other} scenarios**: {total_ok} passed, {total_bad} failed, "
      f"{total_other} skipped or undefined\n")
print("| Feature | Passed | Failed | Other |\n|---|---|---|---|")
for name, _uri, ok, bad, other in sorted(features, key=lambda f: (-f[3], f[0])):
    print(f"| {name} | {ok} | {bad} | {other} |")
if failed_list:
    print("\n**Failing scenarios**\n")
    for uri, line, name in failed_list[:20]:
        print(f"- `{uri}:{line}` {name}")

if annotations_path:
    json.dump([{"path": "server/src/integration-test/resources/" + uri.replace("classpath:", ""),
                "start_line": int(line), "end_line": int(line), "annotation_level": "failure",
                "title": "Failing scenario", "message": name}
               for uri, line, name in failed_list[:50]], open(annotations_path, "w"))
