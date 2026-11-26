# Quality Gate slice 2 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give the categories `FORMATTING`, `TESTING`, `DEPENDENCY` and `CONTRACT` (plus secrets under `SECURITY`) a real analyzer, so they stop showing `not measured`.

**Architecture:** Same pipeline as slice 1 and the CI mode: Maven runs in the runner image, analyzers parse reports into `RawFinding`, fingerprints and baseline stay unchanged. Maven-plugin tools (JaCoCo, PIT, CycloneDX) reuse `MavenCommandBuilder` and the `qg.plugin.<id>.*` settings mechanism. Binary tools (google-java-format, gitleaks, osv-scanner, oasdiff) are baked into the image and run as local processes after Maven. A new `PairAnalyzerPort` covers the contract diff, which needs base and head together.

**Tech Stack:** Java 25, Quarkus command mode, JUnit 5 + AssertJ, Maven plugins `jacoco-maven-plugin`, `pitest-maven`, `cyclonedx-maven-plugin`; binaries `google-java-format`, `gitleaks`, `osv-scanner`, `oasdiff`; Docker.

**Spec:** `docs/superpowers/specs/2026-11-26-quality-gate-slice2-design.md` (decisions D1–D11 are binding). Parent: `2026-11-25-quality-gate-design.md`; CI: `2026-11-26-quality-gate-ci-integration-design.md`. Read all three first.

## Global Constraints

- Work only under `quality-gate/`, `.github/workflows/quality-gate.yml` and the repo-root `.quality.yml`. Never modify `server/`. Base package `dev.qualitygate`; `.claude/ARCHITECTURE.md` rules apply; `ArchitectureTest` stays green.
- Every analyzer is **off by default** (spec D1) and implements `AnalyzerPort` (`tool()`, `enabled(cfg)`, `reportGlobs()` under `target/`, `parse(...)`) or `PairAnalyzerPort` (Task 7). Report globs must start with `target/` (the service deletes `target/` before each Maven run and rejects other globs).
- Fail closed: an enabled analyzer without a report fails the analysis (existing behavior in `CheckoutAnalysisService`).
- Tool versions are pinned in `quality-gate/app/src/main/resources/toolset.properties`; every pinned binary also has a sha256 pin and is verified at image build. Bump `toolset.version` in the same commit as any pin change.
- Process env stays the whitelist (`PATH`, `JAVA_HOME`, `MAVEN_*`, `HOME`, `LANG`). No secret, no Docker socket. A secret value found by gitleaks never appears in any output (spec D7).
- Findings use `RawFinding(tool, rule, ruleUrl, category, severity, file, line, endLine, message, rawEntry)`; `file` is repo-relative with `/`.
- Commit per task: `feat(quality-gate): <what>`; trailer as the session requires.

## Review Focus

- A planted secret (e.g. `AKIA...` style token) must not occur anywhere in `report.json`, `report.sarif`, `summary.md`, annotations or logs (Task 5).
- An analyzer whose tool crashes or leaves no report must give ERROR, not a clean pass (every task).
- Tests that need Docker (`PersistenceProfile` Dev Services, Testcontainers) do not run in the sandbox, and by default `*IT` tests are skipped (`-DskipITs`); coverage must state which test scope ran (`testing.scope`, spec D5) instead of reporting a low number as a regression (Task 4).
- PIT on a PR that changes no Java class, or more classes than `max_classes`, must neither fail nor run on everything (Task 8).
- A CVE published today must not turn a PR red when the PR did not touch dependencies: base and head are scanned with the same data (Task 6).

## Task 1: Analyzer seam, config keys, gating and measured categories

**Files:** modify `shared/kernel/QualityConfig.java`, `config/infrastructure/yaml/YamlConfigParser.java`, `config/domain/model/ParsedConfig.java`, `analysis/application/port/out/AnalyzerPort.java`, `finding/domain/service/DiffScope.java`, `ci/domain/service/MeasuredCategories.java`, `github/domain/service/CheckRenderer.java`; create `shared/kernel/Metrics.java`; tests next to each.

**Interfaces:**
- Produces: `AnalyzerPort.categories(): Set<Category>`; `QualityConfig` gains `ToolConfig formatting, ToolConfig jacoco, MutationConfig mutation, ToolConfig dependencies, ToolConfig secrets, ContractConfig contracts` (`record MutationConfig(boolean enabled, int maxClasses)`, `record ContractConfig(boolean enabled, String openapi)`); `CheckoutAnalysis` gains `Map<String,String> metrics`.
- [ ] **Step 1: Write failing tests:** `YamlConfigParserTest.parsesSlice2KeysAndDefaultsThemOff`; `.rejectsOpenapiPathEscapingCheckout`; `DiffScopeTest.dependencyAndContractGateOutsideDiff` (a NEW MAJOR `DEPENDENCY` and `CONTRACT` finding with `inDiff=false` has `gating=true`); `MeasuredCategoriesTest.derivedFromEnabledAnalyzers` (ArchUnit only ⇒ `{ARCHITECTURE}`; jacoco enabled ⇒ adds `TESTING`); `CheckRendererTest.listsMetrics`.
- [ ] **Step 2: Run** `mvn -f quality-gate/app/pom.xml test -Dtest='YamlConfigParserTest,DiffScopeTest,MeasuredCategoriesTest,CheckRendererTest'`. Expected: FAIL.
- [ ] **Step 3: Implement** the config records and parsing (confine `contracts.openapi` with the existing path-confinement helper), `categories()` on the four existing analyzers, `MeasuredCategories.of(cfg, analyzers)` built from enabled analyzers, the `DiffScope` category set `{ARCHITECTURE, SECURITY, DEPENDENCY, CONTRACT}`, and a metrics block in the rendered summary.
- [ ] **Step 4: Run** the full `mvn -f quality-gate/app/pom.xml verify`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(quality-gate): slice 2 analyzer seam and config keys`.

## Task 2: Toolset pins, image and Java 25 spike

**Files:** modify `toolset.properties`, `runner/prefetch-pom.xml`, `runner/Dockerfile`, `runner/quality-gate.sh` (PATH only), `quality-gate/ci/ACCEPTANCE.md`; create `runner/tools.sha256`.

- [ ] **Step 1: Spike (write findings to the ledger).** For each of `jacoco`, `pitest` (+ `pitest-junit5-plugin`), `cyclonedx`, `google-java-format`, `gitleaks`, `osv-scanner`, `oasdiff`: pick the latest release that supports Java 25 class files, run it against `server/` inside the existing runner image, record version, exit code and report path. A tool that cannot read Java 25 classes parks its own task (3, 4, 8) and is reported; do not pin it.
- [ ] **Step 2: Pin** keys `jacoco.plugin`, `pitest.plugin`, `pitest.junit5`, `cyclonedx.plugin`, `gjf`, `gitleaks`, `osv`, `oasdiff`, bump `toolset.version`.
- [ ] **Step 3: Image.** Extend `prefetch-pom.xml` with the three Maven plugins (versions from `toolset.properties`); download the four binaries in the Dockerfile by pinned URL, verify against `runner/tools.sha256` with `sha256sum -c`, install to `/usr/local/bin`, owner root, mode 0755.
- [ ] **Step 4: Test** `CiImageIT.slice2ToolsPresent`: `docker run <image> sh -c 'gjf --version && gitleaks version && osv-scanner --version && oasdiff --version'` exits 0 (use the real binary names the spike found). Run `mvn -f quality-gate/app/pom.xml verify -Pit`. Expected: PASS.
- [ ] **Step 5: Commit** `build(quality-gate): pin and bake slice 2 tools`.

## Task 3: FORMATTING (google-java-format)

**Files:** create `analysis/infrastructure/adapter/formatting/FormattingAdapter.java`, `analysis/infrastructure/process/BinaryToolRunner.java`; modify `CheckoutAnalysisService` to run binary tools after Maven; tests with a fixture of one formatted and one unformatted file.

**Interfaces:** `BinaryToolRunner.run(Path workdir, List<String> argv, Duration timeout): ToolResult(int exit, String stdout, String stderr)` using `ProcessLauncher` with the env whitelist and a bounded log. The adapter writes `target/qg/formatting.txt` (one repo-relative path per line) and parses it.

- [ ] **Step 1: Write failing tests:** `FormattingAdapterTest.oneFindingPerUnformattedFile` (rule `NotFormatted`, category `FORMATTING`, severity MINOR, `line` null, message names the file); `.ignoresFilesOutsideSrc`; `.missingReportFailsClosed`; `FingerprintStabilityTest.nullLineFindingsUseMessage` (same file ⇒ same fingerprint after unrelated edits).
- [ ] **Step 2: Run** them. Expected: FAIL.
- [ ] **Step 3: Implement** `FormattingAdapter` (`tool()` = `formatting`) and the post-Maven binary step: run `gjf --dry-run --set-exit-if-changed <files>` over `src/**/*.java` of the module; exit 1 is not an error.
- [ ] **Step 4: Run** `mvn -f quality-gate/app/pom.xml verify`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(quality-gate): formatting analyzer`.

## Task 4: TESTING from JaCoCo

**Files:** create `analysis/infrastructure/adapter/jacoco/JacocoAdapter.java`; modify `MavenCommandBuilder` (+ test) and `settingsXml`.

- [ ] **Step 1: Write failing tests:** `MavenCommandBuilderTest.addsJacocoPrepareAgentBeforeVerifyAndReportAfter` (argv order: `…:prepare-agent`, `verify`, `…:report`, with `-Djacoco.destFile=target/jacoco.exec`); `JacocoAdapterTest.oneFindingPerMethodWithZeroCoveredInstructions` (fixture `jacoco.xml`: 2 methods, 1 fully missed ⇒ 1 finding, rule `UncoveredMethod`, MAJOR, `TESTING`, line = method line); `.reportsLineCoverageMetric` (`coverage.line` = covered/(covered+missed) to one decimal); `.excludesGeneratedAndTestClasses`; `MavenCommandBuilderTest.scopeHermeticDropsSkipITsAndScopeUnitKeepsIt` (`testing.scope`, spec D5; `all` is rejected unless Docker access is configured); `.noTestsExecutedGivesNoticeNotFindings` (when surefire ran 0 tests, emit metric `coverage.note=no unit tests executed` and zero findings; Review Focus 3).
- [ ] **Step 2: Run** them. Expected: FAIL.
- [ ] **Step 3: Implement.** Report glob `target/site/jacoco/jacoco.xml`; parse with `AdapterSupport.parseXml`; map class `sourcefilename` + package to the repo path under `src/main/java`. Set the argLine via the user property only when the project's pom does not define one (the generated settings profile property `qg.plugin.jacoco.*` mechanism applies).
- [ ] **Step 4: Run** the module tests and `CiImageIT` against `fixtures/ci/full-maven` extended with one untested method. Expected: PASS, one `UncoveredMethod`.
- [ ] **Step 5: Commit** `feat(quality-gate): jacoco analyzer`.

## Task 5: Secrets (gitleaks)

**Files:** create `analysis/infrastructure/adapter/secrets/SecretsAdapter.java`; test with a fixture file containing a fake token.

- [ ] **Step 1: Write failing tests:** `SecretsAdapterTest.mapsToSecurityBlocker` (category `SECURITY`, severity BLOCKER, rule = gitleaks rule id); `.neverStoresTheSecretValue` (fixture gitleaks JSON with `Secret` and `Match` fields; the resulting `RawFinding.message`, `rawEntry` values and snippet do not contain the fixture secret); `ReportLeakTest.endToEndReportsDoNotContainThePlantedSecret` (full CI run on a fixture: grep `report.json`, `report.sarif`, `summary.md`, logs).
- [ ] **Step 2: Run** them. Expected: FAIL.
- [ ] **Step 3: Implement.** Run `gitleaks detect --no-git --redact --report-format json --report-path target/qg/gitleaks.json --source <module-or-root>`; exit 1 means findings, other non-zero is ERROR. `rawEntry` keeps only `RuleID`, `File`, `StartLine`, `EndLine`, `Entropy`; drop `Secret`, `Match`, `Fingerprint`. Snippet capture must skip lines of secret findings (the existing snippet code takes lines by number; add a per-finding opt-out flag).
- [ ] **Step 4: Run** `mvn -f quality-gate/app/pom.xml verify`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(quality-gate): secret scan`.

## Task 6: DEPENDENCY (CycloneDX + osv-scanner)

**Files:** create `analysis/infrastructure/adapter/dependencies/OsvAdapter.java`; modify `MavenCommandBuilder`.

- [ ] **Step 1: Write failing tests:** `MavenCommandBuilderTest.addsCycloneDxMakeAggregateBom` (goal `…cyclonedx-maven-plugin:<v>:makeAggregateBom`, `-DoutputFormat=json`, output `target/bom.json`); `OsvAdapterTest.mapsSeverity` (CRITICAL→CRITICAL, HIGH→MAJOR, MEDIUM→MINOR, LOW→INFO), `.fingerprintContentIsGroupArtifactVersion`, `.sameAdvisoryOnSamePackageInBaseAndHeadIsExisting` (via `BaselineDiff`), `.emptyResultIsNotAnError`.
- [ ] **Step 2: Run** them. Expected: FAIL.
- [ ] **Step 3: Implement.** After Maven, run `osv-scanner scan --sbom target/bom.json --format json --output target/qg/osv.json`; exit 1 means vulnerabilities, others ERROR. File = module `pom.xml`, line null, rule = advisory id, `ruleUrl` = `https://osv.dev/<id>`. Severity from the highest CVSS-derived label in the advisory. Document in the README that this analyzer contacts `osv.dev` with the dependency list (CI only).
- [ ] **Step 4: Run** `mvn -f quality-gate/app/pom.xml verify` and a `CiImageIT` fixture pinned to a known vulnerable version (for example `org.apache.logging.log4j:log4j-core:2.14.1`). Expected: PASS, one or more `DEPENDENCY` findings.
- [ ] **Step 5: Commit** `feat(quality-gate): dependency vulnerability analyzer`.

## Task 7: CONTRACT (oasdiff, pair analyzer)

**Files:** create `analysis/application/port/out/PairAnalyzerPort.java`, `analysis/infrastructure/adapter/contract/OasdiffAdapter.java`; modify `CiGateService`/`AnalysisFeatureAdapter` to call pair analyzers after both trees are analyzed.

**Interfaces:** `PairAnalyzerPort { String tool(); boolean enabled(QualityConfig cfg); List<RawFinding> compare(Path baseRoot, Path headRoot, QualityConfig cfg); }`. Results are all NEW (no base fingerprints exist for them).

- [ ] **Step 1: Write failing tests:** `OasdiffAdapterTest.breakingChangeBecomesContractFinding` (fixtures: base spec with a required response field, head removes it; category `CONTRACT`, severity from oasdiff level ERR→CRITICAL, WARN→MINOR); `.nonBreakingChangeGivesNoFinding`; `.missingSpecInBaseIsSkippedWithNotice`; `.pathOutsideCheckoutRejected`; `CiGateServiceTest.pairFindingsGateAndAppearAsNew`; `.noBaselineSkipsPairAnalyzers`.
- [ ] **Step 2: Run** them. Expected: FAIL.
- [ ] **Step 3: Implement** the port, the adapter (`oasdiff breaking <base> <head> --format json`; file = the spec path, line null) and the wiring: pair analyzers run only when a baseline exists, using the **base** config's `contracts.openapi` path in both trees.
- [ ] **Step 4: Run** `mvn -f quality-gate/app/pom.xml verify`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(quality-gate): openapi breaking-change analyzer`.

## Task 8: TESTING from PIT (mutation)

**Files:** create `analysis/infrastructure/adapter/pit/PitAdapter.java`, `analysis/domain/service/ChangedClasses.java`; modify `MavenCommandBuilder`, `CiArgs` (pass the diff to analysis), `MavenCommandBuilderTest`.

**Interfaces:** `ChangedClasses.of(List<ChangedFile> files, String module, int max): ChangedClasses(List<String> targetClassPatterns, boolean truncated)` (maps `src/main/java/a/b/C.java` to `a.b.C*`).

- [ ] **Step 1: Write failing tests:** `ChangedClassesTest.mapsJavaFilesToPatternsAndIgnoresOthers`; `.truncatesAtMaxClassesAndFlagsIt`; `MavenCommandBuilderTest.addsPitMutationCoverageForTargetClassesOnly` (`-DtargetClasses=…`, `-DoutputFormats=XML`, `-DtimestampedReports=false`, `-DtargetTests` derived from the same packages); `PitAdapterTest.onlySurvivedMutantsBecomeFindings` (`NO_COVERAGE` and `KILLED` ignored), `.ruleIsMutatorName`, `.reportsMutationScoreMetric`; `.noChangedClassesRunsNothingAndIsNotAnError` (Review Focus 4); `.timeoutEndsPitWithNoticeNotError`.
- [ ] **Step 2: Run** them. Expected: FAIL.
- [ ] **Step 3: Implement.** Plugin `org.pitest:pitest-maven:<v>:mutationCoverage` with `pitest-junit5-plugin` as plugin dependency through `qg.plugin.pitest.dependencies`; report glob `target/pit-reports/mutations.xml`; findings at the mutated line, fingerprint content = that line plus the mutator. Run on base and head for the same pattern list (the pattern list comes from the head diff). Separate timeout `qg.mutation-timeout` (default 15m).
- [ ] **Step 4: Run** `mvn -f quality-gate/app/pom.xml verify` and the full-maven fixture with a class whose test misses a boundary. Expected: PASS, one survived mutant.
- [ ] **Step 5: Commit** `feat(quality-gate): pit mutation analyzer`.

## Task 9: Enable in the repo, docs and live demo

**Files:** create root `.quality.yml`; modify `.github/workflows/quality-gate.yml` (cache key adds the new tool pins), `quality-gate/README.md` (table in "What the gate measures"), `quality-gate/ci/ACCEPTANCE.md`.

- [ ] **Step 1:** Add `.quality.yml` with modules `[server]`, java 25 and each analyzer enabled **one per PR** (formatting first, then secrets, dependencies, contracts, jacoco, mutation); this task lands the file with `formatting` and `secrets` on.
- [ ] **Step 2:** Update the README table (status → `measured`) per analyzer actually delivered.
- [ ] **Step 3:** Run the slice 2 live demo PR from spec §7 against the branch holding this work; fix, re-run, record both reports (FAILED then PASSED) in `ACCEPTANCE.md`.
- [ ] **Step 4:** Run `mvn -f quality-gate/app/pom.xml verify` and `bash quality-gate/ci/test/ci-scripts-test.sh`. Expected: PASS.
- [ ] **Step 5: Commit** `docs(quality-gate): slice 2 enabled and accepted`.

## Task 10 (deferred, do not start without a decision): Sonar import

Needs a SonarQube server, a read-only token kept out of the container, and a decision whether to import issues of a Sonar branch analysis or run the scanner in CI. Until the user provides the server, this task stays closed. It would run in the publish step on the host (token there only), map issues to `Finding` with category by rule type, and fingerprint by rule, file and line content.
