---
target: Car home screen
total_score: 25
max_score: 40
na_heuristics: 
p0_count: 0
p1_count: 3
target_identity: "file:D:\\Projects\\vehicle-passport\\mobile\\src\\features\\vehicle\\components\\CarHomeScreen.tsx"
target_fingerprint: "sha256:ee18a7bc70dc03a39ecc0ef88d7fff8d42952debdebc32b648d6463b2ca83360"
target_path: "D:\\Projects\\vehicle-passport\\mobile\\src\\features\\vehicle\\components\\CarHomeScreen.tsx"
timestamp: 2026-11-24T19-59-26Z
slug: ures-vehicle-components-carhomescreen-tsx-d4c64723
---
Method: dual-agent (A: design review · B: detector)
Score 25/40 (Nielsen). Detector: 0 findings (web-pattern rules; RN-clean).
P1 History rendered in full inline -> preview last 3 + "See all N records" to /timeline; drop icon-only expand.
P1 Competing actions -> ActionBar primary "Add fuel" + quiet "Add Record"; remove mid button row; Create passport to Passports tab and ... menu.
P1 Copy points to hidden scanning (vehicle.noHistoryBody, look.doneBody) -> rewrite, empty state gets "Add Record".
P2 Fuel row / History section / bell = three looks for one kind of thing -> one group: Deadlines (status) + Fuel.
P3 Stage zone ~60% of first viewport -> caption + Make it yours overlaid on stage; odometer as hero fact; ClaimsBanner first.
Minor: 44pt expand button; overflow menu puts Add a car under destructive item; TimelineItem too dense for home preview.
