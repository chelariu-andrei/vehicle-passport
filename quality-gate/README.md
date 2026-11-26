# Quality Gate

## Run in CI

The workflow `.github/workflows/quality-gate.yml` (workflow `quality-gate`, job `gate`) runs the gate on every
pull request, builds the analyzer image from the base commit, and fails the job on new gating findings.

### Required check

Configure branch protection with the exact check name **`quality-gate / gate`**.
The job always reports (no `paths-ignore`): PRs without relevant changes pass with a "no Java changes" notice.

Bootstrap sequence (the PR that first adds the workflow has no base copy of the analyzer):
1. Merge the bootstrap PR once as an admin. Its run builds the analyzer from the PR head and the summary shows
   `bootstrap: analyzer built from PR head`; review it by hand.
2. Then add `quality-gate / gate` as a required status check. Every later PR uses the base copy.

### Behaviour

- **Config changes apply after merge.** Config (`.quality.yml`, presets) and the analyzer come from the merge-base, so a PR
  that fixes a broken base `.quality.yml` stays red until it is merged.
- **merge_group:** a no-op success, so merge queues do not hang on the required check.
- **Fork PRs:** exit code 4 (skipped): the job is green, no token is used, no Check run is posted, only `::warning`
  annotations and the step summary.
- **Local GitHub App check** (`Quality Gate`) stays and is advisory; only `quality-gate / gate` is required.
- **Push to master:** analyzes head only, informational, never gates.

### Exit codes

| Code | Meaning | Job result |
|------|---------|------------|
| 0 | PASSED (or push mode) | success |
| 1 | FAILED: new gating findings | failure |
| 2 | ERROR: build, config or tool error | failure |
| 3 | NO_BASELINE: base cannot be analyzed (stateless, no ancestor search) | success with notice |
| 4 | SKIPPED_FORK: fork PR | success with warning |

### Reading results

- The job **step summary**: gate result, counts, category table, scores.
- The **`Quality Gate (CI)` Check run**: annotations on NEW findings only (capped; the summary notes when capped).
- Artifact **`quality-gate-report`** (14 days): `report.json`, `report.sarif`, `summary.md`, logs. Findings are never
  dropped from artifacts. The SARIF file can be loaded into any SARIF viewer.

### Threat model / known limitations

What a PR **cannot** do:
- Weaken the base top-level rule/config file: the effective config is taken from the merge-base.
- Alter the gate image or helper scripts: the image is built from the base commit; helper scripts are copied out of the
  base tree to a temp dir before any PR code runs, and the trees are exported (tar) into the container.
- Reach the token: the analysis container gets no secrets and no `GITHUB_TOKEN`; only the final publish step holds
  `checks: write`, outside the container. `pull_request_target` is never used.

Residual limits (not fixed in this slice; CI is advisory-trust like any lint check):
1. Only the top-level rule file is staged from base. Checkstyle suppression files and PMD sub-rulesets referenced
   relatively resolve against the head.
2. Explicit plugin `<configuration>` in the head `pom.xml` (configLocation, skip, suppressionsLocation, rulesets) can
   override `-D` properties.
3. PR test code runs before the analyzers in the same `mvn verify` and can rewrite `.qg/effective` or reports.
4. The `check/*.json` content produced in the container is trusted for the Check run (bounded by `checks: write`).
5. Git submodules are not exported into the analyzed tree.
6. A merge-base that predates the gate passes as bootstrap (ungated).
7. For `pull_request`, the workflow file itself comes from the PR head, so a PR can edit its own workflow.

Mitigation direction (follow-up): run analyzers in a separate, hardened Maven invocation after the build with config
forced via generated settings/extension; keep CODEOWNERS (see `.github/CODEOWNERS`) on `.github/workflows/`,
`.quality.yml`, `quality-gate/presets/`, `quality-gate/runner/`, `quality-gate/ci/`; and use branch protection that requires
code-owner review of workflow and config changes.

### Unverified until the first real GitHub run

- The workflow has never run on GitHub.
- buildx `gha` cache with `load: true`.
- Docker bind mounts and the tar-exported trees on the hosted runner.
- The Java 21 image path (only Java 25 was verified locally by `CiImageIT`).

Manual acceptance steps: `quality-gate/ci/ACCEPTANCE.md`.
