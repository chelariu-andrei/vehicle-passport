"""Markdown summary of JUnit XML reports.  Usage: junit-summary.py <reports-dir> <heading> [annotations.json]

Prints counts, a table per test class and the failing tests; optionally writes one annotation per failure.
"""
import glob
import json
import sys
import xml.etree.ElementTree as ET

directory, heading = sys.argv[1], sys.argv[2]
annotations_path = sys.argv[3] if len(sys.argv) > 3 else None

rows, failures = [], []
total = bad = errors = skipped = 0
for path in sorted(glob.glob(f"{directory}/TEST-*.xml")):
    root = ET.parse(path).getroot()
    t, f, e, s = (int(root.get(k, 0)) for k in ("tests", "failures", "errors", "skipped"))
    total, bad, errors, skipped = total + t, bad + f, errors + e, skipped + s
    name = root.get("name", path).rsplit(".", 1)[-1]
    rows.append((name, t, f + e, s, float(root.get("time", 0))))
    for case in root.findall("testcase"):
        problem = case.find("failure")
        problem = problem if problem is not None else case.find("error")
        if problem is not None:
            failures.append((root.get("name", ""), case.get("name", ""), (problem.get("message") or "")[:300]))

print(f"### {heading}\n")
if not rows:
    print("No test reports were produced.")
else:
    print(f"**{total} tests**: {total - bad - errors - skipped} passed, {bad + errors} failed, {skipped} skipped\n")
    print("| Test class | Tests | Failed | Skipped | Time (s) |\n|---|---|---|---|---|")
    for name, t, f, s, secs in sorted(rows, key=lambda r: (-r[2], r[0])):
        print(f"| {name} | {t} | {f} | {s} | {secs:.1f} |")
    if failures:
        print("\n**Failing tests**\n")
        for cls, test, msg in failures[:20]:
            print(f"- `{cls.rsplit('.', 1)[-1]}.{test}`: {msg.splitlines()[0] if msg else ''}")

if annotations_path:
    out = []
    for cls, test, msg in failures[:50]:
        base = cls.split("$")[0].replace(".", "/")
        out.append({"path": f"server/src/{'integration-test' if cls.endswith('IT') else 'test'}/java/{base}.java",
                    "start_line": 1, "end_line": 1, "annotation_level": "failure",
                    "title": f"Failing test {test}", "message": msg or "test failed"})
    json.dump(out, open(annotations_path, "w"))
sys.exit(0)
