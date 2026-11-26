# Quality Gate

## Run in CI

The workflow `.github/workflows/quality-gate.yml` (workflow `quality-gate`, job id `gate`, job name `quality-gate`) runs
the gate on every pull request, builds the analyzer image from the base commit, and fails the job on new gating
findings.

### Required check

The required status check context is the **job name**, **`quality-gate`** (GitHub's checks list may display it as
`quality-gate / quality-gate`; `quality-gate / gate` is not a context and would stay pending forever). In branch
protection or a ruleset:
- select the context `quality-gate` and pin its source to the **GitHub Actions** app, so no other app or commit status
  can satisfy it;
- enable **Require branches to be up to date before merging**, so every PR is gated against the current base;
- keep the job name unique among all workflow jobs of the repository.

The job always reports (no `paths-ignore`): PRs without relevant changes pass with a "no Java changes" notice.

Bootstrap sequence (the PR that first adds `quality-gate/` and the workflow has no base copy of the analyzer):
1. Merge the bootstrap PR normally. Its run analyzes **nothing**: it passes ungated with the notice
   "bootstrap, no quality-gate/ in the base commit; nothing analyzed, check passes. Review this PR by hand." No admin
   merge is needed, because the check is not required yet. Review the PR by hand.
2. Then add `quality-gate` as a required status check. Every later PR uses the base copy.

Bootstrap applies only while the base branch tip has no gate: once it has one, a PR whose merge-base predates the gate
fails with "rebase onto (or merge) the base branch" instead of passing ungated. The CLI flag `--bootstrap` and the
report note `bootstrap: analyzer built from PR head` exist but are currently unused by the workflow.

### Behaviour

- **Config changes apply after merge.** Config (`.quality.yml`, presets) and the analyzer come from the merge-base, so a PR
  that fixes a broken base `.quality.yml` stays red until it is merged.
- **merge_group:** a no-op success, so merge queues do not hang on the required check.
- **Fork PRs:** exit code 4 (skipped): nothing is analyzed, the job is green with a `::notice`, no token is used and
  no Check run is posted.
- **An enabled analyzer that leaves no report** (skipped by the build, crashed, out of memory) fails the analysis:
  ERROR on the head, NO_BASELINE on the base. Exempt only when the module has nothing for it: no test sources
  (ArchUnit/surefire), no Java sources (Checkstyle, PMD), no Java sources and no class files (SpotBugs).
- **Local GitHub App check** (`Quality Gate`) stays and is advisory; only `quality-gate` is required.
- **Push to master:** analyzes head only, informational, never gates.

### Exit codes

| Code | Meaning | Job result |
|------|---------|------------|
| 0 | PASSED (or push mode) | success |
| 1 | FAILED: new gating findings | failure |
| 2 | ERROR: build, config or tool error | failure |
| 3 | NO_BASELINE: base cannot be analyzed (stateless, no ancestor search) | success with notice (ungated) |
| 4 | SKIPPED_FORK: fork PR | success with notice (unanalyzed) |

### Reading results

- The job **step summary**: gate result, counts, category table, scores.
- The **`Quality Gate (CI)` Check run**: annotations on NEW findings only (capped; the summary notes when capped). Its
  name, commit and conclusion are set by the workflow, not by the container (see below).
- Artifact **`quality-gate-report`** (14 days): `report.json`, `report.sarif`, `summary.md`, logs. Findings are never
  dropped from artifacts. The SARIF file can be loaded into any SARIF viewer.

### What the gate measures (and what it does not)

The gate scores a category only when an analyzer for it is enabled. The rest are shown as `not measured` in the
report, never as 100.

| Category | Measured today | By | Status |
|----------|----------------|----|--------|
| `CODE_STYLE` | yes | Checkstyle, PMD, SpotBugs (style rules) | slice 1 |
| `BUG` | yes | PMD, SpotBugs | slice 1 |
| `SECURITY` | yes | SpotBugs + FindSecBugs, PMD | slice 1 |
| `ARCHITECTURE` | yes | ArchUnit (the repo's own `ArchitectureTest`) | slice 1 |
| `FORMATTING` | yes, opt-in | google-java-format (`quality.formatting`), see "Format locally" | slice 2 |
| `TESTING` | no | planned: JaCoCo (untested methods), PIT (surviving mutants) | slice 2 |
| `DEPENDENCY` | no | planned: known CVEs of the resolved dependency tree | slice 2 |
| `CONTRACT` | no | planned: breaking changes in `contracts/openapi.yaml` | slice 2 |

Things that are easy to assume and are **not** true:

- **The gate does not run or gate your tests.** Surefire runs only so that ArchUnit results can be read. Failing unit
  or integration tests are tolerated (`-Dmaven.test.failure.ignore=true`) and do not change the gate. Run them in your
  normal CI job.
- **No coverage and no mutation testing yet.** `TESTING` stays `not measured` until the slice 2 analyzers are enabled.
- **No SonarQube.** There is no Sonar integration. A Sonar import is a deferred item of slice 2, see
  `docs/superpowers/plans/2026-11-26-quality-gate-slice2.md`.

### Format locally

The `FORMATTING` analyzer (opt-in, `quality.formatting.enabled: true` in `.quality.yml`) reports every Java file a PR
leaves unformatted. Check and fix on your machine with the same google-java-format the gate runs, before you push:

```bash
quality-gate/format.sh check            # list unformatted files, exit 1 when there are any
quality-gate/format.sh apply            # rewrite them in place
quality-gate/format.sh check server/src/main/java/com/acme   # only these files or directories
```

Works in Git Bash on Windows, Linux and macOS; needs `bash`, `curl` and a Java 17+ on `PATH` (or `JAVA_HOME`). The
formatter version is `gjf` in `app/src/main/resources/toolset.properties` and its sha256 is in `runner/tools.sha256`,
the two files the runner image is built from, so the local result and the gate's result cannot drift. The jar is
downloaded once to `~/.cache/quality-gate` (override with `QG_CACHE_DIR`) and verified before it runs. Without paths it
covers `src/**/*.java` of the modules in `quality.java.modules` (default `server`) and honours
`quality.formatting.style` (`google` or `aosp`, default `aosp`: 4-space indent, 100 columns).

Only files a PR **adds or newly breaks** count (one `NotFormatted` finding per file, severity `MINOR`, so it fails the
gate only with `gate.fail_on: MINOR`);
files that were already unformatted are baseline. Tests of the script: `bash quality-gate/ci/test/format-test.sh`.

### Threat model / known limitations

**A deliberately malicious pull request CAN make the gate pass.** The PR's own Maven build (tests, plugins, build
code) runs inside the analysis container with the same uid as the gate CLI, before and alongside the analyzers. The
gate is a guard against accidental regressions, not against a hostile author; review is still required.

What IS protected:
- **The token.** The analysis container gets no secrets, no `GITHUB_TOKEN` and no Docker socket; only the publish step
  holds `checks: write`, outside the container. `pull_request_target` is never used.
- **The host.** The container sees only throw-away tar exports of the trees (no `.git`), the output dir and the Maven
  cache; after it runs, the host copies only regular files out of the output dir and runs no script or git from any
  directory the container wrote to. The Check run request bodies are rebuilt on the host from validated fields: the
  check name, commit, status and conclusion (from the exit code) cannot be forged, only the title, summary and
  annotation texts come from the container.
- **The base tooling and scripts.** The image, presets, helper scripts and effective config are taken from the base
  commit; scripts are copied out before any PR code runs.
- **Analyzer switches.** `-Dcheckstyle.skip=false`, `-Dpmd.skip=false`, `-Dspotbugs.skip=false` and the surefire skip
  properties are passed as user properties (beating pom `<properties>`), `<skip>` in plugin configuration is forced
  off through the image's Maven extension, and the repo's `.mvn/` (`maven.config`, `jvm.config`, `extensions.xml`) is
  ignored (`MAVEN_BASEDIR` points at an empty directory). A missing report fails closed (see Behaviour).
- **Committed reports.** Reports committed in the PR (e.g. clean fakes under `server/target/` plus a moved
  `<build><directory>` or a surefire `<skip>`) are discarded: each module's `target/` is deleted before its Maven run
  (base and head; symbolic links and junctions are removed, never followed), so only reports that run wrote are
  parsed, and a `target/` that cannot be deleted fails the analysis.

Residual paths (open):
1. Same-uid tampering: PR code can rewrite reports, `.qg/effective` or `/out` files before the CLI reads them, or kill
   or manipulate the CLI process (JVM attach is disabled with `-XX:+DisableAttachMechanism`, but ptrace-free tricks
   remain, e.g. outliving Maven's process tree kill).
2. Writes to `/proc/1/fd/1` (the container's stdout, i.e. the job log): PR code can print workflow commands
   (`::error`, `::notice`, annotations, `::add-mask`) into the log. The gate decision does not read the log.
3. `/work/base` is mounted read-write in the same container, so the head's Maven run can modify it. Today every base
   read (analysis, snippets, rename-aware fingerprints) happens before the head is analyzed; any future base read
   after that point would be PR-controlled.
4. Explicit plugin `<configuration>` in the head `pom.xml` (configLocation, suppressions, includes/excludes, onlyAnalyze,
   PMD sub-rulesets) can narrow what the analyzers look at; only the top-level rule files are staged from base.
5. Forks pass unanalyzed (exit 4) and a base that cannot be analyzed passes ungated (exit 3, NO_BASELINE).
6. Git submodules are not exported into the analyzed tree.
7. For `pull_request`, the workflow file itself comes from the PR head, so a PR can edit its own workflow; CODEOWNERS
   review of `.github/workflows/` is the control.

Mitigation direction (follow-up): run analyzers in a separate, hardened container after the build, with the build
output mounted read-only; keep CODEOWNERS (see `.github/CODEOWNERS`) on `.github/workflows/`, `.quality.yml`,
`quality-gate/presets/`, `quality-gate/runner/`, `quality-gate/ci/`; and use branch protection that requires
code-owner review of workflow and config changes.

**CODEOWNERS with a single owner:** with "Require review from Code Owners" enabled, nobody can approve their own PR, so
a single code owner is blocked on every PR they author that touches those paths. Add a second owner, or allow the
owner to bypass the rule (ruleset bypass list / admin override) and use it deliberately.

### Unverified until the first real GitHub run

- The workflow has never run on GitHub.
- buildx `gha` cache with `load: true`.
- Docker bind mounts and the tar-exported trees on the hosted runner.
- The Java 21 image path (only Java 25 was verified locally by `CiImageIT`).
- Check run publishing with the host-rebuilt bodies (verified only by `DRY_RUN` script tests).

Manual acceptance steps: `quality-gate/ci/ACCEPTANCE.md`.
