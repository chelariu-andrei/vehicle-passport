# Romanian Localization Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every user-visible string in `mobile/` is read through the active language and has Romanian text; dates, numbers, currency and counts follow the language.

**Architecture:** Keep the existing `en` / `ro` overlay / `useStrings` layer in `mobile/src/shared/i18n/`. Add one formatting module, a completeness test that grows namespace by namespace, and a "no direct `en` import" ratchet that shrinks directory by directory. Migrate foundation first, then one feature per task; each task leaves the app working and `npm run check` green. The ratchet becomes a lint rule in the last task.

**Tech Stack:** Expo + expo-router, React Native, TypeScript, Jest (`jest-expo`) + Testing Library, ESLint flat config.

**Spec:** `docs/superpowers/specs/2026-11-25-romanian-localization-design.md`

## Global Constraints

- Scope is `mobile/` only. No change to `contracts/`, `server/`, reminder text from the server, PDF, or legal bodies.
- `ro.ts` mirrors `en.ts` key for key; texts with values are functions or `{param}` templates, one whole sentence each; no joined fragments (fix `en.auth.and`).
- Language tags: `'ro-RO'` for `ro`, `'en-GB'` for `en`; one mapping, in `shared/i18n/format.ts`.
- Romanian diacritics: comma-below `ș ț` plus `ă â î`; never cedilla `ş ţ`.
- Romanian counts: "de" only when n is outside 1–19 modulo 100 (0, 1, 2, 19, 20, 100, 101, 119, 120 → "0 alimentări", "1 alimentare", "2 alimentări", "19 alimentări", "20 de alimentări", "100 de alimentări", "101 alimentări", "119 alimentări", "120 de alimentări").
- Tone and form of address: match the already-translated Account and Auth screens.
- No module-level "current language" singleton; pure modules take `strings: Strings` or `locale: Locale` as an argument.
- Never disable font scaling; long Romanian text wraps, it does not clip. Layout fixes only where text breaks.
- The stored language preference, server settings sync and offline behaviour do not change.
- Existing tests render in English and keep passing; every migrated screen gains at least one Romanian assertion.
- Done for a task means `cd mobile && npm run check` is green.

## Review Focus

1. Language switched while a screen is open: screens update without restart and no memoised model function keeps English text (Task 3 test, repeated in Task 9 manual pass).
2. Counts at the boundaries 0, 1, 2, 19, 20, 101, 119, 120 for every new counted noun (table test per noun, Tasks 1, 4–8).
3. A key present in `en` but absent in `ro` shows English silently, or the raw key path if absent in both (coverage test, Task 2).
4. Long Romanian labels on buttons, chips, tab bar and row titles at large font scale clip or overlap (manual pass, Task 9).
5. Dates and numbers: Romanian month names and separators (`12.345,50`, `mar.`) come out of Hermes `Intl` on both iOS and Android; date-only strings (`2026-03-10`) must not shift a day in any time zone (Task 1 tests; device check Task 9).

---

## Feature migration procedure (used by Tasks 3–8)

Each of those tasks names its **directories** (the files under `mobile/src` and `mobile/app` that import `en`), its **namespaces** (top-level keys of `en`), and its **route** for the Romanian test. For each task, do these steps in order:

- [ ] **P1: List the work.** `grep -rn "i18n/en'" <directories>` (non-test files) and `grep -rn "en\.<namespace>" <directories>`. Every hit is a string to move.
- [ ] **P2: Write the failing Romanian test** `mobile/test/romanian.<feature>.test.tsx`, modelled on `mobile/test/romanian.test.tsx` (`AsyncStorage.setItem('language', 'ro')` in `beforeEach`, `openApp(<route>)`, assert with `screen.findByText(ro.<ns>!.<key>!)`). It asserts the screen title, one button, and one formatted value (date, number or count). Run it: it fails because the screen reads `en`.
- [ ] **P3: Fill `ro.ts`** for the task's namespaces so each mirrors `en.ts`. Counted nouns use `roCount` from Task 1; add a table test for each next to the existing ones in `src/shared/i18n/__tests__/i18n.test.ts`, using the boundary list in Global Constraints.
- [ ] **P4: Switch the code.** Components: `useStrings()` / `useT()` instead of `import { en }`. Pure modules: take `strings` or `locale` as an argument; update their callers and unit tests. Hard-coded `en-GB` / `en-US` formatting moves to `format.ts`.
- [ ] **P5: Tighten the guards.** Add the namespaces to `COVERED_NAMESPACES` in `src/shared/i18n/__tests__/coverage.test.ts` and delete the task's directories from `ALLOWED_EN_IMPORTERS` in `test/i18nImports.test.ts` (both created in Task 2). Run `cd mobile && npm run check`; expect green, including the new Romanian test.
- [ ] **P6: Commit** with `git add -A mobile && git commit -m "feat(mobile): Romanian for <feature>"`.

---

### Task 1: Formatting module

**Files:**
- Create: `mobile/src/shared/i18n/format.ts`, `mobile/src/shared/i18n/__tests__/format.test.ts`
- Modify: `mobile/src/features/fuel/model/fuelDisplay.ts`, `mobile/src/features/fuel/components/FuelScreen.tsx` (its `tag`), `mobile/src/features/fuel/components/FuelCard.tsx`, `mobile/src/features/account/model/deletionDate.ts`

**Interfaces:**
- Produces, all exported from `format.ts`:
  - `localeTag(locale: Locale): 'ro-RO' | 'en-GB'`
  - `formatNumber(locale: Locale, value: number, options?: Intl.NumberFormatOptions): string`
  - `formatCurrency(locale: Locale, amount: number, currency: string): string` (currency shown as code, as `formatMoney` does today)
  - `formatDate(locale: Locale, value: string | Date, options: Intl.DateTimeFormatOptions): string` (a date-only `YYYY-MM-DD` string is read and formatted in UTC so it never shifts a day)
  - `formatMonth(locale: Locale, month: number, style: 'short' | 'long'): string` (`month` is 1–12)
  - `roCount(n: number, one: string, few: string, other: string): string`, returning `"<n> <form>"`: `one` when n is 1, `few` when n is 0 or n mod 100 is 1–19, `other` otherwise (callers pass `other` already containing "de ", e.g. `'de alimentări'`)
  - `useFormat()` returning `{ number, currency, date, month }` bound to the current language.
- Consumes: `Locale` from `shared/i18n/index.ts`.

- [ ] **Step 1: Write failing tests** in `format.test.ts`:
  - `localeTag('ro')` is `'ro-RO'`, `localeTag('en')` is `'en-GB'`.
  - `formatNumber('ro', 12345.5, { minimumFractionDigits: 2 })` is `'12.345,50'`; `'en'` gives `'12,345.50'`.
  - `formatMonth('ro', 3, 'short')` is `'mar.'`; `formatMonth('en', 3, 'short')` is `'Mar'`.
  - `formatDate('ro', '2026-03-10', { day: 'numeric', month: 'long', year: 'numeric' })` is `'10 martie 2026'`, and is unchanged when `process.env.TZ` is `'America/Los_Angeles'` (run the file once under that TZ).
  - `formatCurrency('ro', 250, 'RON')` and `formatCurrency('en', 250, 'RON')` both contain `'RON'` and `'250'`.
  - `roCount` over `[0, 1, 2, 19, 20, 100, 101, 119, 120]` with forms `('alimentare', 'alimentări', 'de alimentări')` returns the nine strings listed in Global Constraints, in order.
- [ ] **Step 2: Run** `cd mobile && npx jest src/shared/i18n/__tests__/format.test.ts`; expect FAIL (module missing).
- [ ] **Step 3: Implement `format.ts`** with the signatures above on top of `Intl.NumberFormat` / `Intl.DateTimeFormat`.
- [ ] **Step 4: Run** the same command; expect PASS.
- [ ] **Step 5: Remove the copied tag mapping.** `fuelDisplay.ts`, `FuelScreen.tsx`, `FuelCard.tsx` and `deletionDate.ts` call `format.ts` instead of their own `locale === 'ro' ? 'ro-RO' : 'en-GB'`. Their public signatures stay, except that a `locale: string` parameter becomes `locale: Locale`; fix callers the type-checker flags. Existing fuel and account tests stay green.
- [ ] **Step 6: Run** `cd mobile && npm run check`; expect green. Commit: `git add -A mobile && git commit -m "feat(mobile): shared locale formatting"`.

---

### Task 2: Guards (completeness test and import ratchet)

**Files:**
- Create: `mobile/src/shared/i18n/__tests__/coverage.test.ts`, `mobile/test/i18nImports.test.ts`
- Modify: `mobile/src/shared/i18n/ro.ts` (gaps the test finds in the already-translated namespaces)

**Interfaces:**
- Produces: `COVERED_NAMESPACES: readonly string[]` in `coverage.test.ts`; `ALLOWED_EN_IMPORTERS: readonly string[]` (directory prefixes relative to `mobile/`) in `i18nImports.test.ts`. Tasks 3–9 edit these two lists.

- [ ] **Step 1: Write `coverage.test.ts`.** For each namespace in `COVERED_NAMESPACES`, walk `en[ns]` and `ro[ns]` together and assert, per leaf: the key exists in `ro`; the type matches (string vs function); a function has the same `length`; a string has the same set of `{param}` names; and a string equal to its English text fails unless its dotted path is in an `IDENTICAL_OK` list (start with brand and unit entries such as `ITP`, `RCA`, `CASCO`). Start `COVERED_NAMESPACES` with the namespaces `ro.ts` already has: `tabs, common, auth, account, privacy, signInMethods, security, appLock, biometricOffer, settings, profile, consent, legal, support, deletion, export, acknowledgements, validation`.
- [ ] **Step 2: Run** `npx jest src/shared/i18n/__tests__/coverage.test.ts`; expect FAIL listing gaps (for instance `en.auth.and` fragments, `errors`-style leftovers).
- [ ] **Step 3: Fix the gaps in `ro.ts`**, including turning `auth.and`-style concatenation into whole templated sentences in both `en.ts` and `ro.ts` and updating the callers. Re-run; expect PASS.
- [ ] **Step 4: Write `i18nImports.test.ts`.** Scan every `.ts`/`.tsx` under `mobile/src` and `mobile/app` (skip `*.test.*`, skip `src/shared/i18n/`) for an import of `i18n/en`; fail if a match lives under a directory not in `ALLOWED_EN_IMPORTERS`. Seed the list with the current importing directories: `src/features/vehicle, src/features/event, src/features/fuel, src/features/scan, src/features/passport, src/features/deadlines, src/features/auth, src/features/account, src/shared/design, src/shared/validation, src/shared/viewer, src/shared/api, app/_layout.tsx, app/dev`.
- [ ] **Step 5: Run** `npm run check`; expect green. Commit: `git commit -m "test(mobile): Romanian completeness and direct-import guards"`.

---

### Task 3: Foundation — errors, shared design, viewer, root layout

**Files:**
- Modify: `mobile/src/shared/api/errorMessage.ts` (+ its test), `mobile/src/shared/design/primitives/*` (7 files, incl. `AppBar.tsx`), `mobile/src/shared/viewer/*`, `mobile/app/_layout.tsx`, `mobile/app/dev/*`, the 27 non-test call sites of `errorMessage(`
- Create: `mobile/src/shared/api/useErrorMessage.ts`, `mobile/test/romanian.foundation.test.tsx`
- Modify: `mobile/src/shared/i18n/ro.ts`

**Interfaces:**
- Produces: `errorMessage(e: unknown, strings: Strings): string` (same branching on `ApiError.code` as today) and `useErrorMessage(): (e: unknown) => string`.
- Directories: `src/shared/design, src/shared/api, src/shared/viewer, app/_layout.tsx, app/dev`. Namespaces: `errors, look, viewer, evidence` (check each by grep; any other namespace used by these files joins the list).

- [ ] **Step 1: Change `errorMessage`** to the signature above; update `errorMessage.test.ts` to assert Romanian output when passed `stringsFor('ro')` for a known code, the generic message, and the network message.
- [ ] **Step 2: Add `useErrorMessage`** (wraps `useStrings()`), and switch all 27 call sites to it.
- [ ] **Step 3: Add the language-switch test** in `romanian.foundation.test.tsx`: render a small screen that shows an `ErrorState` and a shared-design AppBar, flip the language from `en` to `ro` through `useLocale().setPreference('ro')` with the screen mounted, and assert the visible text changes with no remount (Review Focus 1).
- [ ] **Step 4: Run the procedure steps P1–P6** for the directories and namespaces above (route for the other assertions: any route that renders a shared primitive, e.g. the empty garage).

---

### Task 4: Vehicle

**Files:** `mobile/src/features/vehicle/**` (26 non-test files), `mobile/test/romanian.vehicle.test.tsx`, `ro.ts`
**Interfaces:** consumes `roCount`, `useFormat`. Directories: `src/features/vehicle`. Namespaces: `cars, garage, vehicleForm, journey, vehicle, timeline, claims` (confirm by grep; `timeline.eventCount` and `ro.vehicle` already exist in `ro.ts`; keep their tests passing). Route: the garage and a car detail (`mobile/app/vehicles/[vin]`).

- [ ] Run the procedure P1–P6. The Romanian test checks the garage title, the Add-car button, and a count (e.g. the number of events on the car) at 1 and 20.

### Task 5: Event

**Files:** `mobile/src/features/event/**` (25 files), `mobile/test/romanian.event.test.tsx`, `ro.ts`
**Interfaces:** consumes `formatDate`, `formatMonth`, `formatNumber`. Directories: `src/features/event`. Namespace: `event` (already partly in `ro.ts`). Route: `mobile/app/vehicles/[vin]/events/...` list, detail and form.

- [ ] Run the procedure P1–P6. P4 also replaces `en-US` / `en-GB` in `EventDetailScreen.tsx`, `event/model/display.ts` (`dayAndMonth`) and `event/model/validity.ts` with `format.ts`; `dayAndMonth` and the validity helpers gain a `locale: Locale` parameter. The Romanian test asserts the odometer shows `84.210`-style grouping (not `84,210`) and the month label is `mar.`, not `Mar`.

### Task 6: Fuel

**Files:** `mobile/src/features/fuel/**` (14 files), `mobile/test/romanian.fuel.test.tsx`, `ro.ts`
**Interfaces:** consumes `format.ts` (already adopted for the fuel formatters in Task 1). Directories: `src/features/fuel`. Namespaces: `fuel, fuelLog`. Route: `mobile/app/vehicles/[vin]/fuel`.

- [ ] Run the procedure P1–P6. Count nouns: fill-ups (`alimentare / alimentări / de alimentări`) plus any other counted noun in `fuelLog`. The Romanian test checks the fuel screen title, the add-fuel footer button, the currency amount, and the saved-sheet text.

### Task 7: Scan and passport

**Files:** `mobile/src/features/scan/**` (10 files), `mobile/src/features/passport/**` (4 files), `mobile/test/romanian.scan.test.tsx`, `mobile/test/romanian.passport.test.tsx`, `ro.ts`
**Interfaces:** directories: `src/features/scan, src/features/passport`. Namespaces: `scans, passport` (`ro.scans` has a few keys already). Routes: `mobile/app/scans/*`, `mobile/app/passports/*`.

- [ ] Run the procedure P1–P6 for both features (one commit each).

### Task 8: Deadlines and leftovers

**Files:** `mobile/src/features/deadlines/**` (7 files), the one remaining `en` importer each in `src/features/auth` and `src/features/account`, `mobile/test/romanian.deadlines.test.tsx`, `ro.ts`
**Interfaces:** directories: `src/features/deadlines, src/features/auth, src/features/account`. Namespaces: `deadlines`, plus the top-level constants `ITP, RCA, CASCO, ROVINIETA` (identical to English by design; list them in `IDENTICAL_OK`).

- [ ] Run the procedure P1–P6. Reminder titles and bodies that arrive from the server (`r.title`, `r.body` in `deadlines/notifications/scheduler.ts`) are not changed. After this task `ALLOWED_EN_IMPORTERS` contains only `src/shared/validation`.

---

### Task 9: Close out

**Files:**
- Modify: `mobile/eslint.config.js`, `mobile/src/shared/i18n/__tests__/coverage.test.ts`, `mobile/src/shared/i18n/index.ts` (comment only), `docs/release-notes/2026-11-account-mobile.md`, `docs/follow-ups/2026-11-account-mobile.md`
- Delete: `mobile/test/i18nImports.test.ts`

- [ ] **Step 1: Make the coverage test total.** Replace `COVERED_NAMESPACES` with every top-level key of `en`. Run `npx jest src/shared/i18n`; fix any gap in `ro.ts` it names. Expect PASS.
- [ ] **Step 2: Replace the ratchet with lint.** In `eslint.config.js` add `@/shared/i18n/en` and the relative forms (`**/i18n/en`) to the `patterns` arrays of the existing `no-restricted-imports` blocks, with the message "Read strings with useStrings()/useT(); `en` is only for shared/i18n." Exempt `src/shared/validation/**` and `src/shared/i18n/**` through an override that turns the rule off for those paths (call: the validation schemas hold the English message that `useValidationMessage` looks up, so they must import `en`). Delete `test/i18nImports.test.ts`. Run `npm run lint`; expect clean.
- [ ] **Step 3: Update the docs.** Remove the line in the release notes that says Romanian covers the migrated screens only; mark the P1 "Romanian coverage gaps" items in the follow-ups file done (the unused-key and `ErrorState` items included).
- [ ] **Step 4: Run** `npm run check`; expect green.
- [ ] **Step 5: Manual pass (record results in the pull request).** On an iOS and an Android build with the language set to Romanian: walk every route in `mobile/app/`; look for English, clipped or overlapping text at the largest system font size (Review Focus 4), wrong separators or month names (Review Focus 5), missing diacritics in Figtree, Sora and JetBrains Mono; switch the language in Account → Language and confirm open screens update without restart; confirm the device language `ro-RO` with the app on "system" shows Romanian.
- [ ] **Step 6: Native-speaker read** of the final `ro.ts` (owner action, listed as an open point in the spec). Commit: `git add -A && git commit -m "feat(mobile): Romanian everywhere, lint guard"`.
