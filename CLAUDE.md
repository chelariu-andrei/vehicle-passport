# vehicle-passport

Monorepo: `contracts/` (OpenAPI), `server` (Quarkus), `mobile/` (Expo + expo-router), `infra/`, `docs/`.

- Architecture: @.claude/ARCHITECTURE.md
- Backend rules (auto-loaded for `backend/**`): `.claude/rules/backend-architecture.md`
- `contracts/openapi.yaml` is the source of truth for the API.

## Quality gate (backend)

The gate is Maven + GitHub Actions (`.github/workflows/server-tests.yml`), no separate app. Before saying backend work is done, run `git fetch origin master` (Spotless compares with it) and then, from `server/`:

- `mvn -Pquality verify -DskipTests`: Spotless (Palantir, changed files; fix with `mvn -Pquality spotless:apply`), Checkstyle, PMD, SpotBugs/FindSecBugs, Error Prone. Rules live in `server/config/`.
- `mvn test` (unit + ArchUnit), then the `*IT` and Cucumber suites when behaviour changes.

Fix what the gate reports; never weaken `server/config/` or `pom.xml` to get green (CODEOWNERS covers them).
