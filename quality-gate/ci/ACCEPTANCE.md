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
- [ ] (i) Not executed. Slice 2 enabled by the repo-root `.quality.yml` (formatting, dependencies, contracts; applies
  only after it is merged, config comes from the merge-base). First PR after that merge, three small PRs or one with
  three commits, each expected result is a NEW finding in the report and the Check run:
  (i1) an unformatted Java file under `server/src` gives a `NotFormatted` FORMATTING finding (MINOR, so it does not fail
  the gate at `fail_on: MAJOR`; set `fail_on: MINOR` to see it fail);
  (i2) a dependency pinned to a known vulnerable version in `server/pom.xml` (for example
  `org.apache.logging.log4j:log4j-core:2.14.1`) gives DEPENDENCY findings (CRITICAL `GHSA-jfh8-c2jp-5v3q`) and the gate
  FAILS (DEPENDENCY gates outside the diff); a PR that touches no dependency stays green when a new advisory
  is published for an existing one (EXISTING, not NEW);
  (i3) renaming a path or removing a required response property in `contracts/openapi.yaml` gives a CONTRACT finding
  (CRITICAL for ERR) and the gate FAILS; an additive change gives none.
- [ ] (j) Not executed. The first PR after slice 2 is enabled: the whole `server/` baseline (about 500 unformatted files,
  the known dependency advisories) is EXISTING, so the gate is green; check the `Quality Gate (CI)` summary lists
  FORMATTING, DEPENDENCY and CONTRACT as measured and TESTING as not measured. Check the job reaches `osv.dev` from the
  hosted runner (a blocked network fails the DEPENDENCY analysis closed with an ERROR).
- [ ] (k) Not executed. A PR that adds `contracts/openapi.yaml` where none existed in the base, or that deletes it:
  the first is skipped with the note "contract check skipped: ... does not exist in the base", the second is a CRITICAL
  `ContractRemoved` finding.
- [ ] (l) Not executed. A PR that only changes `contracts/openapi.yaml` runs the gate (it is relevant through
  `contracts/**`), it does not skip with the "no changes under ..." notice.
