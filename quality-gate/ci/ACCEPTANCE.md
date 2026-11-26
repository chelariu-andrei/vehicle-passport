# Manual acceptance (CI integration)

Needs a real GitHub run. Status of every item: **not executed**. Record results in the PR description.

- [ ] (a) Not executed. PR adding one Checkstyle `MethodLength` violation and one ArchUnit violation in `server/`:
  `quality-gate / gate` fails; step summary and `Quality Gate (CI)` Check list exactly those two NEW findings with annotations.
- [ ] (b) Not executed. PR touching only `mobile/**`: green with the "no Java changes" notice and no Check run.
- [ ] (c) Not executed. PR from a fork: job green (exit 4), no Check run, `::warning` annotations only.
- [ ] (d) Not executed. Re-run the same PR twice: identical `report.json` fingerprints.
- [ ] (e) Not executed (informational). Cold run <= 20 min, warm run <= 10 min.
- [ ] (f) Not executed. The bootstrap PR itself shows the `bootstrap` line.
