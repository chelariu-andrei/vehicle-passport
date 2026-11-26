# Quality Gate slice 2: formatting, coverage, mutation, dependencies, secrets, contract

Parent: `2026-11-25-quality-gate-design.md` (§11 "Slice 2 gets its own short spec before building"). CI runtime:
`2026-11-26-quality-gate-ci-integration-design.md`. This spec adds analyzers to the existing pipeline; the finding model,
fingerprints, baseline, diff scope, gate and scores of the parent spec are **unchanged** unless stated here.

## 1. Intent

Slice 1 measures `CODE_STYLE`, `BUG`, `SECURITY`, `ARCHITECTURE`. The categories `FORMATTING`, `TESTING`, `DEPENDENCY`
and `CONTRACT` show `not measured`. Slice 2 gives each of them an analyzer, in the order of value per cost, without
changing what the gate promises: **only NEW findings can fail it**.

## 2. Decisions (rulings, each with the reason)

| # | Decision | Why |
|---|----------|-----|
| D1 | Every analyzer is opt-in per `.quality.yml` key and **off by default**; the repo enables them one at a time. | Enabling lands as a config change, which applies after merge (parent §8), so no PR is red because of its own new rule. |
| D2 | Tools that are not Maven plugins (google-java-format, gitleaks, osv-scanner, oasdiff) are binaries baked into the runner image with a pinned version **and sha256**, run as local processes after Maven, with the same env whitelist and no secrets. | The target pom must not need a change (parent §3). |
| D3 | `TESTING` from JaCoCo = **one finding per method with zero covered instructions** in a class of the module (rule `UncoveredMethod`, MAJOR). Coverage percentages are metrics in the report summary, not findings. | A finding per method is content-fingerprintable, survives line shifts and fits the NEW/EXISTING model. A percentage threshold is not a finding. |
| D4 | `TESTING` from PIT = one finding per **SURVIVED** mutant (rule = mutator name, MAJOR). `NO_COVERAGE` mutants are ignored (JaCoCo owns that). PIT runs only on classes changed by the PR, on **both** base and head, capped by `max_classes` (default 20). | Mutation on the whole module is too slow for a PR; base needs the same classes so the baseline is comparable. |
| D5 | Which tests feed coverage and mutation is a config choice, `testing.scope: unit \| hermetic \| all` (default `unit`). `unit` = surefire only (today's behavior, `-DskipITs`). `hermetic` = also the `*IT` tests that need no Docker (in `server/` these use the `%test` profile with fakes and no database). `all` = every test, only possible when the gate runs with Docker access. Tests that need Docker (Quarkus Dev Services Postgres in `PersistenceProfile`, Testcontainers in `S3StorageAdapterIT`) cannot run in the default sandbox because the container has no Docker socket (CI spec §6). The report states which scope ran. | The gate's job is not to run the test suite (the project's normal CI does that), only to feed coverage and mutation. Running the hermetic ITs costs one Quarkus boot per test class, so it is opt-in and timed in Task 4. |
| D6 | `DEPENDENCY`: CycloneDX SBOM of the resolved tree (Maven) fed to `osv-scanner`. Rule = advisory id, file = module `pom.xml`, fingerprint content = `group:artifact:version`. Severity from the advisory: CRITICAL→CRITICAL, HIGH→MAJOR, MEDIUM→MINOR, LOW→INFO. Category `DEPENDENCY` **gates wherever it appears**, like `SECURITY` and `ARCHITECTURE`. | A vulnerable dependency is by nature never on a diff line. Base and head are scanned in the same job against the same advisory data, so "NEW" means "this PR introduced it", not "an advisory was published today". |
| D7 | Secrets: `gitleaks` with `--redact` on both trees. Category `SECURITY`, severity BLOCKER. The secret value is **never** stored in `report.json`, SARIF, summary, annotations or logs. | A leaked secret in a report is a second leak. |
| D8 | `CONTRACT` is a **pair analyzer**: it needs base and head together (`oasdiff breaking`), runs once, and emits findings that are all NEW. Only when a base exists. Category `CONTRACT` gates wherever it appears. | A breaking change is a property of the difference, not of a single tree. |
| D9 | `FORMATTING`: google-java-format `--dry-run` per file, one finding per unformatted file (line null, rule `NotFormatted`, `autoFixable` true), only for files under `src/`. | One finding per file keeps annotations readable; existing unformatted files stay baseline. |
| D10 | Sonar import is **deferred**: no SonarQube server exists for this project and it needs a token that must stay out of the container. It is a plan task marked "do not start without a decision", not part of the first delivery. | No speculative integration. |
| D11 | `MeasuredCategories` is derived from the enabled analyzers (each analyzer declares its categories), not mirrored by hand. | The current hand-written mirror is the first thing that would drift. |

## 3. Config (`.quality.yml`, under `quality:`)

```yaml
quality:
  formatting:   { enabled: false }                       # google-java-format
  testing:
    scope:      unit                                     # unit | hermetic | all (D5)
    jacoco:     { enabled: false }
    mutation:   { enabled: false, max_classes: 20 }      # PIT
  dependencies: { enabled: false }                       # CycloneDX + osv-scanner
  secrets:      { enabled: false }                       # gitleaks
  contracts:    { enabled: false, openapi: contracts/openapi.yaml }   # oasdiff
```

Unknown keys keep being ignored with a warning. `contracts.openapi` is confined to the checkout root like every other
config path.

## 4. Gating and scores

- `DiffScope`: a NEW finding gates when severity ≥ `gate.fail_on` and (`inDiff` or category ∈ {`ARCHITECTURE`,
  `SECURITY`, `DEPENDENCY`, `CONTRACT`}).
- Scores: unchanged formula; the new categories join the "measured" set only when their analyzer is enabled.
- The report summary shows the metrics (line coverage %, mutation score, classes mutated, SBOM component count) next to
  the category table.

## 5. Constraints that bind every analyzer

1. Fail closed: an enabled analyzer that leaves no report fails the analysis (as slice 1).
2. Deterministic: same SHA + config + toolset ⇒ same findings and fingerprints. Nothing time- or network-dependent in a
   fingerprint. `osv-scanner` data is the one network input; both trees use the same run.
3. Pinned versions in `toolset.properties`; bump `toolset.version`. Every pin supports Java 25 class files, **verified
   by a spike before the analyzer is built** (Task 2); if a tool does not, its task is parked and reported.
4. No new secrets in the container and no Docker socket.
5. Time budget: warm run ≤ 10 min stays the goal. PIT is the only analyzer allowed to be slow, and has its own
   timeout; hitting it ends the PIT part with a notice, not an ERROR.

## 6. Non-goals

SARIF upload, Sonar (until a server exists), fixing findings automatically (formatting `autoFixable` is only a flag),
running Docker-dependent tests inside the gate.

## 7. Acceptance

A demo PR (like the slice 1 live demo) that plants, one per analyzer: an unformatted file, an untested method, a
surviving mutant, a vulnerable dependency, a fake secret and a breaking OpenAPI change. Expected: each appears as
exactly one NEW finding in its category, the gate fails, and the fixed PR passes.
