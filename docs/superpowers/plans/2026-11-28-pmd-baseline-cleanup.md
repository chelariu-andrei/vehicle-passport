# PMD baseline cleanup — plan

**Goal:** Fix the existing findings that were downgraded to advisory in `server/config/pmd-ruleset.xml`, then restore those rules to priority 2 so they fail the build for new code.

**Spec:** the review in this session: the gate must stop new bugs, and the 9 downgraded rules ("advisory until the existing findings are fixed") are the gap. No separate spec file.

## Global Constraints

- Work in `server/`. Keep behaviour identical: same exception types, same messages, same HTTP results. Only add a cause, narrow a type, or restructure a statement.
- Hexagonal rules in `.claude/ARCHITECTURE.md` still hold (domain imports no Quarkus/JPA/JAX-RS). ArchUnit tests must stay green.
- Where dropping a cause or ignoring a value is intentional (for example to avoid leaking details), keep it and add `// NOPMD <rule>: <one-line reason>` on that line instead of changing behaviour.
- Never edit `server/config/` other than flipping the named rules back to `<priority>2</priority>` (and removing the "advisory" comment). Never add suppressions to `pom.xml`.
- Format with `mvn -Pquality spotless:apply` before finishing (Palantir, only changed files).
- Done means: `mvn -Pquality verify -DskipTests` is BUILD SUCCESS and `mvn test` is green, run from `server/`.
- The findings list is in `docs/superpowers/plans/2026-11-28-pmd-baseline-cleanup.findings.txt` (rule, file, line; lines may have shifted).

## Task 1: PreserveStackTrace (26 findings)

Files: every file listed under `PreserveStackTrace` in the findings file.

- [ ] Add the original exception as the cause where a new exception is thrown from a catch block (`new X(msg, e)` or `initCause`). If the exception class has no cause constructor, add one (domain exceptions stay framework-free).
- [ ] Flip `PreserveStackTrace` to priority 2 in `server/config/pmd-ruleset.xml`.
- [ ] Run the Done commands. Commit: `fix(server): keep the cause when rethrowing (PMD PreserveStackTrace)`.

## Task 2: The other eight rules (18 findings)

Rules: `ReturnEmptyCollectionRatherThanNull` (3), `CloseResource` (1), `AvoidInstanceofChecksInCatchClause` (1), `AssignmentInOperand` (2), `LooseCoupling` (5), `CompareObjectsWithEquals` (3), `EmptyCatchBlock` (1), `OneDeclarationPerLine` (2).

- [ ] Fix each listed finding. `ReturnEmptyCollectionRatherThanNull`: only change it if no caller relies on `null` (grep callers; if one does, update it too, or use NOPMD with the reason). `LooseCoupling`: declare the interface type (`List`, `Map`), not the implementation.
- [ ] Flip those eight rules to priority 2 in `server/config/pmd-ruleset.xml`.
- [ ] Run the Done commands. Commit: `fix(server): clear the downgraded PMD findings and restore the rules to priority 2`.
