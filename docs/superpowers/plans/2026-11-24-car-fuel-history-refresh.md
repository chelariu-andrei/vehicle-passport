# Car, Fuel and History Refresh Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Hide scanning, slim the Car screen, add a History tab, move "Create passport" to Passports, add the ACCIDENT type and "Record" wording, rebuild the add-fuel flow and fuel reports, and apply one sticky button system.

**Architecture:** Contract-first. Two small API changes (ACCIDENT enum value; `previousAvgConsumption` on fuel stats) land in `contracts/openapi.yaml`, then the Quarkus `event` and `fuel` features, then `web/` and `mobile/`. Mobile work is pure model functions first (unit-tested), then screens built from `shared/design` primitives, then feature scenarios.

**Tech Stack:** Quarkus (Java, JUnit), Expo + expo-router, React Native, TanStack Query, openapi-typescript, Jest + jest-cucumber, `web/` cucumber.

**Spec:** `docs/superpowers/specs/2026-11-24-car-fuel-history-refresh-design.md` (section numbers below refer to it). Mockups: https://claude.ai/artifact/Af4jskxUFRMiRvMs2xFYwX

## Global Constraints

- Contract first: edit `contracts/openapi.yaml`, then server, then `cd mobile && npm run gen:api`.
- Backend: feature packages, ports and adapters (`.claude/ARCHITECTURE.md`); `domain` has no framework imports.
- No scanning code, routes or endpoints are deleted; only ways in are removed (spec 4.1).
- No rename of `event` in code, API, schemas or DB; wording only (spec 4.6).
- English copy: "Record" capitalised in titles and buttons ("Add Record", "Edit Record", "Delete Record"), lower case mid-sentence ("14 records").
- New strings go in `en.ts` only; Romanian is a later spec (English fallback already exists).
- Colours, type, radii, spacing only from `shared/design` tokens; no new colours.
- Buttons: primary 52 pt pill, 16 pt semibold, full width in footers; secondary/danger 52 pt outlined pill; quiet text 48 pt (`MIN_TOUCH`), 15 pt semibold, `brand`; chips 36 pt visible with 44/48 pt hit area (spec 4.11).
- Every primary action sits in `Screen`'s `footer` (sticky); no list ends in a button; 24 pt after the last scroll item.
- Tap targets ≥ 44 pt iOS / 48 dp Android; text follows the system font scale; layout from window size, never device model.
- Done means `cd mobile && npm run check` green, `cd server && ./mvnw verify` green, `cd web && npm test` green.

## Review Focus

- A HYBRID car with both PETROL and ELECTRIC fill-ups: the Fuel card picks one type and labels it; never mixes units (Task 6).
- A first-time user with zero fill-ups: Car Fuel card, reports screen and add-fuel form show "Log your first fill-up" / empty odometer, never `0.0` or NaN (Tasks 6, 9, 10).
- Backdated fill-up: choosing a date before the newest fill-up removes the odometer suggestion and saving needs a typed reading (Tasks 6, 10).
- Large Dynamic Type / Android font scale: receipt amount and odometer never truncate; rows wrap (Tasks 9, 10).
- A non-owner (claim pending, or car released) on the Passports tab sees no "Create passport" (Task 8).

---

### Task 1: Server: ACCIDENT event type

**Files:**
- Modify: `contracts/openapi.yaml` (`EventType` enum, ~line 1365)
- Modify: `server/src/main/java/com/vehiclepassport/server/event/domain/model/EventType.java`
- Modify: `server/src/main/java/com/vehiclepassport/server/event/api/dto/EventRequest.java:19`
- Modify: every `switch` over `EventType` (start with `event/domain/model/ValidityStatusPolicy.java:46`; `grep -rn "case SERVICE" server/src/main`)
- Test: `server/src/test/java/com/vehiclepassport/server/event/domain/model/EventTypeTest.java` (create if missing), the event integration test under `server/src/integration-test/java/.../event/`

**Interfaces:**
- Produces: API value `ACCIDENT` in `EventType`; not in `ScanEventType`.

- [ ] **Step 1: Write the failing tests**
  - `EventTypeTest.parsesAccident`: `EventType.parse("accident") == EventType.ACCIDENT`.
  - `EventTypeTest.accidentRequiresOdometerLikeRepair`: `ACCIDENT.rule()` equals `REPAIR.rule()`.
  - Integration: `POST /vehicles/{vin}/events` with `type: ACCIDENT`, odometer and date → 201, and the timeline returns it; without odometer → 400 `validation-failed`.
- [ ] **Step 2: Run** `cd server && ./mvnw test -Dtest=EventTypeTest` → FAIL (no constant).
- [ ] **Step 3: Implement** — add `ACCIDENT` to the contract enum (after `OTHER`), `EventType.ACCIDENT(new TypeRule(OdometerRule.REQUIRED, ValidityRule.NONE, null, false, false))`, add `|ACCIDENT` to the `EventRequest` pattern, and add `ACCIDENT` next to `REPAIR` in every switch. Check the migrations for a check constraint on the event type column (`grep -rn "check" server/src/main/resources/db/migration`); add `V10__event_type_accident.sql` only if one exists.
- [ ] **Step 4: Run** `cd server && ./mvnw verify` → PASS.
- [ ] **Step 5: Commit** `feat(event): ACCIDENT record type`

### Task 2: Server: previous-period consumption on fuel stats

**Files:**
- Modify: `contracts/openapi.yaml` (`FuelTypeStats`, ~line 1760)
- Modify: `server/.../fuel/application/port/in/FuelStatsView.java` (`FuelTypeStats` record)
- Modify: `server/.../fuel/application/service/FuelStatsService.java` (`byFuelType`, `stats`)
- Modify: `server/.../fuel/api/dto/FuelStatsResponse.java`, `server/.../fuel/api/mapper/FuelDtoMapper.java`
- Test: `server/src/test/java/com/vehiclepassport/server/fuel/application/service/FuelStatsServiceTest.java`

**Interfaces:**
- Produces: `FuelTypeStats.previousAvgConsumption: number | null` (contract: `{ type: [number, 'null'] }`, description "Weighted average consumption over the period of the same length just before the selected one; null for `all` or with no segment there.").

- [ ] **Step 1: Write the failing tests** in `FuelStatsServiceTest`:
  - `previousAverageCoversTheSameLengthBefore`: full tanks giving one segment of 7.0 closing 9 months ago and one of 6.0 closing 2 months ago, plus one of 8.0 closing 14 months ago; period `6m` → `avgConsumption` 6.0, `previousAvgConsumption` 7.0 (the 14-month one is outside both windows).
  - `previousAverageIsNullForAll`: period `all` → `previousAvgConsumption` null.
  - `previousAverageIsNullWithoutEarlierSegments`: only recent segments → null.
- [ ] **Step 2: Run** `./mvnw test -Dtest=FuelStatsServiceTest` → FAIL (compile).
- [ ] **Step 3: Implement** — add `BigDecimal previousAvgConsumption` after `avgConsumption` in `FuelTypeStats`; in `byFuelType` pass `previousFrom` (= `from.minusMonths(months)`, null when `from` is null) and compute `ConsumptionCalculator.weightedAverage` over segments of `allOfType` whose `date()` is in `[previousFrom, from)`; null when that list is empty. Map it through the DTO and mapper; add it to the contract with `required` unchanged.
- [ ] **Step 4: Run** `./mvnw verify` → PASS.
- [ ] **Step 5: Commit** `feat(fuel): previous-period average consumption in stats`

### Task 3: Web: Accident label on the buyer's page

**Files:**
- Modify: `web/src/render.ts:26` (type-label map)
- Modify: `web/features/buyer.feature`, `web/features/steps/*` (fixture)

- [ ] **Step 1: Write the failing scenario** in `buyer.feature`: "A passport with an accident record shows it as Accident" — fixture passport containing an `ACCIDENT` event; the rendered page contains "Accident" and not "ACCIDENT".
- [ ] **Step 2: Run** `cd web && npm test` → FAIL.
- [ ] **Step 3: Implement** — add `ACCIDENT: 'Accident'` to the map.
- [ ] **Step 4: Run** `cd web && npm test` → PASS.
- [ ] **Step 5: Commit** `feat(web): show accident records in passports`

### Task 4: Mobile: types, ACCIDENT, Record wording, scanning copy

**Files:**
- Regenerate: `mobile/src/shared/api/generated/schema.d.ts` (`npm run gen:api`)
- Modify: `mobile/src/features/event/model/eventTypes.ts` (`EVENT_TYPES`, `EVENT_TYPE_CONFIG`)
- Modify: `mobile/src/shared/i18n/en.ts`
- Modify: `mobile/test/fake-api/*` (event types accepted; `previousAvgConsumption: null` default in fuel stats builder)
- Test: `mobile/src/features/event/model/eventTypes.test.ts`, `mobile/test/fake-api/fake.test.ts`, `mobile/test/romanian.test.tsx` (keys still resolve)

**Interfaces:**
- Produces: `EVENT_TYPE_CONFIG.ACCIDENT = { icon: 'alert', tint: 'danger', label: () => en.event.type.ACCIDENT, odometer: 'required', validity: 'none', details: null, customLabel: false, defaultComponents: [], documentHint: null }`; `en.event.type.ACCIDENT = 'Accident'`.

- [ ] **Step 1: Write the failing tests**: `eventTypes.test.ts` → `EVENT_TYPES` contains `'ACCIDENT'` and its config has `odometer: 'required'`, `tint: 'danger'`; a test in the same file that no user-facing string in `en.vehicle`, `en.timeline`, `en.event` (titles/buttons) matches `/\bevents?\b|\bentr(y|ies)\b/i` except keys listed in an explicit allow-list of internal/a11y strings that are reviewed in this task.
- [ ] **Step 2: Run** `cd mobile && npx jest eventTypes` → FAIL.
- [ ] **Step 3: Implement** — `npm run gen:api`; add ACCIDENT config (use the design system's `alert` icon; if `Icon` lacks it, `IconName` lists the options); rewrite strings: "Add event"→"Add Record", "Edit event"→"Edit Record", delete → "Delete Record", counts → "N records"/"1 record", "No events match these filters"→"No records match these filters", "Loading more events"→"Loading more records", etc. Rewrite scanning promises: `vehicle.noHistoryBody` → "Add a service, repair or fill-up to start the history.", `look.doneBody` → "Now give it a history. Add its last service or fill-up.", `passport.emptyBody` → "Create one when you want to share this car's history.", and any other `en.ts` string outside the scan screens' own namespace that tells the user to scan.
- [ ] **Step 4: Run** `npm run check` → PASS (update feature files/steps whose expected text changed).
- [ ] **Step 5: Commit** `feat(mobile): Accident type, Record wording, no scanning promises`

### Task 5: Mobile: button system and sticky footer spacing

**Files:**
- Modify: `mobile/src/shared/design/primitives/Button.tsx`, `ActionBar.tsx`, `Screen.tsx`
- Test: `mobile/src/shared/design/primitives.test.tsx`

**Interfaces:**
- Produces: `BUTTON_HEIGHT = 52` exported from `Button.tsx`; `MIN_TOUCH` stays 48; `Button` kinds unchanged (`primary | secondary | danger | quiet`), new optional prop `fill?: boolean` (full width, default `true` inside `ActionBar`, `false` elsewhere).

- [ ] **Step 1: Write the failing tests** in `primitives.test.tsx`:
  - primary/secondary/danger render with `minHeight: 52`, `borderRadius: tokens.radius['radius-pill']`, label font size 16, weight 600+.
  - quiet renders `minHeight: 48`, label 15, colour `brand` (or `danger` with `danger`).
  - `Screen` with `scroll` adds `paddingBottom: 24` to the content container.
- [ ] **Step 2: Run** `npx jest primitives` → FAIL.
- [ ] **Step 3: Implement** — label via a text style of 16/15 pt semibold (add `button` and `button-quiet` text variants to `Text` if the variant system needs it, derived from existing tokens); secondary/danger become pills with the existing border colours; `Screen` scroll content `paddingBottom: tokens.space['space-6']`.
- [ ] **Step 4: Run** `npm run check` → PASS (snapshot updates are expected; review each).
- [ ] **Step 5: Commit** `feat(design): one 52 pt button system and footer spacing`

### Task 6: Mobile: fuel and deadline model functions

**Files:**
- Create: `mobile/src/features/fuel/model/fuelCard.ts`, `fuelCard.test.ts`
- Create: `mobile/src/features/fuel/model/odometerSuggestion.ts`, `odometerSuggestion.test.ts`
- Create: `mobile/src/features/fuel/model/savedSentence.ts`, `savedSentence.test.ts`
- Create: `mobile/src/features/deadlines/model/mostUrgent.ts`, `mostUrgent.test.ts`

**Interfaces:**
- Produces:
  - `pickCardStats(stats: FuelStats, vehicleFuel: VehicleFuelType): FuelTypeStats | null` — most `points` in the period; ties → order of `fuelTypeChoice(vehicleFuel).options`; null when `byFuelType` is empty.
  - `consumptionDelta(current: number | null, previous: number | null): { amount: number; direction: 'less' | 'more' } | null` — null if either is null or `|current − previous| < 0.05`; `amount` rounded to 1 decimal.
  - `lastConsumptions(points: StatsPoint[], n = 6): number[]` — consumption values, chronological, newest last.
  - `priceChange(points: StatsPoint[]): number | null` — newest minus oldest `unitPrice`, null with < 2 points.
  - `suggestOdometer(input: { lastOdometerKm: number | null; points: StatsPoint[]; date: string }): { km: number; kind: 'suggested' | 'last' } | null`.
  - `savedSentence(values: number[], average: number, hasAlert: boolean): 'lightest' | 'heavier' | 'onAverage' | 'better' | null`.
  - `mostUrgent(items: DeadlineItem[]): DeadlineItem | null` — first `EXPIRED` (lowest `daysLeft`), else `EXPIRING` with lowest `daysLeft`, else null.

- [ ] **Step 1: Write the failing tests** (one `describe` per function):
  - `pickCardStats`: HYBRID with PETROL ×5 points and ELECTRIC ×2 → PETROL; tie 2–2 → PETROL (first of `fuelTypeChoice('HYBRID').options`); empty → null.
  - `consumptionDelta(6.5, 6.8)` → `{ amount: 0.3, direction: 'less' }`; `(6.8, 6.5)` → more; `(6.5, 6.52)` → null; `(6.5, null)` → null.
  - `suggestOdometer`: points with odometers 120000, 120600, 121250, 121800 (dates ascending, all ≤ `date`), `lastOdometerKm` 121900 → `{ km: 121900 + 600, kind: 'suggested' }` (median of gaps 600, 650, 550 = 600); only 2 points with readings → `{ km: 121900, kind: 'last' }`; `lastOdometerKm` null → null; `date` earlier than the newest point's date → null.
  - `savedSentence([6.8, 6.5, 6.9, 6.4, 6.5, 6.1], 6.5, false)` → `'lightest'`; `[6.8, 6.5, 6.9, 6.4, 6.5, 7.4]` with `hasAlert: true` → `'heavier'`, same with `hasAlert: false` → `null`; `[6.8, 6.5, 6.9, 6.4, 6.0, 6.6]` with average 6.5 → `'onAverage'` (6.6 within ±3%); `[7.0, 6.5, 6.9, 6.0, 6.5, 6.2]` with average 6.5 → `'better'`; any 3-value input → `null`.
  - `mostUrgent`: EXPIRED −3 beats EXPIRING 5; two EXPIRING 12 and 4 → 4; all VALID/UNKNOWN/NOT_RECORDED → null.
- [ ] **Step 2: Run** `npx jest fuelCard odometerSuggestion savedSentence mostUrgent` → FAIL.
- [ ] **Step 3: Implement** each in its file. Median: sort gaps, middle value, mean of the two middles for an even count, rounded to whole km. `savedSentence` rules in spec 4.10 order; "lowest/highest of the last 6" compares the newest value with the others.
- [ ] **Step 4: Run** the same command → PASS.
- [ ] **Step 5: Commit** `feat(fuel): card, odometer suggestion, saved-sentence and deadline models`

### Task 7: Mobile: tabs, History tab, hidden scanning, slim Car screen

**Files:**
- Modify: `mobile/app/(tabs)/_layout.tsx` (Scans trigger hidden; new History trigger second)
- Create: `mobile/app/(tabs)/history.tsx`
- Create: `mobile/src/features/event/components/HistoryTab.tsx` (wraps `TimelineScreen` for the active car)
- Modify: `mobile/src/features/event/components/TimelineScreen.tsx` (optional `asTab` prop: CarSwitcher header, "History · N records", no back; sticky `ActionBar` primary "Add Record")
- Create: `mobile/src/features/deadlines/components/DeadlinesRow.tsx`; export from `deadlines/index.ts`
- Create: `mobile/src/features/fuel/components/FuelCard.tsx`; export it and remove `FuelCarRow` (file and export)
- Modify: `mobile/src/features/vehicle/components/CarHomeScreen.tsx`, `CarFacts.tsx`
- Modify: `mobile/src/features/vehicle/components/journey/JourneyDone.tsx:22`
- Modify: `mobile/src/shared/i18n/en.ts` (`tabs.history`, deadlines row copy, fuel card copy)
- Test: `mobile/test/tabIcons.test.ts`, `mobile/features/garage.feature` + `test/steps/garage.steps.tsx`, `features/timeline-full.feature` + steps, `features/scanner.feature` + steps, `features/onboarding.feature` + steps

**Interfaces:**
- Consumes: `pickCardStats`, `consumptionDelta`, `lastConsumptions`, `mostUrgent` (Task 6); `BUTTON_HEIGHT` (Task 5).
- Produces: `FuelCard({ vin, vehicleFuel }: { vin: string; vehicleFuel: VehicleFuelType })`, `DeadlinesRow({ vin }: { vin: string })`, `HistoryTab()`.

- [ ] **Step 1: Write the failing tests/scenarios**:
  - `tabIcons.test.ts`: layout has triggers in order `index`, `history`, `passports`, `account`, and the `scans` trigger is `hidden`.
  - `garage.feature`: "The car screen holds only what recurs" — given a car with history and fill-ups, the car screen shows "Add fuel", the Fuel card with "6.5 L/100 km", the Deadlines row, and does not show "Add Record", "Create passport", "History" heading, "Scan an invoice" or an evidence badge next to the odometer; tapping the Fuel card opens the fuel screen; tapping "Add fuel" opens the add-fuel form.
  - `garage.feature`: "Deadlines row names the most urgent document" — ITP expiring in 12 days → "ITP in 12 days" (warning); nothing due → "All up to date"; tapping opens deadlines.
  - `garage.feature`: "Fuel card for a first-time owner" — no fill-ups → "Log your first fill-up"; fill-ups but no consumption yet → "Needs 2 full tanks".
  - `timeline-full.feature`: "History tab" — the History tab shows the active car's records and "Add Record" opens the record form; switching car changes the list.
  - `onboarding.feature`: the journey's last step no longer offers scanning.
  - `scanner.feature`: existing scenarios that start from the Car screen button navigate to `/scans/new` directly (the screens still work); no scenario expects a visible way in.
- [ ] **Step 2: Run** `npx jest garage timeline-full onboarding scanner tabIcons` → FAIL.
- [ ] **Step 3: Implement** — Car screen order per spec 4.3 (stage, caption, MakeItYoursRow, ClaimsBanner, facts without `EvidenceBadge`, `FuelCard`, `SettingsGroup` with `DeadlinesRow`; footer `ActionBar` primary "Add fuel" → `/vehicles/${vin}/fuel/new`); remove `DeadlinesBell` from the header and reorder the overflow menu (Edit, Change look, Add a car, Give up ownership). `FuelCard` per spec 4.7 using `useFuelStats(vin, '6m')`, bars from `lastConsumptions`, delta copy "0.3 less than the 6 months before" / "0.3 more than the 6 months before", title value `formatRate(costPerKm, currency, 'km', locale) + ' · 6 months'`. `DeadlinesRow` copy: `${label} in ${n} days` / `${label} today` / `${label} expired` and "All up to date", tone `warning`/`danger`/`ink-muted`; loading → no value (never a guess). `HistoryTab` uses `useActiveCar()`; no car → the Car tab's empty state. `JourneyDone` primary goes to `/vehicles/${vin}` with copy from Task 4. Tab icon: SF `clock.arrow.circlepath`, md `history`.
- [ ] **Step 4: Run** `npm run check` → PASS.
- [ ] **Step 5: Commit** `feat(mobile): History tab, slim car screen, scanning hidden`

### Task 8: Mobile: Passports tab owns "Create passport"

**Files:**
- Modify: `mobile/src/features/passport/components/PassportsScreen.tsx`, `PassportCard.tsx`
- Modify: `mobile/src/shared/i18n/en.ts` (`passport.intro`, `passport.createCaption`)
- Test: `mobile/features/passport.feature` + `test/steps/passport.steps.tsx`

- [ ] **Step 1: Write the failing scenarios**:
  - "Create a passport from the Passports tab": owner of the active car → footer "Create passport" opens `/vehicles/{vin}/passports/new`; caption "Records you add later won't appear in it." visible.
  - "No create button without an owned car": no cars, or the active car is not owned (claim pending) → no "Create passport".
  - Intro line visible: "A passport is a frozen copy of this car's history that you share with a buyer by link, QR code or PDF. It never shows who you are."
- [ ] **Step 2: Run** `npx jest passport` → FAIL.
- [ ] **Step 3: Implement** — `Screen footer={<ActionBar primary=… />}` plus caption under it when `active.status === 'ready'`; intro `Text` above the list; `PassportCard` gets `hero?: boolean` (active passport of the active car: `brand-deep` surface, `on-brand-deep` text, `radius-xl`, `shadow-lift`, `brand` "Active" pill).
- [ ] **Step 4: Run** `npm run check` → PASS.
- [ ] **Step 5: Commit** `feat(passport): create passports from the Passports tab`

### Task 9: Mobile: fuel reports screen

**Files:**
- Modify: `mobile/src/features/fuel/components/FuelScreen.tsx`
- Create: `mobile/src/features/fuel/components/PeriodControl.tsx` (segmented, 4 options)
- Modify: `mobile/src/features/fuel/components/StatTile.tsx`, `GradeComparisonCard.tsx`, `charts/LineChart.tsx`, `charts/BarChart.tsx` as needed
- Modify: `mobile/src/shared/i18n/en.ts` (`fuelLog.stats.*` new copy)
- Test: `mobile/features/fuel.feature` + `test/steps/fuel.steps.tsx`, `charts/charts.test.tsx`

**Interfaces:**
- Consumes: `consumptionDelta`, `priceChange` (Task 6).

- [ ] **Step 1: Write the failing tests/scenarios**:
  - `fuel.feature` "Fuel reports": shows period control with "6 mo" selected, "Average consumption" 6.5, "0.3 less than the 6 months before", tiles "Cost per km", "This month" with "≈ … by end of month", "Price / L" with change since the period start; "Spent per month" chart; no "+" in the app bar; footer "Add fuel".
  - "Fill-ups load as you scroll": with 25 entries, scrolling to the end loads the next page; no "Load more" button exists; caption "Older fill-ups load as you scroll" while `hasNextPage`.
  - "Grade comparison only with server data": hidden when `gradeComparison` is empty.
  - `charts.test.tsx`: `LineChart` with `average` prop draws a dashed line and labels the newest point; accessible summary string present.
- [ ] **Step 2: Run** `npx jest fuel charts` → FAIL.
- [ ] **Step 3: Implement** per spec 4.8: order AppBar (back, "Fuel", subtitle) → `PeriodControl` → fuel-type chips (only >1 type) → existing `AlertCard` → consumption card (big number, delta, `LineChart` with `average`, tap point → entry) → three `StatTile`s → `BarChart` (current month `brand`, "so far") → `GradeComparisonCard` with a one-line conclusion ("Premium uses a little less fuel but costs more per km on this car." chosen by comparing the two averages and cost) → fill-up list via `onEndReached` on the infinite query (switch the screen to a list-backed scroll if needed) → footer `ActionBar` primary "Add fuel".
- [ ] **Step 4: Run** `npm run check` → PASS.
- [ ] **Step 5: Commit** `feat(fuel): redesigned fuel reports`

### Task 10: Mobile: add-fuel flow (receipt, pad, gauge, odometer)

**Files:**
- Modify: `mobile/src/features/fuel/components/FuelFormScreen.tsx`
- Create: `mobile/src/features/fuel/components/ReceiptCard.tsx`, `NumberPad.tsx`, `TankGauge.tsx`, `OdometerRow.tsx`, `FillUpDetailsSheet.tsx`
- Modify: `mobile/src/features/fuel/model/fuelDefaults.ts` (stop pre-filling `odometerKm`), `fuelForm.ts` (add `odometerAccepted: boolean` to state; validation requires it)
- Modify: `mobile/src/shared/i18n/en.ts` (`fuelLog.form.*` new copy)
- Test: `fuelForm.test.ts`, `fuelDefaults.test.ts`, `features/fuel.feature` + steps

**Interfaces:**
- Consumes: `suggestOdometer` (Task 6), `BUTTON_HEIGHT` (Task 5), existing `editAmount`, `validateFuelForm`, `toFuelEntryRequest`.
- Produces: `NumberPad({ onKey, onNext, nextLabel, compact }: { onKey(k: '0'|'1'|'2'|'3'|'4'|'5'|'6'|'7'|'8'|'9'|'.'|'del'): void; onNext(): void; nextLabel: string; compact: boolean })`; `TankGauge({ full, onChange }: { full: boolean; onChange(full: boolean): void })` with `accessibilityRole="switch"`.

- [ ] **Step 1: Write the failing tests**:
  - `fuelForm.test.ts`: `validateFuelForm` reports `odometerKm: 'required'` when `odometerAccepted` is false and the field holds a suggestion; typing a reading sets `odometerAccepted` true.
  - `fuelDefaults.test.ts`: a new form's `odometerKm` is `''`.
  - `fuel.feature` "Log a fill-up with the receipt": tap amount, pad keys 2 4 5 . 5 0 → "245.50"; "Next: litres" → type 38.20 → price shows "6.43" with "Worked out for you"; tap suggested odometer "122,500" to accept; "Save fill-up" sends `{ total: 245.5, quantity: 38.2, unitPrice: 6.43, odometerKm: 122500, fullTank: true }`.
  - "Shortcut chips": with a previous fill-up of 238.00 → chip "Same as last time · 238.00" fills the amount.
  - "Topped up partly": tapping the gauge sets "Topped up partly" and sends `fullTank: false`.
  - "Suggestion must be accepted": not tapping the suggestion keeps "Save fill-up" disabled.
  - "Backdated fill-up": picking a date before the newest fill-up removes the suggestion.
  - "Edit opens ready": editing an entry shows its values with no pad open and a quiet "Delete fill-up".
  - Existing scenarios (large quantity confirm, offline, odometer-inconsistent error) keep passing.
- [ ] **Step 2: Run** `npx jest fuelForm fuelDefaults fuel` → FAIL.
- [ ] **Step 3: Implement** per spec 4.10 and boards 5, 6 (receipt edge: semicircle cut-outs + dashed divider per spec 4.13). Pad replaces the keyboard for the three amounts only (`showSoftInputOnFocus={false}` or non-input value displays); `compact` when window height < 700 (`useWindowDimensions`), keys 44 pt else 52 pt. Odometer row opens a numeric input on tap; accepting the suggestion copies `km` into state and sets `odometerAccepted`. "Station, grade, note" row opens `FillUpDetailsSheet` holding station, grade/charging, note, currency and "missed a fill-up". Footer: primary "Save fill-up" (or "Next: …" while the pad is open), quiet "Delete fill-up" on edit.
- [ ] **Step 4: Run** `npm run check` → PASS.
- [ ] **Step 5: Commit** `feat(fuel): pump-receipt add-fuel flow`

### Task 11: Mobile: "Fill-up saved" sheet

**Files:**
- Create: `mobile/src/features/fuel/components/SavedSheet.tsx`
- Modify: `mobile/src/features/fuel/components/FuelFormScreen.tsx` (open sheet on add success instead of toast + back; edit keeps toast + back)
- Modify: `mobile/src/shared/i18n/en.ts` (`fuelLog.saved.*`: title "Fill-up saved", "This tank", "lower than your average"/"higher than your average", "Cost per km", "Since last fill-up", the four sentences from spec 4.10, "Consumption appears after your next full tank.", "Done", "See fuel history")
- Test: `features/fuel.feature` + steps

**Interfaces:**
- Consumes: `savedSentence`, `lastConsumptions`, `consumptionDelta` (Task 6); `useFuelStats` refetch after `useAddFuelEntry` success (invalidate the stats query in the mutation's `onSuccess` if it doesn't already).

- [ ] **Step 1: Write the failing scenarios**:
  - "Saved sheet with consumption": response consumption 6.1, refetched stats avg 6.5 and last values [6.8, 6.5, 6.9, 6.4, 6.5, 6.1] → sheet shows "6.1", "0.4 lower than your average", "Your lightest tank in six fill-ups."; "Done" returns to the screen the flow started from; "See fuel history" opens the fuel screen.
  - "Saved sheet without consumption": partial fill-up → totals and "Consumption appears after your next full tank."
  - "Stats refetch fails": comparison and bars absent, totals still shown.
- [ ] **Step 2: Run** `npx jest fuel` → FAIL.
- [ ] **Step 3: Implement** per spec 4.10 / board 7 as a bottom sheet (`Modal`, `radius-xl` top corners, `shadow-lift`), skeleton for comparison/bars while stats load, Reduce Motion respected for the fade-in.
- [ ] **Step 4: Run** `npm run check` → PASS.
- [ ] **Step 5: Commit** `feat(fuel): fill-up saved sheet`

### Task 12: Verification on devices

**Files:** none (fixes go into the task that owns the code, then this task re-runs).

- [ ] **Step 1: Run all suites**: `cd server && ./mvnw verify`, `cd web && npm test`, `cd mobile && npm run check` → all PASS.
- [ ] **Step 2: Device pass** with the dev client on a 375×667 iPhone simulator, a 430×932 iPhone simulator and one Android phone/emulator, light and dark, default and largest text size: Car, History, Passports, Fuel reports, add fuel (typing, ready, saved). Check: every primary button pinned and reachable without scrolling; 24 pt after the last item; nothing truncated at the largest text size; pad compact on the 667 pt screen; tab bar shows Car · History · Passports · Account; no way into scanning.
- [ ] **Step 3: Record** results (screenshots or a short list) in the PR description; open issues go back to the owning task.
- [ ] **Step 4: Commit** any fixes with the owning task's prefix.
