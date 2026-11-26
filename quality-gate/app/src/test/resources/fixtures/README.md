# Analyzer report fixtures

Real reports captured on 2026-11-25 by running the runner image against copies of this repository's `server/`
module. They feed the analyzer adapter tests (Tasks 5 to 7).

## Toolset

`toolset.version=1` (see `app/src/main/resources/toolset.properties`): maven-checkstyle-plugin 3.6.0 with
Checkstyle 14.4.0, maven-pmd-plugin 3.28.0 with PMD 7.29.0, spotbugs-maven-plugin 4.10.5.0 with SpotBugs 4.10.5,
FindSecBugs 1.14.0. The image is Maven 3.9.16 on Temurin 25.0.4.1.

## How they were captured

1. Image built from `quality-gate/`:
   `docker build -f runner/Dockerfile --build-arg JAVA_VERSION=25 --build-arg TOOLSET_VERSION=1 -t qg-runner:25-1 .`
2. Workspace `run-1`: `server/` and `contracts/` (the server build reads `../contracts/openapi.yaml`) copied with
   `tar` into a temp directory, excluding `server/target` and `server/*.log`.
3. `MavenCommandBuilder.build(...)` and `settingsXml(...)` were called with the default configuration (Java 25,
   module `server`, Checkstyle and PMD `preset:default`, SpotBugs on with FindSecBugs, threshold `medium`), the
   toolset from `toolset.properties` and workDir `/workspaces/run-1`. The settings went to
   `<workspace>/.qg/settings.xml`. The argv was run unchanged:

   ```
   docker run --rm --memory 4g --cpus 2 -v <workspace>:/workspaces/run-1 -v qg-m2-fixture:/home/qg/.m2 \
     -w /workspaces/run-1 qg-runner:25-1 \
     mvn -B -ntp -s /workspaces/run-1/.qg/settings.xml -f server/pom.xml -Dmaven.repo.local.tail=/opt/qg-m2 \
       -DskipITs -Dmaven.test.failure.ignore=true \
       -Dcheckstyle.config.location=/qg/presets/default/checkstyle.xml -Dcheckstyle.failOnViolation=false \
       -Dcheckstyle.consoleOutput=false -Dcheckstyle.output.format=xml -Dcheckstyle.includeResources=false \
       -Dcheckstyle.includeTestResources=false -DtargetJdk=25 -Dformat=xml -Dpmd.failOnViolation=false \
       -DlinkXRef=false -Dspotbugs.xmlOutput=true -Dspotbugs.failOnError=false -Dspotbugs.threshold=Medium \
       -Dspotbugs.maxHeap=1024 verify \
       org.apache.maven.plugins:maven-checkstyle-plugin:3.6.0:check \
       org.apache.maven.plugins:maven-pmd-plugin:3.28.0:pmd \
       com.github.spotbugs:spotbugs-maven-plugin:4.10.5.0:spotbugs
   ```
   BUILD SUCCESS. All 18 `server` ArchUnit rules passed on the unmodified code.
4. Workspace `run-2`: the same copy plus one forbidden dependency, appended to
   `server/src/main/java/com/vehiclepassport/server/vehicle/api/mapper/VehicleDtoMapper.java`:

   ```java
   /** Quality Gate fixture only: forbidden api -> infrastructure dependency. */
   public boolean isPersistent(Object o) {
       return o instanceof com.vehiclepassport.server.vehicle.infrastructure.persistence.entity.VehicleEntity;
   }
   ```
   It ran with the same argv (workDir `/workspaces/run-2`). BUILD SUCCESS with 2 of 18 ArchUnit rules failing
   (`api_does_not_reach_infrastructure` and `nothing_depends_on_infrastructure`, each at `VehicleDtoMapper.java:61`).
5. Extra SpotBugs run on `run-1`, used only for the FindSecBugs entries: the medium-threshold run had no FindSecBugs
   bug (148 bugs: EI_EXPOSE_REP/EI_EXPOSE_REP2, one NP, one CT). It was repeated with
   `-Dspotbugs.threshold=Low -Dspotbugs.outputXmlFilename=spotbugsXml-low.xml` and only the
   `com.github.spotbugs:spotbugs-maven-plugin:4.10.5.0:spotbugs` goal. That run found 47 SECURITY bugs.

Paths in every report are container-rooted (`/workspaces/run-1/...`, `/workspaces/run-2/...`, `/home/qg/.m2/...`).

## Files and trimming

The XML trimming used a throwaway DOM script. Nothing inside an entry was edited.

| File | Source | Trimming |
|---|---|---|
| `checkstyle-result.xml` | run-1 `server/target/checkstyle-result.xml` | All 27 `<error>`s kept (11 at `error`, 16 at `warning`). Of the 448 files with no errors, only the first was kept. Every `file` name is an absolute container path. |
| `pmd.xml` | run-1 `server/target/pmd.xml` | 47 violations cut to 40 by dropping the last 7 `PreserveStackTrace` violations (19 remain). Files left empty were dropped. |
| `spotbugsXml.xml` | run-1 `server/target/spotbugsXml.xml` (medium) | Kept the first 18 `EI_EXPOSE_REP`, the first 18 `EI_EXPOSE_REP2`, the `NP_NULL_ON_SOME_PATH_FROM_RETURN_VALUE` and the `CT_CONSTRUCTOR_THROW`. **Spliced in** from the low-threshold run: the first `IMPROPER_UNICODE` (`LegalService.java:24`) and the first `MODIFICATION_AFTER_VALIDATION` (`OcrValues.java:14`), both FindSecBugs with category SECURITY, priority 3 and rank 15. Their `BugPattern`, `BugCode` and the `SECURITY` `BugCategory` were copied too. That makes 40 `BugInstance`s. Only the first 3 `AuxClasspathEntry`s were kept, and the children of `FindBugsSummary` were removed, so its totals no longer match. The output is re-serialized with double quotes. |
| `surefire-ArchitectureTest.xml` | run-2 `server/target/surefire-reports/TEST-com.vehiclepassport.server.architecture.ArchitectureTest.xml` | All 18 test cases kept, 2 with `Architecture Violation` failures. Only the first 4 of the 75 `<property>`s were kept. |

## ci/diffs/*.diff

Captured output of `git diff -M --unified=0 <base> <head>` (default `core.quotepath`) from small throwaway repos, one scenario per file (rename-r075 is an 86% similarity rename). `paths-quote.diff` came from two tree objects built with `git update-index --cacheinfo` because `"` cannot exist in a Windows file name. Do not hand-edit.
