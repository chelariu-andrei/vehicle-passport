# Romanian localization of the mobile app — design

Date: 2026-11-25 · Status: draft for approval · Scope: `mobile/` only

## Intent

A person who picks Romanian (or whose phone is set to Romanian with the language on "system") should see
Romanian on every screen of the mobile app. Today only Account, Auth, Legal, Consent and Settings are
translated. Vehicle, scan, passport, event, fuel and deadline screens, shared design primitives, validation
messages and API error texts are English whatever the setting is. Dates and numbers on event screens are also
formatted for English (`en-US`, `en-GB`) even in Romanian.

## Goals

1. Every user-visible string in `mobile/` has a Romanian text and is read through the active language.
2. Dates, months, numbers, currency and counts follow the active language (`ro-RO` / `en-GB`), including
   Romanian plural rules ("1 alimentare", "2 alimentări", "20 de alimentări").
3. The gap cannot reopen unnoticed: a test and a lint rule fail when a Romanian text is missing or a screen
   reads English directly.
4. Each feature ships on its own. The app stays working after every step.

## Non-goals

- Server-generated text: API error messages, reminder titles/bodies (they arrive as `r.title` / `r.body`
  from the server), PDF export, legal document bodies (already served per `locale`).
- A third language, or right-to-left support.
- Swapping the i18n layer for a library (i18next etc.). Considered and rejected, see Approaches.
- Translating user-entered data (notes, service names, VINs, plate numbers).
- Redesigning any screen. Romanian text is usually longer than English, so layouts get fixed only where text
  breaks (see Constraints).

## Anti-goals

- Machine-literal Romanian that reads like a translation. Automotive terms follow common Romanian usage
  (e.g. "ITP", "RCA", "carte de identitate a vehiculului"), not word-for-word English.
- A passing completeness check reached by copying English into `ro.ts`.

## Current state (verified in the code)

- `mobile/src/shared/i18n/`: `en.ts` (992 lines) is the source tree; `ro.ts` (423 lines) is a
  `DeepPartial` overlay merged over `en`, so any missing key silently shows English. `index.ts` has
  `LocaleProvider`, `useLocale`, `useT` (dotted key + `{param}`), `useStrings` (whole tree), and
  `useValidationMessage`. The choice is stored in AsyncStorage and synced to the server settings
  (`language: system | ro | en`).
- Parameterised texts are functions in the tree (for example `ro.timeline.eventCount(n)` and
  `ro.event.validity.expiresIn(n)`), already tested for Romanian plurals in
  `i18n/__tests__/i18n.test.ts`. That convention stays.
- 109 non-test files import `en` directly (a fixed English string, no locale lookup); 32 files use
  `useStrings`. By area: vehicle 26, event 25, fuel 14, scan 10, shared/design 7, deadlines 7,
  shared/validation 5, passport 4, and one each in auth, account, shared/viewer, shared/api, `app/_layout.tsx`,
  `app/dev`. 11 test files also import `en`.
- Plain JS modules (not components) read `en` too, for instance `shared/api/errorMessage.ts`,
  `event/model/*`, `fuel/model/fuelDisplay.ts`. They cannot call hooks.
- Formatting: `fuel/*` already maps the language to `ro-RO` / `en-GB`; `event/components/EventDetailScreen.tsx`,
  `event/model/display.ts` and `event/model/validity.ts` hard-code `en-US` / `en-GB`. The tag mapping
  `locale === 'ro' ? 'ro-RO' : 'en-GB'` is copied in at least four places.
- `eslint.config.js` already forbids bare JSX text ("strings come from `en.ts`").

## Approaches considered

| | What | Trade-off |
|---|---|---|
| **A. Migrate in place (chosen)** | Keep the `en`/`ro`/`useStrings` layer. Move features over one by one, add a shared formatting helper, add a completeness test and a lint rule. | Smallest change, keeps working call sites, each feature ships alone. Plurals are hand-written functions, one per counted noun. |
| B. i18n library | Replace the layer with i18next or ICU message format. | Plural rules for free, but every `useT` / `useStrings` call site is rewritten. Large churn for what is a coverage problem. |
| C. Translate `ro.ts` first, wire screens later | Fill in Romanian text before changing screens. | Nothing visible changes until screens are migrated, and nothing catches the screens that never get migrated. |

Chosen: **A**, picked by the product owner. The call to hand-write plural functions (no library) is the
author's, because Romanian needs only the "de" rule already implemented and tested.

## Design

### 1. Reading strings from non-component code

Pure modules receive what they need as an argument; they do not read global state.

- `errorMessage(e)` becomes `errorMessage(e, strings)`; callers pass `useStrings()`.
- Model/helper functions that build text (`event/model/*`, `fuel/model/fuelDisplay.ts`, `scan/model/*`,
  `shared/validation/*`) take `strings: Strings` or `locale: Locale`, the way `fuelDisplay.ts` already takes
  `locale`.
- Where a hook-based wrapper is nicer (e.g. `useErrorMessage()`), add it next to the pure function.

This is the author's call: no module-level "current language" singleton, because it would not re-render
screens when the language changes and is harder to test.

### 2. One formatting module

New `shared/i18n/format.ts`, exporting a hook-free core and a `useFormat()` wrapper:

- `localeTag(locale)` → `'ro-RO' | 'en-GB'` (single source for the mapping that is copied today).
- `formatNumber`, `formatCurrency` (keeps `currencyDisplay: 'code'` as in fuel today), `formatDate`,
  `formatMonth`, `formatMonthYear` (using `Intl`, with the language's tag).
- `formatCount(locale, n, forms)` or per-noun plural functions in the text tree, whichever the builder finds
  cleaner; the result for Romanian must match the existing test cases (0, 1, 2, 19, 20, 100, 101, 119, 120).
- Existing helpers (`fuelDisplay.ts`, `account/model/deletionDate.ts`) are rewritten on top of it, not
  duplicated.

Hermes `Intl` must produce real Romanian month names on both iOS and Android. A device test confirms this
before the module is relied on (see Verification).

### 3. Translation rules

- Keep the tree shape: `ro.ts` mirrors `en.ts` key for key.
- Texts with values are functions or `{param}` templates, one whole sentence each. No joining of fragments
  (fix `en.auth.and` and similar).
- Romanian diacritics are the standard comma-below forms `ș ț` (not cedilla `ş ţ`) plus `ă â î`.
  The three fonts (Figtree, Sora, JetBrains Mono) must render all of them; check once.
- Tone: follow what the already-translated screens (Account, Auth) use, for consistency. The builder checks
  whether they address the user as "tu" or "dumneavoastră" and keeps that.
- Accessibility labels, placeholders, alerts, empty/error states, tab and screen titles in `app/` and
  validation messages count as user-visible strings.

### 4. Guardrails

- **Completeness test** (`i18n/__tests__/coverage.test.ts`): walks `en`; every key must exist in `ro`, with
  the same type (string vs function), and the same `{param}` names. A short allow-list (brand names, units,
  ISO codes) may be identical to English; anything else identical to English fails the test.
- **Lint**: `no-restricted-imports` bans `@/shared/i18n/en` (and relative forms) everywhere except
  `shared/i18n/`. This makes the compiler of the migration: when it is green, no screen reads English directly.
- Once `ro` is complete, the English fallback merge stays as a safety net but is no longer expected to fire.

### 5. Migration order

One pull request per step, each ending green (tests, lint, typecheck):

1. Foundation: `format.ts`, coverage test, `errorMessage(e, strings)`, shared design primitives, shared
   validation, `app/_layout.tsx`. The lint ban is added last, once nothing else imports `en`; until then it
   warns on the not-yet-migrated paths.
2. Vehicle (26 files) — the garage and car context, most visible.
3. Event (25) — includes the `en-US`/`en-GB` formatting fix.
4. Fuel (14).
5. Scan (10) and passport (4).
6. Deadlines (7), viewer, auth/account leftovers, `app/dev`.
7. Turn the lint ban from warning to error; delete the "Romanian covers the migrated screens only" caveat from
   the release notes.

### 6. Tests

- The 11 test files that import `en` keep working. Tests render in English by default (unchanged) and each
  migrated screen gets at least one assertion in Romanian (render with `LocaleProvider` set to `ro`, check
  one title and one formatted value), so a hard-coded string fails visibly.
- Plural functions for every new counted noun get table tests like the existing ones.

## Constraints

- Contract-first and architecture rules do not change; no API or backend work.
- Romanian text is often 20–30% longer. Layouts must not clip or overlap: long labels wrap or truncate with
  an ellipsis, and nothing disables font scaling (existing lint rule). Fix only what breaks.
- Offline behaviour and the stored language preference must not change.
- The AsyncStorage language choice and the server settings sync stay as they are.

## Verification

- Jest: coverage test, plural tables, Romanian render assertions, `Intl` format tests with `ro-RO` / `en-GB`.
- Typecheck, lint, existing test suite green at each step.
- Manual pass on a device or emulator set to Romanian: walk every route in `mobile/app/`, check for English,
  clipped text and wrong date/number formats; check the diacritics render in all three fonts; switch language
  in Account → Language and confirm screens update without restart.

## Decisions left to the builder

- Exact shape of `formatCount` versus per-noun plural functions.
- Whether `useErrorMessage()` is added beside `errorMessage(e, strings)`.
- The allow-list for strings that may equal English.
- Romanian wording for each screen, within the translation rules above.

## Open points for the owner

- Wording review: someone who speaks Romanian natively should read the final `ro.ts` once, especially
  automotive and legal-adjacent terms.
