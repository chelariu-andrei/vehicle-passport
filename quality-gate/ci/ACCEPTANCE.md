# Manual acceptance (CI integration)

Needs a real GitHub run. Status of every item: **not executed**. Record results in the PR description.

- [ ] (a) Not executed. PR adding one Checkstyle `MethodLength` violation and one ArchUnit violation in `server/`:
  the `quality-gate` check (job name; may display as `quality-gate / quality-gate`) fails; step summary and
  `Quality Gate (CI)` Check list exactly those two NEW findings with annotations.
- [ ] (b) Not executed. PR touching only `mobile/**`: green with the "no Java changes" notice and no Check run.
- [ ] (c) Not executed. PR from a fork: job green (exit 4) with a `::notice`, nothing analyzed, no Check run.
- [ ] (d) Not executed. Re-run the same PR twice: identical `report.json` fingerprints.
- [ ] (e) Not executed (informational). Cold run <= 20 min, warm run <= 10 min.
- [ ] (f) Not executed. The bootstrap PR itself passes ungated with the notice "bootstrap, no quality-gate/ in the base
  commit; nothing analyzed, check passes" and no Check run (nothing is built; there is no `bootstrap:` report line).
- [ ] (g) Not executed. After the gate is on the base branch, a PR branched from a commit before it fails in "Detect
  bootstrap" with "rebase onto (or merge) <base>".
- [ ] (h) Not executed. A PR that sets `<checkstyle.skip>true</checkstyle.skip>` in `server/pom.xml` still gets a
  Checkstyle report (or, if the tool produces none, the gate reports ERROR).
