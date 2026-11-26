# Quality Gate: local-first GitHub App for deterministic Java quality

Date: 2026-11-25 · Scope: new top-level `quality-gate/` · Status: approved (slices 1–2)

## 1. Intent

A reusable **GitHub App** that turns the output of existing, best-in-class Java analysis tools into one
**deterministic, evidence-backed quality record** per commit, gates pull requests on **newly introduced** problems
only, and shows everything in a **local dashboard**.

It has **no AI of its own**. Its job is to establish facts. External AI tools (Copilot, Claude Code, Cursor, ...) consume
those facts later (JSON/SARIF and the local JSON API), propose fixes, and the gate re-runs to prove whether the
fix satisfies the standards. *AI proposes; the deterministic gate decides.*

It runs **local-first on the user's own computer** (no cloud hosting). `vehicle-passport` is the first repository it is
installed on; nothing in it may be specific to this repository.

## 2. Goals / Non-goals / Anti-goals

**Goals (whole product, delivered in slices, see §11)**
- GitHub App installable on any repo; reacts to PR opened/synchronize/reopened, push to default branch, check re-run,
  installation changes.
- Per-repo configuration in `.quality.yml`, with bundled presets.
- Analyzers: Checkstyle, PMD, SpotBugs + FindSecBugs, ArchUnit (slice 1); formatting, JaCoCo, PIT, dependency CVEs,
  secrets, Sonar import, OpenAPI diff (slice 2+).
- One normalized `Finding` model with evidence and a stable fingerprint.
- Baseline: compare each PR head against its base; only **new** findings can fail the gate.
- GitHub Check run with summary + line annotations.
- Dashboard: repos, runs, report with scores, new/existing/fixed findings, finding detail with evidence, trends.
- JSON and SARIF export of every run.

**Non-goals (whole product)**
- Any built-in AI, LLM calls, or auto-generated fixes.
- Cloud/SaaS hosting, multi-tenant operation, accounts/login (dashboard is single-user, localhost only).
- Gradle, Kotlin, non-JVM languages.
- Writing our own analyzers (we orchestrate and normalize existing tools).
- Uploading SARIF to GitHub code scanning (export only; would need extra permissions).
- Data retention/cleanup policies.
- MCP server, config inheritance (`extends`), trend reports beyond the dashboard charts and a remediation catalogue
  beyond the small hint table. The user dropped this from scope (former slice 3).

**Anti-goals (would be a failure even if it "works")**
- Blocking a PR because of historical debt that already exists on the base branch.
- Non-determinism: the same SHA + same config + same tool versions must yield the same findings and fingerprints.
- Findings that move/duplicate when unrelated lines shift (line-number-based identity).
- Any repository data or code leaving the user's machine other than calls to the GitHub API.
- Running untrusted build code on the host directly.

## 3. Constraints

- Runs on the user's machine (here: Windows 11 + Docker Desktop). Requires Docker. Must work with Windows host paths.
- Target repo may use any Java version 17–25; `vehicle-passport/server` is Maven, Quarkus 3.40, **Java 25**. Every
  pinned tool version must support Java 25 class files.
- Target repo's `pom.xml` must **not** need any change to be analyzed.
- GitHub can only reach the app through a webhook forwarder; the app is offline whenever the machine/app is off.
- Least-privilege GitHub permissions (§5.1).
- Follows this monorepo's backend conventions: Quarkus, feature-first hexagonal packages, Flyway, contract-first
  OpenAPI (`.claude/ARCHITECTURE.md` applies, with the base package below).

## 4. Approaches (decided)

0. **Database.** Postgres was dropped by the user as too heavy for a single-user local tool. **Picked an embedded
   SQLite file** (one file in a volume, easy to inspect/back up/reset). H2 file mode is the fallback if no SQLite
   JDBC/Hibernate combination works on Quarkus 3.40 + Java 25 (verified first thing in plan Task 1). Persistence
   stays behind `port/out`, so the choice is isolated to `infrastructure/persistence` and the migrations.

1. **Where the analysis runs.** Considered (a) a GitHub Action that runs the tools in CI and uploads reports to the App,
   (b) the App runs everything itself. **Picked (b)** by the user: a pure GitHub App, install-and-go, no workflow
   files in target repos.
2. **Where the App is hosted.** Considered a small public VPS vs the user's machine. **Picked local-first** by the user.
3. **How analysis executes locally.** Considered:
   - **Docker Compose + ephemeral analysis containers, Maven plugins injected from the command line**. *Picked* by the user: isolated, reproducible, tool versions pinned by the app.
   - App and analysis run directly on host with local `mvn`: simplest/fastest, but PR code runs on the host and results
     depend on the local JDK/Maven. Rejected.
   - Standalone tool CLIs without Maven: SpotBugs/ArchUnit/JaCoCo/PIT need compiled classes and the real classpath
     anyway, so it adds a second mechanism. Rejected.

## 5. Architecture

```
GitHub ──webhook──▶ forwarder (smee-client container) ──▶ App (Quarkus, :8787, 127.0.0.1)
                                                            │  verify signature, enqueue job
                                                            ▼
                                          SQLite file (jobs, runs, findings, evidence)
                                                            │  worker picks job
                                                            ▼
                         clone @SHA (installation token, host-side) → workspace volume
                                                            │
                                                            ▼
                  docker run analysis container (temurin-N + maven, no secrets, limits)
                     mvn … verify + injected checkstyle / pmd / spotbugs goals
                                                            │ raw reports (XML)
                                                            ▼
                        analyzer adapters → normalizer → fingerprint → baseline diff → gate
                                                            │
                         ┌──────────────────────────────────┼─────────────────────┐
                         ▼                                  ▼                     ▼
                 GitHub Check run                  Dashboard (Qute+htmx)     JSON / SARIF API
                 (summary, annotations)            http://127.0.0.1:8787             
```

### 5.1 GitHub App

- **One App per user**, created from the dashboard via the **GitHub App Manifest flow** ("Create GitHub App" button on
  the setup page). The callback stores App ID, private key (PEM), webhook secret, client id/secret in the local DB
  (private key encrypted at rest with a key from local config) and shows an "Install on repositories" link.
- Webhook URL = a smee.io channel created during setup; the `forwarder` compose service runs `smee-client` pointing
  at the app. The webhook secret is verified (HMAC-SHA256, `X-Hub-Signature-256`) on every delivery; unsigned or
  invalid deliveries are rejected and logged.
- **Permissions:** Checks: read & write · Contents: read-only · Pull requests: read-only · Metadata: read-only.
- **Events:** `pull_request` (opened, synchronize, reopened), `push` (default branch only), `check_run` (rerequested),
  `installation`, `installation_repositories`.
- Installation access tokens are minted per job (JWT → token), held in memory only, never passed into containers.

### 5.2 Reconciliation (catch-up after downtime)

On startup and every 10 minutes (configurable): for every installed repo, list open PRs and the default-branch HEAD.
Every head SHA with no run gets a job. This makes webhooks an optimisation, not a requirement. Webhook deliveries are
idempotent on (repo, SHA, trigger).

### 5.3 Jobs and execution

- Job queue = SQLite table (`queued → running → succeeded | failed | cancelled`), polled by a worker. Concurrency
  default **1** (Maven is heavy), configurable.
- A new SHA for the same PR **cancels** queued/running jobs for older SHAs of that PR (Check run marked `cancelled`).
- A run needs its baseline: if the PR's base SHA (merge-base of base branch and head) has no successful run, a job for
  it is queued first and the PR job waits for it.
- PRs from forks are **skipped** (Check run `neutral`, "fork PRs disabled") unless `.quality.yml` on the base branch
  sets `pull_requests.allow_forks: true`.
- Workflow per job:
  1. Mark Check run `in_progress` (create it at enqueue time as `queued`).
  2. Clone the repo at SHA on the host side into `workspaces/<runId>` (shallow fetch of the SHA, token via header,
     never written to disk config).
  3. Read `.quality.yml` from the checkout (absent → defaults, §6). Snapshot it (content + hash) on the run.
  4. `docker run` the analysis image for the configured Java version with: workspace mounted at `/work`, Maven repo
     cache volume `qg-m2` at `/root/.m2`, read-only mount of bundled presets at `/qg/presets`, no env secrets, no Docker
     socket, `--memory 4g --cpus 2` (configurable), wall-clock timeout 20 min (configurable). Network is allowed
     (Maven needs dependencies); full offline isolation is out of scope.
  5. Collect raw reports from known paths under the module's `target/`; store raw report files with the run.
  6. Parse → normalize → fingerprint → baseline diff → gate → persist → complete Check run.
  7. Delete the workspace (raw reports are already persisted).
- **Build failure** (compile error, timeout, container error): run status `failed`, gate result `ERROR`, Check run
  conclusion `failure` with the last 100 lines of the Maven log in the Check output; full log stored and shown in the
  dashboard. Test failures do **not** abort the run (`-Dmaven.test.failure.ignore=true`); ArchUnit failures are
  findings, other test failures are reported as an informational count only in slice 1.

### 5.4 Maven invocation (no pom changes)

Per configured module (e.g. `server`), one Maven invocation, roughly:

```
mvn -B -ntp -f <module>/pom.xml -DskipITs -Dmaven.test.failure.ignore=true \
    verify \
    org.apache.maven.plugins:maven-checkstyle-plugin:<v>:check   (failOnViolation=false, config from preset/repo)
    org.apache.maven.plugins:maven-pmd-plugin:<v>:pmd            (rulesets from preset/repo)
    com.github.spotbugs:spotbugs-maven-plugin:<v>:spotbugs       (+ findsecbugs via plugin list, xml output)
```

Exact goals, flags and how parameters without a CLI user-property are passed (e.g. a generated temporary
settings/profile file outside the repo tree, or a generated wrapper POM that imports the module) are **left to the
builder**, under the constraints: no committed change to the target repo, all tool versions pinned in app config and
recorded per run, works for this repo's `server/` module. Integration tests (`*IT`, failsafe) are skipped in slice 1.

**ArchUnit** is not configured by us: the target repo's own ArchUnit tests run as part of `verify`. Violations are read
from surefire XML reports of test classes using ArchUnit (failure messages `Architecture Violation [...] - Rule '...'
was violated (N times):` followed by one line per violation with `(File.java:line)`). Each violation line is one finding;
rule text = the ArchUnit rule description.

### 5.5 Packages (`quality-gate/app`)

Base package `dev.qualitygate` (product-neutral, not tied to vehicle-passport). Features, each hexagonal per
`.claude/ARCHITECTURE.md`:

- `github`: webhook resource, signature verification, App/installation auth, Checks client, manifest setup flow,
  reconciliation.
- `analysis`: jobs, orchestrator, workspace/clone, container runner, analyzer adapters (one per tool, common
  `AnalyzerAdapter` port: `supports(config)`, `mavenArgs(config)`, `parse(reportFiles) → List<RawFinding>`).
- `finding`: normalized model, severity/category mapping, fingerprinting, baseline diff, gate, scoring.
- `report`: JSON API, SARIF export, dashboard pages.
- `config`: `.quality.yml` parsing, validation, presets.
- `shared`: error mapping, crypto, time.

An ArchUnit test in `quality-gate/app` enforces the same dependency rules as `server/`.

## 6. Repository configuration: `.quality.yml`

Location: repo root. Absent file → all slice-1 analyzers enabled with preset `default`, module auto-detected as the
root `pom.xml` (or the single first-level dir with a `pom.xml`; if ambiguous, run fails with a config error explaining
how to set `modules`). Invalid file → run fails with a config error listing the problems (Check run `failure`).

```yaml
quality:
  java:
    version: 25                # selects analysis image (17, 21, 25)
    modules: [server]          # dirs containing pom.xml to analyze
  gate:
    fail_on: MAJOR             # new findings at or above this severity fail the gate
  pull_requests:
    allow_forks: false
  checkstyle:
    enabled: true
    config: preset:default     # or a repo path, e.g. config/checkstyle.xml
  pmd:
    enabled: true
    rulesets: preset:default
  spotbugs:
    enabled: true
    findsecbugs: true
    threshold: medium
  architecture:
    enabled: true              # ingest ArchUnit results from the repo's own tests
  # slice 2+: formatting, testing.jacoco, testing.mutation, security.*, sonar, contracts
```

Unknown keys for future slices are accepted and ignored with a warning in the run log (so configs can be written
ahead). Presets ship in `quality-gate/presets/`.

**Default preset gating (my call).** Severity in a preset is deliberate, not inherited from Google style:
- **Checkstyle** at `error`, so MAJOR, so it gates: naming (`TypeName`, `MethodName`, `ConstantName`, `MemberName`,
  `PackageName`), `MethodLength` (max 80), `ParameterNumber` (max 7), `CyclomaticComplexity` (max 15),
  `AvoidStarImport`, `IllegalImport`, `EmptyCatchBlock`, `EqualsHashCode`, `MissingSwitchDefault`.
  Everything else is at `warning`. Formatting and whitespace rules are excluded; they belong to the formatter in slice 2.
- **PMD** at priority 2 (MAJOR): the `errorprone` and `bestpractices` rules from PMD's `quickstart`. The
  `codestyle` and `design` rules are at priority 3.
- **SpotBugs and FindSecBugs**: rank mapping as given in §7. **ArchUnit**: always MAJOR.

## 7. Finding model

```json
{
  "id": "uuid",
  "runId": "uuid",
  "fingerprint": "sha256 hex",
  "tool": "checkstyle", "toolVersion": "10.x",
  "rule": "MethodLength", "ruleUrl": "https://…",
  "category": "CODE_STYLE",
  "severity": "MAJOR",
  "file": "server/src/main/java/…/OrderService.java", "line": 124, "endLine": 180,
  "message": "Method length is 57 lines (max allowed is 50).",
  "baselineStatus": "NEW | EXISTING", "inDiff": true, "gating": true,
  "firstSeenSha": "abc123", "firstSeenAt": "2026-11-25T10:00:00Z",
  "autoFixable": false,
  "evidence": {
    "source": "checkstyle", "rule": "MethodLength", "commit": "def456",
    "configurationRef": "preset:default@<hash>", "rawReport": "checkstyle-result.xml",
    "rawEntry": { "...": "verbatim fields from the tool report" },
    "snippet": { "startLine": 120, "lines": ["…", "…"] }
  },
  "remediation": "Short deterministic hint from a static per-rule table, when one exists."
}
```

- **Categories:** `FORMATTING, CODE_STYLE, BUG, SECURITY, ARCHITECTURE, TESTING, DEPENDENCY, CONTRACT`.
- **Severities:** `BLOCKER, CRITICAL, MAJOR, MINOR, INFO`. Mapping (slice 1):
  - Checkstyle: error→MAJOR, warning→MINOR, info→INFO.
  - PMD priority 1→CRITICAL, 2→MAJOR, 3→MINOR, 4–5→INFO.
  - SpotBugs rank 1–4→CRITICAL, 5–9→MAJOR, 10–14→MINOR, 15–20→INFO; FindSecBugs patterns and SpotBugs category
    `SECURITY` → category SECURITY, else `BUG` (`STYLE`/`BAD_PRACTICE` → CODE_STYLE).
  - ArchUnit: every violation MAJOR, category ARCHITECTURE.
- **Fingerprint** = sha256 of `tool | rule | repo-relative file | normalized content of the flagged line(s)
  (whitespace-collapsed) | occurrence index of that same (tool, rule, file, content) tuple in the file`. No line
  numbers, so findings survive unrelated line shifts. Findings without a file (rare) use the message instead of
  content.
- **Snippet:** ±3 lines around the finding, captured from the workspace before deletion.
- `autoFixable` true only for findings a known deterministic tool can fix (formatting in slice 2).

## 8. Baseline and gate

- **Effective config (my call).** For a PR run, `.quality.yml` and every repo-path config it references (Checkstyle
  XML, PMD ruleset) are read from the **base branch** (at merge-base), not from the PR head. Both the head run and its
  baseline use that same effective config. A PR cannot weaken its own gate, and a PR that tightens rules does not see
  old debt as NEW. Config changes take effect once merged. The PR Check summary notes it when the PR changes
  config files ("config changes apply after merge"). Push runs use their own SHA's config.
- **Baseline identity** = (SHA, effective-config hash, toolset version). The toolset version is a single app-config
  value that changes whenever any pinned tool or mapping changes. If the merge-base has a successful run with
  a different key (for example after a tool upgrade), it is re-analyzed with the current key. Idempotency and
  reconciliation use the same key, so a toolset upgrade re-queues baselines on demand only.
- **Baseline unavailable (my call).** If the merge-base run fails (compile error, timeout), the job falls back to
  the nearest **ancestor** on the base branch with a successful run under the same key, searching up to 20 commits
  back. The summary names the SHA it used. If there is none, the PR run completes with gate `NO_BASELINE`,
  Check conclusion `neutral`, and every finding is shown as EXISTING-unknown. A broken main branch must never turn
  every open PR red.
- **Base of a PR run** = the successful run on the merge-base SHA (§5.3). **Base of a default-branch push run** = the
  previous successful run on that branch (used for trends and "fixed" counts; push runs are never gated as failing:
  conclusion `success` or `neutral`).
- **Renames are followed.** The PR's file list (GitHub "list pull request files", `previous_filename`) maps renamed
  paths. Before diffing, base-run fingerprints are recomputed with the head path for renamed files. Because the
  fingerprint uses content rather than line numbers, a moved file with unchanged findings stays EXISTING.
- `NEW` = fingerprint not in base run; `EXISTING` = present in base; **fixed** = in base, not in head (computed on read).
- **Diff scope (decided by the user: hybrid).** Each NEW finding also gets `inDiff: true|false`. It is true when its
  line range intersects lines added or modified in the PR. Those lines come from the patch hunks of the PR files API.
  If a file's patch is missing because it is too large or binary, every line of that file counts as changed.
  A NEW finding is **gating** when its severity ≥ `gate.fail_on` and one of these holds:
  - `inDiff` is true, **or**
  - its category is `ARCHITECTURE` or `SECURITY`. These gate wherever they appear, because indirect effects are
    exactly what they exist to catch.
- NEW findings outside the diff in other categories are labelled "new outside diff". They are visible in the
  dashboard, the summary counts and SARIF, but they never fail the gate. Annotations are posted for every NEW finding.
  GitHub only renders annotations on diff lines in the "Files changed" view; the others still appear in the Check.
- Push runs have no diff scope: every NEW finding relative to the previous run is shown, and none of them gate.
- **Gate** (PR runs): `FAILED` if any NEW finding is gating; `PASSED` otherwise; `ERROR` if the run
  failed (§5.3); `NO_BASELINE` as above. Per-category status in the summary = FAIL if that category has a gating
  finding.
- The App does not enforce merge blocking; the user makes `Quality Gate` a required check in branch protection
  (documented in the README).

## 9. Outputs

### 9.1 GitHub Check run (name: `Quality Gate`)

- Conclusion: PASSED→`success`, FAILED→`failure`, ERROR→`failure`, fork skip→`neutral`, superseded→`cancelled`.
- Summary (markdown): gate result, `N new findings (X gating)`, table category × (new, existing, fixed, status),
  overall score, link to the dashboard run page. The link targets `http://127.0.0.1:8787/…` and only works on the
  user's machine; the summary says so.
- Annotations: only **NEW** findings, on file/line, level `failure` for gating, `warning` otherwise; batched 50 per
  update request, capped at 500 (the summary notes when capped).
- "Re-run" on the Check (`check_run.rerequested`) queues a fresh run for that SHA.

### 9.2 Scores

Deterministic and documented on the dashboard. Penalty per finding: BLOCKER 10, CRITICAL 5, MAJOR 2, MINOR 0.5,
INFO 0. Category score = `max(0, round(100 − 10 × penalty / KLOC))`, KLOC = non-blank lines of `src/main/java` in the
analyzed modules (min 1). Overall = mean of category scores of enabled categories. Weights are app config, recorded
per run. Categories with no enabled analyzer are shown as "not measured", never as 100.

### 9.3 JSON API and SARIF

Contract-first in `quality-gate/contracts/openapi.yaml`, served on 127.0.0.1 only, no auth (localhost single-user):
- `GET /api/repos`, `GET /api/repos/{owner}/{repo}/runs?ref=&pr=`, `GET /api/runs/{id}` (summary, gate, scores),
  `GET /api/runs/{id}/findings?status=&category=&severity=&tool=&file=`, `GET /api/findings/{id}` (with evidence),
  `GET /api/runs/{id}/sarif` (SARIF 2.1.0, NEW+EXISTING, `partialFingerprints.qualityGate/v1` = fingerprint),
  `POST /api/runs/{id}/rerun`.
- An MCP server could wrap this API later; that is out of scope (see Non-goals).

## 10. Dashboard

Server-rendered Qute + htmx from the same app, `http://127.0.0.1:8787`, bound to loopback only, no login.
Charts as inline SVG (no chart framework required; builder may pick a small pinned library if needed).

- **Setup** (shown until an App exists): Docker check, "Create GitHub App" (manifest flow), install link,
  forwarder status, last webhook received.
- **Repositories:** one row per installed repo: default-branch overall score + sparkline, open PRs with gate badge,
  last run time, queue status.
- **Repository:** default-branch trend (overall + per category, and finding counts over the last 30 runs), list of runs
  (SHA, branch/PR, trigger, status, gate, duration), open PRs.
- **Run report:** header (repo, SHA linked to GitHub, PR, gate badge, tool versions, config hash), score per category,
  counters (new / new outside diff / existing / fixed / gating), tabs **New · Existing · Fixed** (New splits into "in diff" and "outside diff"), filters (category, severity, tool,
  file text), findings grouped by file. Buttons: Re-run, Download JSON, Download SARIF, Build log.
- **Finding detail:** rule + link to rule docs, message, severity/category, snippet with the line highlighted, link to
  the file at that SHA on GitHub, first-seen info, remediation hint, raw evidence JSON (copyable for AI tools).
- **Queue:** queued/running jobs with cancel.

Rough run-report layout:

```
vehicle-passport · PR #42 · 3f2a1c9            Gate: FAILED (2 gating)
Overall 87 │ Code style 91 │ Bugs 94 │ Security 100 │ Architecture 82
New 3 · Existing 172 · Fixed 4
[New] [Existing] [Fixed]   category ▾ severity ▾ tool ▾ [file…]
server/src/main/java/…/FuelService.java
  ● MAJOR  checkstyle MethodLength  L124  Method length is 57 lines…
  ● MINOR  pmd UnusedPrivateField   L33   Avoid unused private fields…
```

## 11. Slices

1. **Slice 1 (this spec's build target):** compose stack, App setup via manifest, webhooks + forwarder,
   reconciliation, job queue, container runner, config + presets, Checkstyle, PMD, SpotBugs+FindSecBugs, ArchUnit
   ingestion, normalizer, fingerprints, baseline, gate, scores, Check run, JSON API, SARIF, dashboard. Done when a PR
   on `vehicle-passport` that adds a Checkstyle violation and an ArchUnit violation gets a failing `Quality Gate`
   check with exactly those findings as NEW, and the dashboard shows the run.
2. **Slice 2:** formatting (Spotless/google-java-format check), JaCoCo coverage (thresholds on new/overall), PIT
   mutation (score, survivors as TESTING findings), dependency CVEs (OWASP dependency-check or OSV), secret scan
   (gitleaks), OpenAPI diff for breaking changes, Sonar import (read issues from a configured SonarQube).

Slice 2 gets its own short spec before building. Only slices 1 and 2 are in scope.

## 12. Repo layout

```
quality-gate/
  app/                 Quarkus app (dev.qualitygate), Flyway migrations, Qute templates
  contracts/openapi.yaml
  runner/              Dockerfiles for analysis images (temurin 17/21/25 + Maven + pinned plugins pre-fetched)
  presets/             default checkstyle.xml, pmd-ruleset.xml
  compose.yml          app, forwarder; volumes: qg-data (SQLite file), qg-m2, qg-workspaces
  README.md            setup, branch protection, troubleshooting
.quality.yml           config for vehicle-passport itself (modules: [server], java 25)
```

## 13. Testing

- Unit: each adapter parses **real** report fixtures (captured from running the tools on `server/`); severity and
  category mapping; fingerprint stability (same finding after inserting lines above it; different when the line
  content changes); baseline diff; gate; scoring; `.quality.yml` validation; webhook signature verification.
- Integration (`@QuarkusTest`, temp-file SQLite, WireMock for the GitHub API): webhook → job → (fake runner
  returning fixture reports) → findings persisted → Check run calls with expected payloads; reconciliation; cancel on
  new SHA.
- Runner integration test (tagged, needs Docker): analyze a tiny fixture Maven project in the real image and assert
  findings.
- Manual end-to-end acceptance: the slice-1 "done" scenario above on `vehicle-passport`.

## 14. Left to the builder

- Exact pinned tool and plugin versions (must support Java 25; record them in one config place).
- How plugin parameters without CLI properties are injected (§5.4).
- Queue polling interval; htmx/Qute page structure; inline-SVG chart rendering details.
- DB schema details beyond the model above (tables: installation, repository, job, analysis_run, finding,
  raw_report, app_credentials).
- Remediation hint table content (start small: top rules seen on `vehicle-passport`).
