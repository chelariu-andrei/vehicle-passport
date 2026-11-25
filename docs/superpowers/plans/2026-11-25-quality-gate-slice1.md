# Quality Gate, slice 1: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A local-first GitHub App that analyzes Java/Maven repos with Checkstyle, PMD, SpotBugs+FindSecBugs and
ArchUnit in ephemeral Docker containers. It normalizes findings with stable fingerprints, gates PRs on gating NEW
findings (hybrid diff scope), posts a GitHub Check, and shows reports in a localhost dashboard with a JSON/SARIF API.

**Architecture:** One Quarkus app (`quality-gate/app`, package `dev.qualitygate`) with feature-first hexagonal packages:
`config`, `finding`, `analysis`, `github`, `report`, plus `shared`. An embedded SQLite file holds jobs, runs, findings and evidence.
The app runs in Docker Compose next to a smee forwarder. It drives analysis containers through the host
Docker socket, and both share a named workspace volume.

**Tech Stack:** Java 25, Quarkus 3.40.1.1 (rest-jackson, hibernate-orm-panache, flyway, a SQLite JDBC driver + Hibernate community dialect (or `jdbc-h2` as fallback, see Task 1), qute,
scheduler, smallrye-jwt-build, rest-client-jackson), jackson-dataformat-yaml, ArchUnit 1.5.1, JUnit 5, AssertJ,
WireMock, temp-file SQLite for tests, htmx (pinned, vendored), Docker CLI, git CLI, smee-client.

**Spec:** `docs/superpowers/specs/2026-11-25-quality-gate-design.md`. Read it before any task; section refs (§) below
point into it.

## Global Constraints

- Everything lives under `quality-gate/` except `.quality.yml` at the repo root. Never modify `server/`.
- Base package `dev.qualitygate`. Hexagonal rules of `.claude/ARCHITECTURE.md` apply. Naming: `*Resource`, `*UseCase`,
  `*Port`, `*Service`, `*Repository`, `*Entity`, `*Dto/*Request/*Response`.
- `domain` packages depend only on `java.*` (and `shared.error`). No Jackson/JPA/Quarkus annotations there.
- HTTP binds to `127.0.0.1:8787` outside compose. In compose it publishes only `127.0.0.1:8787:8787`. No login.
- All tool versions are pinned in exactly one place: `quality-gate/app/src/main/resources/toolset.properties`
  (`toolset.version`, `checkstyle.plugin`, `checkstyle.engine`, `pmd.plugin`, `pmd.engine`, `spotbugs.plugin`,
  `spotbugs.engine`, `findsecbugs`). Every version must support Java 25 class files and syntax.
- Target repo `pom.xml` is never modified or committed. The analysis container gets no env secrets and no Docker
  socket. Limits are `--memory 4g --cpus 2`, with a 20 min timeout (configurable).
- Installation tokens stay in memory only. The private key is encrypted at rest (AES-GCM) with `QG_SECRET_KEY`.
- Severity order: `BLOCKER > CRITICAL > MAJOR > MINOR > INFO`. Categories:
  `FORMATTING, CODE_STYLE, BUG, SECURITY, ARCHITECTURE, TESTING, DEPENDENCY, CONTRACT`.
- Score weights: BLOCKER 10, CRITICAL 5, MAJOR 2, MINOR 0.5, INFO 0. Category score
  `max(0, round(100 − 10 × penalty / KLOC))`, KLOC minimum 1.
- Check run name is `Quality Gate`. At most 50 annotations per request and 500 in total.
- **Shared kernel.** Value types that cross features live in `dev.qualitygate.shared.kernel`, and every task puts
  them there even when its file list names a feature package:
  - from `finding`: `Severity`, `Category`, `BaselineStatus`, `RawFinding`, `Finding`, `ChangedFile`, `PrDiff`
  - from `config`: `QualityConfig`, `ToolConfig`, `SpotbugsConfig`, `ConfigResult`
  - from `github`: `RepoRef`, `PullRef`
  - `Toolset`

  The kernel depends only on `java.*`. ArchitectureTest allows `domain → shared.kernel`.
- **Cross-feature calls.** A feature calls another only through the callee's `application/port/in`. The caller
  declares its own `port/out` and implements it in `infrastructure/feature/<Callee>FeatureAdapter` (the same pattern
  as `server/…/scan/…/EventFeatureAdapter`). Concretely:
  - `analysis` → `github`: via `github.application.port.in.{GitHubReadUseCase, PublishCheckUseCase}`, which expose
    the read methods of `GitHubPort` (T10) and `CheckPublisherPort` (T13/T14).
  - `github` → `analysis`: via `EnqueueAnalysisUseCase` (T11).
  - `report` → `analysis`: via `analysis.application.port.in.QueryRunsUseCase`, which exposes the read side of
    `RunStorePort` plus `active()` and `cancel(UUID)`.
  - `analysis` → `config`: via `LoadConfigUseCase`.
  - `analysis` → `finding`: via `finding.application.port.in.EvaluateFindingsUseCase` wrapping
    Fingerprinter/BaselineDiff/DiffScope/Gate/Scoring.
- Commands: build/test with `mvn -f quality-gate/app/pom.xml verify` from the repo root. Docker-tagged tests run with
  `-Pdocker-tests`.

## Review Focus

1. **Windows CRLF checkouts and fixtures.** Content normalization for fingerprints must strip `\r` and collapse
   whitespace, so a file checked out with CRLF fingerprints the same as LF. Test in Task 2.
2. **The same finding twice in one file** (e.g. two identical `catch (Exception e) {}` lines). Each must get a
   different fingerprint via its occurrence index, and deleting the first must not turn the second into NEW.
   Test in Task 2.
3. **Webhook redelivery or an event plus reconciliation for the same SHA.** Exactly one job must be created per
   (repo, SHA, config key). Test in Task 11.
4. **A PR whose base config references a repo-path Checkstyle file that does not exist.** The run must end ERROR
   with a readable config error, not a stack trace or a hung job. Test in Task 3.
5. **A findings path that is absolute or container-rooted** (SpotBugs `sourcepath`, surefire `/work/...`). Paths must
   become repo-relative with forward slashes, or annotations land nowhere. Tests in Tasks 5–7.

---

## File structure

```
quality-gate/
  compose.yml
  README.md
  contracts/openapi.yaml
  presets/default/checkstyle.xml
  presets/default/pmd-ruleset.xml
  runner/Dockerfile                    # ARG JAVA_VERSION (17|21|25); maven + pre-fetched pinned plugins; /qg/presets
  runner/prefetch-pom.xml              # resolves pinned plugin artifacts at image build time
  app/pom.xml
  app/Dockerfile                       # JVM image + git + docker CLI
  app/src/main/resources/application.properties
  app/src/main/resources/toolset.properties
  app/src/main/resources/db/migration/V1__schema.sql
  app/src/main/resources/templates/…   # Qute
  app/src/main/resources/META-INF/resources/static/htmx.min.js, app.css
  app/src/main/java/dev/qualitygate/
    config/      domain/model (QualityConfig, ModuleConfig, …) application/(port, service) infrastructure/yaml
    finding/     domain/model (Finding, RawFinding, Severity, Category, BaselineStatus, GateResult, Scores)
                 domain/service (Fingerprinter, BaselineDiff, DiffScope, Gate, Scoring)
    analysis/    domain/model (Job, JobStatus, Run, RunStatus, Trigger, ConfigKey)
                 application/port/out (ContainerRunnerPort, WorkspacePort, AnalyzerAdapter, RunStorePort, JobQueuePort)
                 application/service (Orchestrator, Worker, MavenCommandBuilder, BaselineResolver)
                 infrastructure/adapter/{checkstyle,pmd,spotbugs,archunit}, infrastructure/docker, infrastructure/git,
                 infrastructure/persistence
    github/      api (WebhookResource, SetupResource) application (port in/out, service: WebhookService,
                 ReconciliationService, CheckPublisher, CheckRenderer) infrastructure (GitHubApiClient, AppAuth,
                 CredentialStore)
    report/      api (ReportResource JSON, SarifResource, DashboardResource Qute) application (ReportQueryService,
                 SarifExporter)
    shared/      error, crypto (AesGcm), time
  app/src/test/java/dev/qualitygate/…  (mirrors main; fixtures in src/test/resources/fixtures/)
.quality.yml
```

---

### Task 1: Scaffold the app, schema and architecture test

**Files:**
- Create: `quality-gate/app/pom.xml`, `app/src/main/resources/application.properties`, `toolset.properties`,
  `db/migration/V1__schema.sql`, `app/src/test/java/dev/qualitygate/architecture/ArchitectureTest.java`,
  `app/src/test/java/dev/qualitygate/HealthIT.java`, `quality-gate/contracts/openapi.yaml` (info + empty paths)

**Interfaces:**
- Produces: Maven module at `quality-gate/app`. Database is an embedded SQLite file (`qg.data-dir`, default `./data/quality-gate.db`; in compose a volume `qg-data`). Tests use a temp file, so there are no Testcontainers. **Spike first:** before anything else, prove that Quarkus 3.40.1.1 + Java 25 + Flyway + Hibernate ORM/Panache work against SQLite (candidate: `org.xerial:sqlite-jdbc` with Hibernate's community SQLite dialect, or a Quarkiverse JDBC SQLite extension if one exists for 3.40). If it does not, switch to `quarkus-jdbc-h2` in file mode and record the choice in `toolset.properties` comments. Either way the schema below must run on both: no `jsonb`, no `uuid` type, no `FOR UPDATE SKIP LOCKED`.
  `quarkus.http.host=127.0.0.1`, `quarkus.http.port=8787`. Config prefix `qg.` (`@ConfigMapping QgConfig`:
  `secretKey`, `workspaceVolume`, `cacheVolume`, `runnerImagePrefix`, `analysisTimeout` (Duration, default 20m),
  `memory` ("4g"), `cpus` ("2"), `concurrency` (1), `reconcileInterval` ("10m"), `publicDashboardUrl`
  ("http://127.0.0.1:8787")).
- Schema tables (schema `quality_gate`):
  - `app_credentials(id=1, app_id, slug, client_id, client_secret_enc, webhook_secret_enc, private_key_enc, smee_url, created_at)`
  - `installation(id, account_login, created_at, deleted_at)`
  - `repository(id, installation_id, owner, name, default_branch, active)`
  - `job(id uuid, repository_id, sha, trigger, pr_number, pr_base_sha, pr_head_repo_fork, config_key, status, depends_on_job_id, check_run_id, created_at, started_at, finished_at, error)`
    with a unique index on `(repository_id, sha, trigger_kind, coalesce(pr_number,0), config_key)` where status not in ('cancelled')
  - `analysis_run(id uuid, job_id, repository_id, sha, ref, pr_number, base_run_id, baseline_sha, config_key, config_snapshot text, config_hash, toolset_version, tool_versions text /*JSON*/, status, gate, scores text /*JSON*/, kloc numeric, log text, started_at, finished_at)`
  - `finding(id uuid, run_id, fingerprint, tool, rule, rule_url, category, severity, file, line, end_line, message, baseline_status, in_diff, gating, first_seen_sha, first_seen_at, auto_fixable, evidence text /*JSON*/, remediation)`
    with an index on `(run_id, fingerprint)`
  - `raw_report(id, run_id, tool, name, content bytea)`
- ArchitectureTest: the same rules as `server/…/ArchitectureTest.java` (domain purity, api ↛ infrastructure, no
  cross-feature reach except `application.port.in`, `shared` ↛ features). Features list:
  `config, finding, analysis, github, report`.

- [ ] **Step 1:** Write `HealthIT` (`@QuarkusTest`): `GET /q/health/ready` returns 200, and Flyway has applied V1
  (`select count(*) from quality_gate.finding` = 0). Write ArchitectureTest adapted from server.
- [ ] **Step 2:** Run `mvn -f quality-gate/app/pom.xml verify`. Expected: FAIL (no app yet).
- [ ] **Step 3:** Create the pom (parent BOM `io.quarkus.platform:quarkus-bom:3.40.1.1`, `maven.compiler.release` 25,
  extensions listed in Tech Stack plus `quarkus-smallrye-health`), properties, schema, and an empty contract.
- [ ] **Step 4:** Run `mvn -f quality-gate/app/pom.xml verify`. Expected: PASS.
- [ ] **Step 5:** Commit: `feat(quality-gate): scaffold app, schema, architecture rules`.

### Task 2: Finding domain and fingerprinting

**Files:**
- Create: `finding/domain/model/{Severity,Category,BaselineStatus,RawFinding,Finding}.java`,
  `finding/domain/service/Fingerprinter.java`
- Test: `finding/domain/service/FingerprinterTest.java`

**Interfaces:**
- Produces:
  - `enum Severity { BLOCKER, CRITICAL, MAJOR, MINOR, INFO; boolean atLeast(Severity other); }`
  - `enum Category {…}` per Global Constraints.
  - `enum BaselineStatus { NEW, EXISTING }`
  - `record RawFinding(String tool, String rule, String ruleUrl, Category category, Severity severity, String file, Integer line, Integer endLine, String message, Map<String,String> rawEntry)`
    where `file` is repo-relative with `/`, or null.
  - `record Finding(UUID id, String fingerprint, RawFinding raw, List<String> snippet, int snippetStartLine, BaselineStatus status, boolean inDiff, boolean gating, String firstSeenSha, Instant firstSeenAt, boolean autoFixable, String remediation)`
  - `final class Fingerprinter { List<String> fingerprints(List<RawFinding> findings, Function<String, List<String>> fileLines); }`
    returns fingerprints in input order. Formula per spec §7: `sha256(tool|rule|file|normalized(lines line..endLine)|occurrenceIndex)`.
    Normalization strips `\r`, trims, and collapses whitespace runs to one space. No file → message replaces
    content. Occurrence index counts identical (tool, rule, file, content) tuples ordered by line.

- [ ] **Step 1:** Write the tests:
  - `sameFindingAfterLinesInsertedAbove_keepsFingerprint`: line 10 → 15 with the same content gives an equal fingerprint.
  - `contentChange_changesFingerprint`
  - `crlfAndLf_sameFingerprint`
  - `duplicateFindingsInFile_getDistinctFingerprints_andRemovingFirstKeepsSecondsFingerprint`: after the first is
    removed, the remaining one has occurrence index 0. Assert the remaining fingerprint equals the base's *first*
    fingerprint. This is intended: identical duplicates are interchangeable.
  - `noFile_usesMessage`
  - `severityAtLeast`: `MAJOR.atLeast(MAJOR)` and `CRITICAL.atLeast(MAJOR)` are true; `MINOR.atLeast(MAJOR)` is false.
- [ ] **Step 2:** Run `mvn -f quality-gate/app/pom.xml test -Dtest=FingerprinterTest`. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run the same command. Expected: PASS.
- [ ] **Step 5:** Commit: `feat(quality-gate): finding model and content-based fingerprints`.

### Task 3: `.quality.yml` config, presets and module detection

**Files:**
- Create: `config/domain/model/{QualityConfig,ModuleConfig,ToolConfig,ConfigError}.java`,
  `config/application/port/in/LoadConfigUseCase.java`, `config/application/service/ConfigService.java`,
  `config/infrastructure/yaml/YamlConfigParser.java`, `quality-gate/presets/default/{checkstyle.xml,pmd-ruleset.xml}`
- Test: `config/application/service/ConfigServiceTest.java`, `presets/PresetSeverityTest.java`

**Interfaces:**
- Produces:
  - `record QualityConfig(int javaVersion, List<String> modules, Severity failOn, boolean allowForks, ToolConfig checkstyle, ToolConfig pmd, SpotbugsConfig spotbugs, boolean architecture, List<String> warnings, String rawYaml, String hash)`
  - `record ToolConfig(boolean enabled, String ref)`. `ref` is `preset:<name>` or a repo path.
  - `record SpotbugsConfig(boolean enabled, boolean findsecbugs, String threshold)`
  - `sealed interface ConfigResult permits ConfigResult.Ok, ConfigResult.Invalid`, where `Invalid(List<String> errors)`.
  - `LoadConfigUseCase.load(Path checkoutRoot) → ConfigResult`. Reads `.quality.yml` from the root. A missing file gives
    the defaults from spec §6 (java 25 default is wrong for other repos: when absent, default `javaVersion` = 21
    unless `maven.compiler.release`/`release` is found in the module pom, then that value). Module auto-detect works
    as in spec §6. A `hash` is sha256 of rawYaml plus the contents of every referenced repo-path config file.
    Unknown keys produce `warnings`. A repo-path ref to a missing file is `Invalid("checkstyle.config: file not found: <path>")`.
  - Preset XMLs implement the "Default preset gating" list in spec §6 verbatim (rule names, maxima, severities).

- [ ] **Step 1:** Write the tests with temp-dir checkouts:
  - `absentFile_defaultsAndDetectsSingleModule`: dir `server/pom.xml` with `<maven.compiler.release>25` gives modules
    `[server]` and java 25.
  - `ambiguousModules_invalidWithHowToFix`: two subdirs with poms, no root pom, gives an Invalid whose message
    contains `quality.java.modules`.
  - `fullExample_parsesAllFields`: the spec §6 YAML.
  - `unknownSlice2Keys_warnNotFail`: `formatting:` and `testing:` give Ok with 2 warnings.
  - `missingRepoPathCheckstyle_invalid` (Review Focus 4).
  - `hashChangesWhenReferencedFileChanges`
  - `PresetSeverityTest`: parse `presets/default/checkstyle.xml`, assert `MethodLength` has severity `error` and
    `max=80`, and `CyclomaticComplexity` `max=15`; parse the PMD ruleset and assert the `errorprone` rule refs carry
    priority 2.
- [ ] **Step 2:** Run `-Dtest='ConfigServiceTest,PresetSeverityTest'`. Expected: FAIL.
- [ ] **Step 3:** Implement the parser (jackson-dataformat-yaml into a DTO in `infrastructure/yaml`, mapped to the
  domain), the service and the preset files. Unit tests read presets from `../presets` relative to the module.
- [ ] **Step 4:** Run the same command. Expected: PASS.
- [ ] **Step 5:** Commit: `feat(quality-gate): .quality.yml config and default presets`.

### Task 4: Runner image, Maven command and real fixtures

**Files:**
- Create: `quality-gate/runner/Dockerfile`, `runner/prefetch-pom.xml`,
  `analysis/application/service/MavenCommandBuilder.java`,
  `app/src/test/resources/fixtures/{checkstyle-result.xml,pmd.xml,spotbugsXml.xml,surefire-ArchitectureTest.xml}`,
  `app/src/test/resources/fixtures/README.md` (how they were captured)
- Test: `analysis/application/service/MavenCommandBuilderTest.java`

**Interfaces:**
- Consumes: `QualityConfig` (Task 3), `toolset.properties`.
- Produces:
  - Image tags `qg-runner:<javaVersion>-<toolset.version>`. Based on `maven:3.9-eclipse-temurin-<N>`; presets copied
    to `/qg/presets`; pinned plugins plus the FindSecBugs jar pre-resolved into `/opt/qg-m2` (copied into the cache
    volume on first use via `-Dmaven.repo.local` fallback or seeding; builder's choice). The image runs as a non-root
    user.
  - `MavenCommandBuilder.build(QualityConfig cfg, String module, Toolset toolset) → List<String>` gives the argv run
    inside the container in `/work`. It must: use `-B -ntp -f <module>/pom.xml -DskipITs -Dmaven.test.failure.ignore=true`,
    run `verify`, append the fully qualified checkstyle/pmd/spotbugs goals with pinned versions when enabled, pass
    preset paths `/qg/presets/<name>/…` or `/work/<repo path>`, set `failOnViolation/failOnError=false`, request XML
    output, and include FindSecBugs when `findsecbugs`. Parameters without a CLI user property go through a
    generated `/work/.qg/settings.xml` profile written by the caller. `MavenCommandBuilder.settingsXml(...) → String`
    returns it. It must not touch any repo file.
  - `record Toolset(String version, Map<String,String> versions)`, loaded from `toolset.properties`.
  - Report locations (relative to the module): `target/checkstyle-result.xml`, `target/pmd.xml`,
    `target/spotbugsXml.xml`, `target/surefire-reports/TEST-*.xml`.

- [ ] **Step 1:** Write `MavenCommandBuilderTest`:
  - `allEnabled_containsPinnedGoalsAndSafetyFlags`: assert argv contains
    `org.apache.maven.plugins:maven-checkstyle-plugin:<pin>:check`, `-Dmaven.test.failure.ignore=true`, `-DskipITs`,
    and `-f server/pom.xml`.
  - `disabledTools_omitted`
  - `repoPathCheckstyle_mapsUnderWork`
  - `findsecbugsOff_noPluginInSettings`
- [ ] **Step 2:** Run it. Expected: FAIL.
- [ ] **Step 3:** Implement the builder, Dockerfile and prefetch pom. Choose plugin/engine versions that support
  Java 25 and record them in `toolset.properties`.
- [ ] **Step 4:** Run it. Expected: PASS.
- [ ] **Step 5: Capture fixtures.** Build `docker build --build-arg JAVA_VERSION=25 -t qg-runner:25-<v> quality-gate/runner`.
  Copy `server/` to a temp dir. Run the built argv in the container against the copy, with the default preset.
  Copy the four reports into `fixtures/`. Trim each to ≤40 entries, keeping at least one entry with a `\`/absolute
  path, one FindSecBugs entry if any appears (otherwise hand-add one from FindSecBugs docs and say so in the
  README), and an ArchUnit failure. If `server`'s ArchUnit suite passes, copy it into the temp dir, add one forbidden
  dependency to produce a failure, and note that.
- [ ] **Step 6:** Commit: `feat(quality-gate): runner image, maven invocation, captured fixtures`.

### Tasks 5–7: Analyzer adapters (one task each)

**Shared interface** (`analysis/application/port/out/AnalyzerAdapter.java`, created in Task 5):
```java
public interface AnalyzerAdapter {
    String tool();                                   // "checkstyle" | "pmd" | "spotbugs" | "archunit"
    boolean enabled(QualityConfig cfg);
    List<String> reportGlobs();                       // relative to module dir
    List<RawFinding> parse(List<Path> reports, Path repoRoot, String module);
}
```
Every adapter returns repo-relative `/` paths (strip `/work/`, the container root, and absolute host prefixes; SpotBugs
resolves `sourcepath` against `<module>/src/main/java`). Mapping tables are copied verbatim from spec §7.

- **Task 5: `CheckstyleAdapter`** (+ the interface). Tests in `CheckstyleAdapterTest`:
  - `parsesFixture_countAndFirstEntry`: assert the exact count and the first entry's rule/file/line from the fixture.
  - `severityMapping`: error→MAJOR, warning→MINOR, info→INFO.
  - `absolutePath_madeRepoRelative`: Review Focus 5.
  - `rule` = short check name (`MethodLengthCheck` → `MethodLength`).
- **Task 6: `PmdAdapter` and `SpotbugsAdapter`.** Tests:
  - PMD priority mapping 1→CRITICAL, 2→MAJOR, 3→MINOR, 4/5→INFO; `ruleUrl` from `externalInfoUrl`.
  - SpotBugs rank mapping 1–4/5–9/10–14/15–20.
  - Category: SECURITY bugs or FindSecBugs pattern → SECURITY; STYLE/BAD_PRACTICE → CODE_STYLE; else BUG.
  - `sourcepath` resolution.
- **Task 7: `ArchUnitAdapter`.** Parse surefire XML `<failure message>` and body for `Architecture Violation`
  blocks. One RawFinding per violation line. Rule = the text inside `Rule '…'`. Severity MAJOR, category ARCHITECTURE.
  File and line come from `(Name.java:123)` resolved to the repo path by searching `<module>/src/main/java` for the
  class's package path. Lines without a location get `file=null`. Non-ArchUnit test failures are ignored here but
  counted by `countTestFailures(List<Path>) → int`. Tests:
  - `parsesFixtureViolations`
  - `violationWithoutLocation_fileNull`
  - `nonArchFailures_ignoredButCounted`

Each task follows the steps: failing test → run (`-Dtest=<Name>Test`, FAIL) → implement → run (PASS) → commit
`feat(quality-gate): <tool> adapter`.

### Task 8: Baseline diff, diff scope, gate and scores

**Files:**
- Create: `finding/domain/service/{BaselineDiff,DiffScope,Gate,Scoring}.java`,
  `finding/domain/model/{GateResult,Scores,PrDiff,ChangedFile}.java`
- Test: one test class per service.

**Interfaces:**
- Produces:
  - `record ChangedFile(String path, String previousPath, String patch)`. `patch` null means the whole file changed.
  - `record PrDiff(List<ChangedFile> files) { Map<String,String> renames(); boolean touches(String file, int line, int endLine); }`
    `touches` parses unified-diff hunks: new-side added lines (`+`) count, context lines do not.
  - `BaselineDiff.classify(List<Finding> head, Set<String> baseFingerprints) → List<Finding>` sets NEW/EXISTING. Base
    fingerprints are recomputed for renamed paths by the caller (the Orchestrator holds the base findings and
    re-fingerprints with `PrDiff.renames()`).
    `BaselineDiff.fixed(List<Finding> base, Set<String> headFingerprints) → List<Finding>`.
  - `DiffScope.apply(List<Finding>, PrDiff, Severity failOn) → List<Finding>` sets `inDiff` and `gating` per spec §8:
    gating = NEW and severity ≥ failOn and (inDiff or category ∈ {ARCHITECTURE, SECURITY}). A null PrDiff (push run)
    sets gating false and inDiff false for all.
  - `enum GateResult { PASSED, FAILED, ERROR, NO_BASELINE, SKIPPED_FORK }`;
    `Gate.evaluate(List<Finding>) → GateResult` (PASSED/FAILED only).
  - `record Scores(Map<Category,Integer> byCategory, int overall, Set<Category> measured)`;
    `Scoring.score(List<Finding> all, double kloc, Set<Category> measured) → Scores` using the open findings (NEW+EXISTING).

- [ ] **Step 1:** Write the tests:
  - `renamedFile_findingStaysExisting`
  - `hunkParsing_addedLinesOnly`: hunk `@@ -10,3 +10,4 @@` with one `+` at new line 12 makes line 12 touched and 11 not.
  - `nullPatch_wholeFileTouched`
  - `codeStyleNewOutsideDiff_notGating`
  - `architectureNewOutsideDiff_gating`
  - `securityMinorOutsideDiff_notGating_whenFailOnMajor`
  - `pushRun_nothingGates`
  - `scoring_exampleValues`: KLOC 2.0, 1 MAJOR + 2 MINOR in CODE_STYLE gives penalty 3, score `100 − 10×1.5 = 85`;
    unmeasured categories are absent; overall = mean of measured.
  - `kloc_belowOne_clampedToOne`
- [ ] **Step 2:** Run the four test classes. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run them. Expected: PASS.
- [ ] **Step 5:** Commit: `feat(quality-gate): baseline diff, hybrid diff scope, gate, scoring`.

### Task 9: Persistence (jobs, runs, findings, raw reports)

**Files:**
- Create: `analysis/domain/model/{Job,JobStatus,Trigger,Run,RunStatus,ConfigKey}.java`,
  `analysis/application/port/out/{JobQueuePort,RunStorePort}.java`, `analysis/infrastructure/persistence/**`
  (entities, Panache repositories, mappers)
- Test: `analysis/infrastructure/persistence/PersistenceIT.java` (`@QuarkusTest`, temp-file SQLite)

**Interfaces:**
- Produces:
  - `enum Trigger { PULL_REQUEST, PUSH, RERUN, RECONCILE, BASELINE }`
  - `record ConfigKey(String configHash, String toolsetVersion)`
  - `record Job(UUID id, long repositoryId, String sha, Trigger trigger, Integer prNumber, String prBaseSha, boolean fork, ConfigKey key, JobStatus status, UUID dependsOn, Long checkRunId)`.
    `JobStatus { QUEUED, WAITING, RUNNING, SUCCEEDED, FAILED, CANCELLED }`. The config key may be null until the
    config is resolved; the unique index then uses `''`.
  - `JobQueuePort`:
    - `Optional<Job> enqueueIfAbsent(Job)`: idempotent, returns empty when it is a duplicate.
    - `Optional<Job> claimNext()`: one `UPDATE … WHERE id = (select …) AND status='QUEUED'` in a transaction (concurrency is 1, no row locking needed), only QUEUED jobs whose `dependsOn` is null or terminal.
    - `void cancelSupersededForPr(long repoId, int pr, String keepSha)`
    - `void complete(UUID, JobStatus, String error)`
    - `void attachCheckRun(UUID, long)`
    - `List<Job> active()`
  - `RunStorePort`:
    - `UUID saveRun(Run, List<Finding>, Map<String,byte[]> rawReports)`
    - `Optional<Run> latestSuccessful(long repoId, String sha, ConfigKey)`
    - `List<Finding> findings(UUID runId)`
    - `Optional<Run> run(UUID)`
    - `List<Run> runs(long repoId, String ref, Integer pr, int limit)`
    - `Optional<Instant> firstSeen(long repoId, String fingerprint)`
  - `Run` record mirrors the `analysis_run` columns.

- [ ] **Step 1:** Write `PersistenceIT`:
  - `enqueueTwiceSameKey_oneJob`: Review Focus 3, persistence half.
  - `claimNext_skipsJobsWaitingOnUnfinishedDependency`
  - `cancelSuperseded_cancelsOlderShasOnly`
  - `saveRun_roundTripsFindingsWithEvidenceJson`
  - `latestSuccessful_matchesConfigKey`
- [ ] **Step 2:** Run `-Dtest=PersistenceIT`. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run it. Expected: PASS.
- [ ] **Step 5:** Commit: `feat(quality-gate): job queue and run store`.

### Task 10: GitHub API client and App auth

**Files:**
- Create: `github/application/port/out/GitHubPort.java`, `github/infrastructure/{GitHubApiClient,AppAuth,CredentialStore}.java`,
  `shared/crypto/AesGcm.java`
- Test: `github/infrastructure/GitHubApiClientIT.java` (WireMock), `shared/crypto/AesGcmTest.java`

**Interfaces:**
- Produces `GitHubPort` (all calls are made with an installation token minted and cached in memory until 1 min before
  expiry):
  - `String installationToken(long installationId)`
  - `List<RepoRef> installationRepos(long installationId)`
  - `List<PullRef> openPulls(RepoRef)`, where `PullRef(int number, String headSha, String baseRef, boolean fork)`
  - `String branchHead(RepoRef, String branch)`
  - `String mergeBase(RepoRef, String base, String head)`, via the compare API `merge_base_commit.sha`
  - `List<String> ancestors(RepoRef, String sha, int max)`
  - `PrDiff pullFiles(RepoRef, int number)`, paginated, with `patch` and `previous_filename`
  - `Optional<byte[]> fileAt(RepoRef, String path, String sha)`
  - `long createCheckRun(RepoRef, String sha, String status)`
  - `void updateCheckRun(RepoRef, long id, CheckUpdate update)`, where
    `CheckUpdate(String status, String conclusion, String title, String summary, String text, List<Annotation> annotations)`
  - `ManifestConversion convertManifest(String code)`, via `POST /app-manifests/{code}/conversions`
  - `record RepoRef(long installationId, String owner, String name)`
  - The base URL is configurable (`qg.github.api-url`, default `https://api.github.com`).
  - `AppAuth.jwt()` signs RS256 with `iat = now − 60s` and `exp = now + 9m`.
- `CredentialStore` persists `app_credentials` with secrets encrypted via `AesGcm.encrypt/decrypt(byte[])`.

- [ ] **Step 1:** Write the tests:
  - `AesGcmTest.roundTrip_and_tamperFails`
  - WireMock: `installationToken_cachedUntilNearExpiry`, `pullFiles_followsPagination_andMapsRenames`,
    `updateCheckRun_sendsAnnotations`, `jwtHasExpectedClaims`
- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3:** Implement with the Quarkus REST client or `java.net.http`, plus Jackson.
- [ ] **Step 4:** Run them. Expected: PASS.
- [ ] **Step 5:** Commit: `feat(quality-gate): github api client and app auth`.

### Task 11: Webhooks and reconciliation → jobs

**Files:**
- Create: `github/api/WebhookResource.java`, `github/application/port/in/HandleWebhookUseCase.java`,
  `github/application/service/{WebhookService,ReconciliationService,SignatureVerifier}.java`,
  `analysis/application/port/in/EnqueueAnalysisUseCase.java`
- Test: `github/application/service/SignatureVerifierTest.java`, `github/api/WebhookIT.java`, `ReconciliationIT.java`

**Interfaces:**
- Consumes: `GitHubPort`, `JobQueuePort`.
- Produces:
  - `POST /webhooks/github`: 401 on a bad or missing `X-Hub-Signature-256`, 202 when accepted, 204 for ignored events.
  - `EnqueueAnalysisUseCase.enqueue(EnqueueRequest)`, where
    `EnqueueRequest(RepoRef repo, String sha, Trigger trigger, Integer pr, String baseRef, boolean fork)`. It
    creates the job and the Check run (`queued`), and cancels superseded PR jobs (marking their Check runs
    `cancelled`).
  - Event mapping:
    - `pull_request` opened/synchronize/reopened → PULL_REQUEST
    - `push` to the default branch → PUSH (other branches ignored)
    - `check_run.rerequested` → RERUN for that SHA, keeping the PR context from the check's `pull_requests`
    - `installation` and `installation_repositories` → upsert or deactivate `installation`/`repository`, then
      reconcile that installation
  - `ReconciliationService.reconcileAll()` is `@Scheduled(every="${qg.reconcile-interval}")` and also runs on startup.
    For each active repo it enqueues the default-branch head (PUSH) and each open PR head (PULL_REQUEST) via
    `enqueue` (idempotent).

- [ ] **Step 1:** Write the tests:
  - `SignatureVerifierTest`: valid passes; tampered body, a missing header and a wrong secret fail; the comparison is
    constant-time (uses `MessageDigest.isEqual`).
  - `WebhookIT`: `prOpened_createsJobAndQueuedCheck`; `sameDeliveryTwice_oneJob` (Review Focus 3); `pushToFeatureBranch_ignored`;
    `synchronize_cancelsOlderPrJob`
  - `ReconciliationIT`: `jobsForUnanalyzedHeads_noDuplicatesWithWebhookJob`
- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run them. Expected: PASS.
- [ ] **Step 5:** Commit: `feat(quality-gate): webhooks, reconciliation, enqueue`.

### Task 12: Workspace and container runner

**Files:**
- Create: `analysis/application/port/out/{WorkspacePort,ContainerRunnerPort}.java`,
  `analysis/infrastructure/git/GitWorkspace.java`, `analysis/infrastructure/docker/DockerCliRunner.java`
- Test: `DockerCliRunnerTest.java` (argv assertions, fake process), `RunnerDockerIT.java` (`@Tag("docker")`, profile
  `docker-tests`)

**Interfaces:**
- Produces:
  - `WorkspacePort`:
    - `Path checkout(RepoRef, String sha, String token, UUID runId)`: `git init`, then
      `git -c http.extraHeader="Authorization: …" fetch --depth 1 origin <sha>`, then `checkout`. The token is
      never written to `.git/config`. Path is `<qg.workspace-root>/<runId>`.
    - `void delete(UUID runId)`
  - `ContainerRunnerPort.run(ContainerSpec) → ContainerResult`, where
    `ContainerSpec(String image, UUID runId, List<String> argv, Duration timeout)` and
    `ContainerResult(int exitCode, boolean timedOut, String logTail100, String fullLog)`.
    The argv for `docker run` must include `--rm --network bridge --memory <qg.memory> --cpus <qg.cpus>
    --user 1000:1000 -v <qg.workspace-volume>:/workspaces -w /workspaces/<runId> -v <qg.cache-volume>:/m2`, with
    no `-e` of secrets and no socket mount. `/workspaces/<runId>` plays the role of `/work` in Task 4 (pass the
    workdir into `MavenCommandBuilder`). On timeout it runs `docker kill`.

- [ ] **Step 1:** Write the tests:
  - `DockerCliRunnerTest.argv_hasLimitsAndNoSecrets`: assert there is no `-e` and no `docker.sock`.
  - `timeout_killsContainer`, using a fake process launcher.
  - `RunnerDockerIT.analyzesTinyFixtureProject`: `src/test/resources/fixtures/tiny-maven/`, a 1-class project with
    one `MethodLength` violation and an empty catch. Expect a checkstyle report containing `MethodLength`.
  - `GitWorkspace.tokenNotPersisted`: against a local bare repo served via `file://`; assert `.git/config` has no
    `Authorization`.
- [ ] **Step 2:** Run unit tests and `mvn … verify -Pdocker-tests -Dit.test=RunnerDockerIT`. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run them. Expected: PASS.
- [ ] **Step 5:** Commit: `feat(quality-gate): git workspace and docker runner`.

### Task 13: Orchestrator and worker (the analysis flow)

**Files:**
- Create: `analysis/application/service/{Worker,Orchestrator,BaselineResolver,SnippetReader}.java`,
  `analysis/application/port/out/CheckPublisherPort.java`
- Test: `OrchestratorIT.java` (`@QuarkusTest`, WireMock GitHub, fake `ContainerRunnerPort` that writes the Task 4
  fixtures into the workspace, fake `WorkspacePort` that copies a fixture checkout)

**Interfaces:**
- Consumes: Tasks 2–12.
- Produces:
  - `Worker` (scheduled every 2 s, up to `qg.concurrency` in flight) does `claimNext` → `Orchestrator.execute(job)`.
  - `CheckPublisherPort`:
    - `inProgress(Job)`
    - `complete(Job, Run, List<Finding> newFindings, Summary)`
    - `error(Job, String message, String logTail)`
    - `neutral(Job, String title, String text)`
  - `Orchestrator.execute(Job)` follows spec §5.3 and §8 in this order:
    1. Fork PR and base config `allowForks=false`: neutral `SKIPPED_FORK`, then stop.
    2. Effective config: for PR jobs, read `.quality.yml` and referenced files at `mergeBase` via
       `GitHubPort.fileAt`; for push jobs, read them from the checkout. Invalid → ERROR with the error list.
    3. PR job: resolve the baseline via `BaselineResolver.resolve(repo, mergeBase, key) → BaselineDecision`
       (`Ready(Run)`, `Wait(UUID jobId)`, `None`). It looks for a run on the merge-base, otherwise enqueues a
       BASELINE job and returns `Wait` (the current job is re-queued as WAITING with `dependsOn`). If the BASELINE
       job FAILED, it falls back through up to 20 ancestors to the first successful run with the same key, else
       `None`.
    4. Checkout, write `.qg/settings.xml`, run the container per module, then collect reports.
    5. Non-zero exit with no reports, or a timeout → ERROR (Check `failure`, log tail).
    6. Parse with all enabled adapters → fingerprints (file lines from the checkout) → snippets ±3 → base
       re-fingerprint for renames → classify → DiffScope → gate (`NO_BASELINE` when `None`) → scores (KLOC from
       non-blank lines of `src/main/java` in the modules) → `firstSeen` lookup → save run and raw reports →
       publish → delete the workspace.

- [ ] **Step 1:** Write the tests:
  - `prWithNewCheckstyleInDiff_failsGate`: the fixture base has N findings; the head fixture adds one MethodLength in
    a changed file. Expect gate FAILED, one NEW gating finding, and the check completed `failure`.
  - `newCodeStyleOutsideDiff_passes`
  - `newArchUnitOutsideDiff_fails`
  - `baselineMissing_enqueuesBaselineAndWaits`
  - `baselineBuildFailed_fallsBackToAncestor`
  - `noBaselineAnywhere_neutral`
  - `prConfigChangeIgnored_baseConfigUsed`: the head `.quality.yml` disables checkstyle, but the base enables it, so
    findings still appear and the summary carries the "config changes apply after merge" note.
  - `forkPr_skippedNeutral`
  - `compileFailure_errorWithLogTail`
  - `timeout_error`
  - `workspaceDeletedAfterRun`
- [ ] **Step 2:** Run `-Dtest=OrchestratorIT`. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run it. Expected: PASS.
- [ ] **Step 5:** Commit: `feat(quality-gate): orchestrator, baseline resolution, worker`.

### Task 14: Check run rendering and publishing

**Files:**
- Create: `github/application/service/{CheckRenderer,CheckPublisher}.java` (implements `CheckPublisherPort`),
  `finding/domain/service/RemediationHints.java` with a static map, initially seeded with the top 15 rules in the
  Task 4 fixtures
- Test: `CheckRendererTest.java`, `CheckPublisherIT.java`

**Interfaces:**
- Produces:
  - `CheckRenderer.render(Run, List<Finding> all, List<Finding> fixed, String dashboardUrl, boolean configChangedInPr) → CheckUpdate`
  - Title: `Quality Gate: PASSED|FAILED|ERROR|NO BASELINE`
  - Summary sections, in this order:
    1. Gate line
    2. `N new findings (X gating, Y new outside diff)`
    3. A markdown table `Category | New | Existing | Fixed | Status`
    4. `Overall score`
    5. The baseline SHA, plus a fallback note when one was used
    6. The config note
    7. The dashboard link `…/runs/<id>` with the sentence
       `This link opens the local Quality Gate dashboard and only works on the machine running it.`
  - Annotations: NEW only, sorted gating-first. Level `failure` if gating, else `warning`. The title is `<tool> <rule>`.
    The message is the finding message plus the remediation hint. Capped at 500. Batches of 50 go through successive
    `updateCheckRun` calls; the final call sets the conclusion. When capped, the summary says
    `Showing 500 of N annotations`.
  - Conclusions: PASSED → success, FAILED → failure, ERROR → failure, NO_BASELINE/SKIPPED_FORK → neutral.

- [ ] **Step 1:** Write the tests:
  - `failedRun_summaryTableAndGatingCounts`, asserting the exact table rows for a 3-finding example
  - `annotations_onlyNew_gatingFirst_levels`
  - `over500_capped_andNoted`
  - `CheckPublisherIT.batchesOf50_lastCallHasConclusion`: 120 NEW findings give 3 PATCH calls and the conclusion only
    on the third
  - `conclusionMapping`
- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run them. Expected: PASS.
- [ ] **Step 5:** Commit: `feat(quality-gate): check run summary and annotations`.

### Task 15: JSON API, SARIF and the contract

**Files:**
- Modify: `quality-gate/contracts/openapi.yaml` (paths from spec §9.3 plus schemas `Repo, RunSummary, Finding,
  FindingDetail, Scores, Problem`)
- Create: `report/api/{ReportResource,SarifResource}.java`, `report/api/dto/**`, `report/api/mapper/**`,
  `report/application/port/in/QueryReportsUseCase.java`, `report/application/service/{ReportQueryService,SarifExporter}.java`
- Test: `ReportApiIT.java`, `SarifExporterTest.java`, `ContractTest.java` (every resource path and method exists in the
  contract and vice versa)

**Interfaces:**
- Produces:
  - `GET /api/repos`
  - `GET /api/repos/{owner}/{repo}/runs?ref=&pr=&limit=` (default 30)
  - `GET /api/runs/{id}`
  - `GET /api/runs/{id}/findings?status=new|new_outside_diff|existing|fixed&category=&severity=&tool=&file=`
  - `GET /api/findings/{id}`
  - `GET /api/runs/{id}/sarif` (`application/sarif+json`)
  - `POST /api/runs/{id}/rerun` returns 202 and enqueues RERUN
  - Errors use the shared `Problem` shape, with 404 for an unknown id.
  - SARIF 2.1.0: one `run` per tool, `results` for NEW and EXISTING findings, `partialFingerprints["qualityGate/v1"]`,
    `level` mapping BLOCKER/CRITICAL/MAJOR → error, MINOR → warning, INFO → note, and `properties` carrying
    `baselineStatus`, `inDiff` and `gating`.

- [ ] **Step 1:** Write the tests:
  - `SarifExporterTest.validStructure_andFingerprints` (check `$schema`, `version` "2.1.0", one run per tool, result
    count)
  - `ReportApiIT.filtersByStatusAndCategory`, `unknownRun_404Problem`, `rerun_enqueues`
  - `ContractTest`
- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3:** Implement contract-first: write the YAML, then the resources.
- [ ] **Step 4:** Run them. Expected: PASS.
- [ ] **Step 5:** Commit: `feat(quality-gate): json api, sarif export, contract`.

### Task 16: App setup (manifest flow) and setup page

**Files:**
- Create: `github/api/SetupResource.java`, `templates/setup.html`, `github/application/service/SetupService.java`
- Test: `SetupIT.java`

**Interfaces:**
- Produces:
  - `GET /setup` shows the Docker check (runs `docker version`), the App status, and the forwarder status (last
    webhook time). With no App, it shows a form that POSTs the manifest to `https://github.com/settings/apps/new`
    (or `/organizations/<org>/settings/apps/new` if an org is entered). The manifest fields are:
    `name` "Quality Gate (<hostname>)", `url`, `hook_attributes.url` = the smee URL,
    `redirect_url` = `http://127.0.0.1:8787/setup/callback`, `public` false, the permissions and events from spec §5.1.
  - The smee channel is created by following the redirect of `https://smee.io/new` and stored. The forwarder reads
    it from `GET /setup/smee-url` (plain text) on start.
  - `GET /setup/callback?code=` → `convertManifest` → stores credentials encrypted → redirects to `/setup`, which then
    shows `https://github.com/apps/<slug>/installations/new`.
  - All pages except `/setup*`, `/webhooks/github` and `/static/*` redirect to `/setup` while no App exists.

- [ ] **Step 1:** Write the tests:
  - `noApp_redirectsToSetup`
  - `manifestFormContainsPermissionsAndEvents`: parse the hidden JSON; assert checks=write, contents=read,
    pull_requests=read, metadata=read, and the 5 events.
  - `callback_storesEncryptedCredentials`: the WireMock conversion response; the DB has no plaintext PEM.
- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run them. Expected: PASS.
- [ ] **Step 5:** Commit: `feat(quality-gate): github app setup via manifest`.

### Task 17: Dashboard pages

**Files:**
- Create: `report/api/DashboardResource.java`, `templates/{layout,repos,repo,run,finding,queue}.html`,
  `report/application/service/Sparkline.java` (inline SVG), `static/htmx.min.js` (pinned, vendored), `static/app.css`
  (light/dark via `prefers-color-scheme`)
- Test: `DashboardIT.java`, `SparklineTest.java`

**Interfaces:**
- Consumes: `QueryReportsUseCase`, `EnqueueAnalysisUseCase`, `JobQueuePort.active()`.
- Produces pages exactly as spec §10:
  - `/` (repos)
  - `/repos/{owner}/{repo}` (trend over the last 30 default-branch runs: overall and per category, finding counts;
    runs; open PRs)
  - `/runs/{id}` (header, scores, counters `new / new outside diff / existing / fixed / gating`, tabs New (split into
    in diff / outside diff), Existing, Fixed, filters via htmx `hx-get` on `/runs/{id}/findings-fragment`, grouping
    by file, buttons Re-run / JSON / SARIF / Build log at `/runs/{id}/log`)
  - `/findings/{id}` (rule + link, message, snippet with the line highlighted, GitHub blob link
    `https://github.com/<o>/<r>/blob/<sha>/<file>#L<line>`, first seen, remediation, raw evidence JSON with a copy
    button)
  - `/queue` (jobs with a cancel button → `POST /queue/{id}/cancel`)
  - A scoring explanation block on the run page, with the formula and the weights.
  - `Sparkline.svg(List<Integer> values, int width, int height) → String`

- [ ] **Step 1:** Write the tests:
  - `SparklineTest.emptyAndSinglePoint_noNaN`
  - `DashboardIT.runPage_showsGateCountersAndTabs`
  - `fragmentFilter_returnsOnlyMatching`
  - `findingPage_hasBlobLinkAndEvidence`
  - `unmeasuredCategory_showsNotMeasured`
  - `queueCancel_cancelsJob`
- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run them. Expected: PASS. Then open `http://127.0.0.1:8787` in `quarkus:dev` with seeded data and
  check every page in light and dark mode.
- [ ] **Step 5:** Commit: `feat(quality-gate): dashboard`.

### Task 18: Compose stack, README, repo config and end-to-end acceptance

**Files:**
- Create: `quality-gate/compose.yml`, `quality-gate/app/Dockerfile`, `quality-gate/README.md`, `.quality.yml` (root),
  `quality-gate/.env.example`
- Modify: root `.gitignore` (`quality-gate/.env`)

**Interfaces:**
- `compose.yml` services:
  - `app`: built from `app/Dockerfile`; mounts `qg-data:/data` (SQLite file),  `/var/run/docker.sock`, `qg-workspaces:/workspaces`; env
    `QG_SECRET_KEY` and `QG_WORKSPACE_VOLUME=quality-gate_qg-workspaces` (the compose-prefixed name, so sibling
    containers mount the same volume); `127.0.0.1:8787:8787`
  - `forwarder`: node image running a pinned `smee-client` with `--target http://app:8787/webhooks/github`, URL from
    `app:/setup/smee-url`, restarting until set
  - `runner-build`: profile `build`, builds the `qg-runner:25-<v>` and `21`/`17` images
  - Volumes: `qg-data`, `qg-m2`, `qg-workspaces`
- Root `.quality.yml` for vehicle-passport: `java.version: 25`, `modules: [server]`, `fail_on: MAJOR`, all four tools
  on with preset `default`.
- README: prerequisites (Docker Desktop), `docker compose --profile build build`, `docker compose up -d`,
  `/setup` walkthrough, installing on a repo, making `Quality Gate` a required check in branch protection, what
  happens while the app is off (reconciliation), troubleshooting (forwarder, Docker socket on Windows, first-run
  Maven cache).

- [ ] **Step 1:** Run `docker compose -f quality-gate/compose.yml --profile build build && docker compose -f quality-gate/compose.yml up -d`.
  Expected: `curl -s 127.0.0.1:8787/q/health/ready` returns `UP`, and `/setup` renders.
- [ ] **Step 2:** Manual acceptance (spec §11 done-criterion; needs the user for the GitHub App creation click):
  1. Create the App via `/setup` and install it on `vehicle-passport`.
  2. Push the branch `qg-acceptance` off `master` with one added method over 80 lines in a `server` service class and
     one `api` class importing an `infrastructure` class. Open a PR.
  3. Expected:
     - The `Quality Gate` Check concludes `failure`.
     - The NEW gating findings are exactly the MethodLength one and the ArchUnit one.
     - The dashboard run page shows them under New, in diff.
     - The `master` baseline run exists.
- [ ] **Step 3:** Close the PR and delete the `qg-acceptance` branch.
- [ ] **Step 4:** Commit: `feat(quality-gate): compose stack, readme, repo config`.

---

## Self-review notes

- Spec coverage: §5.1 → T10/T11/T16; §5.2 → T11; §5.3 → T9/T12/T13; §5.4 → T4/T7; §6 → T3; §7 → T2/T5–7; §8 → T8/T13;
  §9.1 → T14; §9.2 → T8; §9.3 → T15; §10 → T17; §12 → T18; §13 → the tests throughout, runner IT in T12, manual
  e2e in T18.
- Slice 2 is out of this plan and gets its own short spec.
