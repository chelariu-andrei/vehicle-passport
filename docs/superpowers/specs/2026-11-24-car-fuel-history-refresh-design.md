# Car, fuel and history refresh: design

Date: 2026-11-24 · Scope: `contracts/`, `server/`, `mobile/`, `web/` (Accident label only) · Status: draft for approval
Mockups (source of truth for layout): Design canvas "Add Fuel Mockup",
https://claude.ai/artifact/Af4jskxUFRMiRvMs2xFYwX (boards 1–9 and the three notes on it).
UX audit of the current Car screen: `.impeccable/critique/2026-11-24T19-59-26Z__…carhomescreen…md` (25/40).

Out of scope, each its own later spec: Romanian translations of everything (including the new strings here), the
add-fuel home-screen widget for iOS and Android, tablet layouts.

## 1. Intent

The owner opens the app most often to log a fill-up, and the Car screen today is a crowded stack of everything
(3D car, facts, two mid-page buttons, fuel row, the whole history, a scan button that leads to a feature that does not
work). This change makes the Car screen hold only what recurs, gives history its own tab, turns logging a fill-up into
a quick and slightly delightful moment, and makes every screen follow one button and one scrolling rule.

## 2. Goals, non-goals, anti-goals

**Goals**
1. Hide invoice scanning everywhere in the app, without deleting any code.
2. "Add fuel" is the Car screen's one primary action.
3. Car screen: 3D car (same size as today), facts, a richer Fuel card, Deadlines, and nothing else.
4. History becomes a tab of its own with "Add Record" as its primary action.
5. "Create passport" lives only on the Passports tab.
6. A new add-fuel flow ("pump receipt") and a "saved" result sheet.
7. A redesigned fuel reports screen.
8. User-facing wording: "event" becomes "Record"; a new event type ACCIDENT.
9. One button system and sticky actions on every screen touched here; phone responsiveness rules.

**Non-goals**
- No deletion of scanning code, routes, backend scan endpoints or scan data. Only the ways in are removed.
- No rename of `event` in code, API paths, schemas or the database. Wording only.
- No accident-specific fields (claim number, other party, fault). ACCIDENT uses the common fields.
- No feature flag for scanning: re-enabling is a revert of the hiding changes.
- No tablet layout, no widget, no Romanian copy for new strings (English fallback applies, as today).

**Anti-goals (a failure even if it works)**
- A button that sits at the end of a scroll, or any list that ends in a button.
- A pre-filled value saved into the history without the user seeing it (the odometer suggestion).
- A Car screen that grows longer as the history grows.
- Mixed button sizes: a 56 pt primary on one screen and 48 pt on the next.
- Delight that invents facts: every comparison or comment on screen is computed from the car's own data.

## 3. Approaches considered

**Add-fuel flow.** (A) one "pump receipt" screen with a big amount, two of three numbers, the rest folded away;
(B) a step-by-step wizard, one question per screen; (C) polish the current form. **Chosen: A.** It cuts the most
fields while staying one screen, so editing an old fill-up remains easy. B adds taps to a weekly task; C leaves "too
many fields".

**History on the Car screen.** (A) keep it inline; (B) a preview of the last 3 with "See all"; (C) its own tab.
The audit recommended B; **the owner chose C**: the Car screen keeps only what is important and recurring.

**"Compared with the previous period" on the Fuel card and reports.** (A) add one nullable field to the stats
response; (B) the app makes a second stats call and compares. **Chosen: A** (my call): one request, the server
already has the data and the rules for segments.

## 4. Decisions by area

### 4.1 Hide scanning

- Car screen footer no longer offers "Scan an invoice" (replaced by "Add fuel", 4.3).
- The **Scans tab is hidden** from the tab bar (`app/(tabs)/_layout.tsx`); the route files stay.
- The add-car journey's last step (`JourneyDone`) no longer offers scanning.
- Every string that promises scanning is rewritten so it no longer does: at least `vehicle.noHistoryBody`,
  `look.doneBody` / journey done copy, `passport.emptyBody`. The builder greps `en.ts` for "scan" and fixes each
  user-facing promise; strings used only by the hidden scan screens stay.
- Deep links into `/scans/*` keep working (not linked from anywhere). Existing DOCUMENTED records still show as today.

### 4.2 Tab bar

Four tabs, in this order: **Car · History · Passports · Account**. History uses a clock/history icon
(SF `clock.arrow.circlepath`, Material `history`). Each tab's header is the CarSwitcher for the active car, as Car and
Passports do today.

### 4.3 Car screen (board 1, small phone board 8)

Top to bottom:
1. Header: CarSwitcher and the "⋯" menu. **The deadlines bell is removed** from this header (its signal moves to the
   Deadlines row).
2. 3D stage, same as today: `30%` of the window height, "Illustrative model" caption under it. `MakeItYoursRow`
   stays as it is (conditional).
3. ClaimsBanner, when claims are pending (unchanged).
4. Facts row: "year · fuel · engine" on the left, the latest odometer on the right **without the evidence badge**.
5. **Fuel card** (4.7), the whole card opens the fuel reports screen.
6. **Deadlines row** in a settings group: label "Deadlines", value = the most urgent item ("ITP in 12 days") tinted
   `warning` when due soon and `danger` when expired, or "All up to date" in `ink-muted`; opens the existing
   deadlines screen.
7. Sticky footer: primary **Add fuel** only. Opens `/vehicles/[vin]/fuel/new`.

Removed from the Car screen: the "Add event"/"Create passport" button row, the old FuelCarRow, the HistoryList.

"⋯" menu order becomes: Edit, Change look, Add a car (only with one car), then Give up ownership last.

### 4.4 History tab (board 2)

- New tab route showing the active car's timeline: the existing timeline screen content (filters Type, Component,
  Period; records grouped by year; evidence badges) rendered as a tab, header = CarSwitcher with
  "History · N records" under it, no back button.
- Sticky primary **Add Record** → `/vehicles/[vin]/events/new`.
- With no car: the same empty state the Car tab shows, with "Add a car".
- `/vehicles/[vin]/timeline` keeps working for deep links and existing pushes.

### 4.5 Passports tab (board 3)

- One-line explanation above the list: what a passport is, and that it never shows who you are.
- Sticky primary **Create passport** for the active car, with the caption "Records you add later won't appear in it."
  under it. Hidden when there is no active car or the user is not the active owner.
- Empty state copy no longer says "from a car's page".
- The active passport card uses the hero treatment (`brand-deep`), others stay plain cards (board 3).

### 4.6 Wording: Record, and the ACCIDENT type

- In user-facing English, "event"/"entry" becomes **Record**, capitalised in titles and buttons ("Add Record",
  "Edit Record", "Delete Record") and lower case mid-sentence ("14 records", "No records match these filters").
  "History" stays the name of the tab and list.
- **ACCIDENT** is added contract-first:
  - `contracts/openapi.yaml`: `EventType` enum gains `ACCIDENT`. `ScanEventType` does not.
  - Server: `EventType.ACCIDENT` with the same rule as REPAIR (odometer required, no validity, no details kind);
    `EventRequest` pattern; every `switch` over the type (e.g. `ValidityStatusPolicy`) handles it. Types are stored
    as text; if a check constraint on the type column exists, a Flyway migration extends it.
  - Mobile: regenerate types; label "Accident"; icon and tile tint use `danger`; filters and the type picker include
    it; components picker available like REPAIR.
  - **Passports always include ACCIDENT records** (owner decision): no filter, no opt-out, the same as every other
    type. The buyer's page in `web/` gets the "Accident" label in its type map (`web/src/render.ts`) and a buyer
    feature scenario showing an accident record.

### 4.7 Fuel card on the Car screen (board 1)

- Title row: fuel icon, "Fuel", "0.42 RON/km · 6 months", chevron.
- Big number: average consumption for the default 6-month period, with its unit (L/100 km or kWh/100 km).
- Under it, the comparison with the previous period (4.9): "0.3 less than the 6 months before" with a down arrow in
  `brand` when lower, "0.3 more…" in `warning` when higher, nothing when either side is null.
- Right side: last 6 consumption points as small bars, the newest in `brand`.
- No data yet: the card reads "Log your first fill-up" (or "Needs 2 full tanks" with entries but no consumption), and
  still opens the reports screen.

**Cars with more than one fuel type** (HYBRID, OTHER) *(my call)*: the card shows the type with the most entries in
the period (ties: the car's own fuel type first), with its name next to the number ("6.5 L/100 km · Petrol"). The
"RON/km" figure stays the all-types `costPerKm`. The reports screen keeps its per-type chips.

### 4.8 Fuel reports screen (board 4)

Replaces today's layout of `FuelScreen`:
1. App bar: back, "Fuel", car name and fuel type as subtitle. **No "+" button** (the footer has the action).
2. Period as one segmented control: 3 mo · 6 mo · 12 mo · All. Fuel-type chips stay, under it, only when the car has
   more than one fuel type.
3. The existing consumption alert card, when the server sends one.
4. Consumption card: "Average consumption", the big number, the previous-period comparison, then the line chart: one
   point per segment, dashed average line labelled "avg 6.5", newest point marked and labelled; tapping a point opens
   that fill-up. Too little data: "Needs 2 full tanks".
5. Three tiles: Cost per km · This month (with "≈ projected by end of month") · Price per litre (change since the
   start of the period).
6. "Spent per month" bar chart, the current month in `brand` and labelled "so far".
7. "Standard or premium?" table, only when the server sends `gradeComparison`, with a one-line conclusion computed
   from it.
8. "Fill-ups" list, newest first, loading older pages as the user scrolls (no "Load more" button), ending in the
   caption "Older fill-ups load as you scroll" while more exist.
9. Sticky primary **Add fuel**.

Charts follow the dataviz rules: single series, no legend, 2 pt lines, 4 pt rounded bar tops, recessive grid, text in
ink colours, a screen-reader summary per chart.

### 4.9 Contract and server: previous-period consumption

`FuelTypeStats` gains `previousAvgConsumption: number | null`: the average consumption over the period of the same
length immediately before the requested one (null for `all`, or when that period has no segment). Same segment rules
as `avgConsumption`. Backend test cases: normal, empty previous period, `all`.

### 4.10 Add-fuel flow (boards 5, 6, 7; small phone board 9)

Applies to add and edit (`FuelFormScreen`); edit opens directly in the "ready" state.

- **Header:** back, "Add fuel" (or "Edit fill-up"), car name and plate under it, and the date chip ("Today ▾") which
  opens the date picker.
- **Receipt card** (`brand-deep`, receipt edge): "You paid" amount as the focal number, then two tiles, Litres (or kWh)
  and Price per litre. The fuel type shows top right; if the car has more than one, tapping it switches.
- **Any two of the three** numbers fill the third (existing `editAmount` logic). The computed one is shown with a
  dashed outline and "Worked out for you".
- **Number pad:** a custom in-app pad replaces the system keyboard for the three amounts. Keys 52 pt (44 pt on short
  screens), decimal point, delete; its primary button moves to the next empty amount ("Next: litres"), and after the
  last one closes the pad. Each key is an accessible button; the amounts are announced as they change.
- **Shortcut chips** above the pad: "Same as last time · 238.00" (last fill-up's total) and "Price 6.43 /L" (last
  price). Shown only when there is a previous fill-up.
- **Tank gauge** replaces the full-tank switch: an E-to-F segmented gauge, full by default; dragging or tapping it
  back sets "Topped up partly" (`fullTank = false`). Caption: "Full tanks let us work out your consumption." It must
  also work as a two-state control for screen readers.
- **Odometer row** shows a suggestion, **greyed and marked "Suggested"**. Saving is blocked until the user taps it to
  accept or types a real reading. Existing odometer validation and server errors stay. Rules *(my call)*:
  - suggestion = `lastOdometerKm` (stats, includes records) + the median km between consecutive fill-ups of this car
    that both have a reading;
  - needs at least 3 such fill-ups (2 gaps); with less, the row shows `lastOdometerKm` greyed as "Last reading" (same
    tap-to-accept rule), and with no reading at all the row is empty and required;
  - if the chosen date is earlier than the newest fill-up, no suggestion is shown;
  - this replaces today's pre-fill of the last km.
- **"Station, grade, note"** row opens the optional details (station, grade or charging type, note, currency,
  "I missed a fill-up before this one"). Collapsed by default.
- Large-quantity confirmation, offline handling and delete (edit only, as a quiet action) behave as today.
- **Saved sheet** (board 7) after a successful add: "Fill-up saved" with the totals; when the response has a
  consumption, a hero card with it, the comparison with the car's average, and the last six values as bars; two
  small facts (cost per km, km since last fill-up); one sentence chosen by rules from the data. Without consumption
  the sheet shows only the totals and "Consumption appears after your next full tank." Primary **Done** (back to
  where the flow started), quiet **See fuel history**.
- Saved-sheet data *(my call)*: the sheet opens at once from the add response (totals, consumption). Saving
  invalidates the stats query; the comparison and the six bars come from the refetched 6-month stats (so the average
  includes the new fill-up) and fade in when it arrives, with a skeleton until then; if the refetch fails they are
  simply left out.
- Saved-sheet sentence, first rule that matches wins *(my call)*; with fewer than 4 consumption values, none:
  1. lowest of the last 6 values → "Your lightest tank in six fill-ups."
  2. highest of the last 6, and the server sent an alert → "Heavier than usual. Short trips, traffic or tyre pressure
     can do this." (only with the alert, so never alarm on thin data)
  3. within ±3% of the average → "Right on your average."
  4. below the average → "Better than your average."
  5. otherwise → none.

### 4.11 Button system and sticky actions (applies to every screen touched here)

- **Primary:** green pill, 52 pt tall, full width, 16 pt semibold label. One per screen, in the sticky footer.
- **Secondary / danger** *(my call)*: same 52 pt pill shape and 16 pt label, outlined (`line-strong`, or `danger` for
  danger). Inside content (empty states, sheets) buttons keep this height but size to their content.
- **Quiet:** text only, 48 pt tall (the existing `MIN_TOUCH`, which satisfies both 44 pt iOS and 48 dp Android),
  15 pt semibold, `brand` (`danger` when destructive). At most one, under the primary.
- **Chips:** 36 pt visible pills with a 44/48 pt hit area, 14 pt: filters and shortcuts only, never an action that
  saves.
- `Button`/`ActionBar` in `shared/design` change to this spec, so every screen using them follows, including ones this
  spec doesn't otherwise touch (auth, account, sheets). Feature snapshots and tests update accordingly.
- **Sticky:** the footer is pinned above the tab bar or the home indicator; content scrolls in its own region with
  24 pt after the last item. No list ends in a button. With the keyboard or number pad open, the action sits on top
  of it.

### 4.12 Phone responsiveness

- Layout follows the window, not the device model. 16 pt gutters; content no wider than 600 pt.
- Safe areas at top and bottom always; no padding hard-coded for one phone.
- Short windows (under 700 pt tall): the receipt compacts (40 pt amount) and keys drop to 44 pt; the primary stays 52 pt.
- Text follows Dynamic Type / Android font scale: rows grow and labels wrap, numbers never truncate.
- Every tap target at least 44 pt on iOS and 48 dp on Android.
- Verified on a 375×667 and a 430×932 iPhone class and one Android phone, in light and dark, and at the largest text
  size.

### 4.13 The mockups in words (for builders who can't open the canvas)

- Colours, type and radii are the design system's tokens; the canvas uses only those.
- **Receipt edge:** the receipt card has rounded top corners (32 pt) and a row of small semicircle cut-outs along its
  bottom edge in the ground colour, plus a dashed divider between the amount and the two tiles.
- **Passport hero:** the active passport card is `brand-deep` with `on-brand-deep` text, `radius-xl`, `shadow-lift`,
  and a filled `brand` "Active" pill; revoked/expired passports are plain `surface` cards with the status as a word.
- **Gauge:** "E", ten rounded segments in a row from deep to bright green, "F"; segments beyond the level are
  `surface-raised`.
- **Charts:** see 4.8; one label on the newest point, one on the average line, three month labels on the x axis.
- **Small phones (boards 8, 9):** same structure; stage 30% of height (≈200 pt on 667 pt), receipt amount 40 pt, keys
  44 pt, button unchanged.
- **Canvas notes:** the button system (4.11), sticky actions (4.11) and responsive rules (4.12) are copied here in
  full; the notes add nothing else.

## 5. Constraints

- Contract-first: `contracts/openapi.yaml` changes before server and mobile; mobile types regenerated
  (`npm run gen:api`), `npm run check` green.
- Backend follows `.claude/ARCHITECTURE.md` (feature packages, ports and adapters).
- Brand book of the "Vehicle Passport" design system (tokens in `mobile/design/tokens.json`); no new colours.
- Existing behaviour that must not change: evidence levels on records, the documented-record edit rules, the
  passport freeze, offline banners, the fuel form's validation and server errors.
- Tests: unit tests for new model logic (odometer suggestion, saved-sheet sentence rules, previous-period display),
  feature files updated (`garage`, `fuel`, `timeline`, `passport`, `scanner`), backend tests for ACCIDENT and
  `previousAvgConsumption`.

## 6. Calls made without the owner (check these)

- Odometer suggestion must be accepted with a tap before saving.
- Custom number pad instead of the system keyboard.
- `previousAvgConsumption` added to the API rather than a second request.
- ACCIDENT behaves like REPAIR (odometer required).
- The deadlines bell leaves the Car header; Deadlines becomes a row.
- History tab placed second; the old timeline route stays.
- "Create passport" hidden for a non-owner or with no car.
- Multi-fuel cars: the Fuel card shows the most-used type (4.7).
- Odometer suggestion rules, saved-sheet data and sentence rules (4.10).
- Secondary/danger buttons become 52 pt pills; quiet buttons 48 pt (4.11).

## 7. Left to the builder

Exact icon choices within the design system's set, animation timings within the brand book (160–360 ms, Reduce
Motion respected), how the gauge is drawn, how the custom pad is built, chart component reuse vs extension, and test
structure.
