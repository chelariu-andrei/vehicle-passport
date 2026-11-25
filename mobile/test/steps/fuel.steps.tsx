import AsyncStorage from '@react-native-async-storage/async-storage';
import { fireEvent, screen, waitFor, within } from 'expo-router/testing-library';
import { defineFeature, loadFeature, setJestCucumberConfiguration } from 'jest-cucumber';

import { en } from '@/shared/i18n/en';

import type { FakeApi } from '../fake-api';
import { aFuelEntry, aFuelStats, aVehicle, SAMPLE_VIN } from '../fake-api';
import { openApp } from '../harness';
import { amountShown, enterAmount, fillLitres, pressPad, saveButton, typeOdometer } from './fuelFormHelpers';

setJestCucumberConfiguration({ errors: true });
const feature = loadFeature('../../features/fuel.feature', { loadRelativePath: true });

const f = en.fuelLog.form;
const s = en.fuelLog.stats;
const fuelUrl = `/vehicles/${SAMPLE_VIN}/fuel`;

let seed: (api: FakeApi) => void = () => undefined;
let fake: FakeApi;

beforeEach(async () => {
  await AsyncStorage.clear();
  seed = () => undefined;
});

const withCar = (fuel: 'DIESEL' | 'ELECTRIC', extra?: (api: FakeApi) => void) => {
  seed = (api) => {
    api.state.vehicles.push(aVehicle({ fuel }));
    extra?.(api);
  };
};

const newUrl = `${fuelUrl}/new`;
const formOnly = { 'vehicles/[vin]/fuel/index': () => null };

/** Four fill-ups 500 km apart, the newest on 1 November at 122 000 km: the suggestion is 122 500. */
const withEvery500 = () =>
  withCar('DIESEL', (api) => {
    api.state.fuel[SAMPLE_VIN] = ['2026-08-01', '2026-09-01', '2026-10-01', '2026-11-01'].map((date, i) =>
      aFuelEntry({ date, odometerKm: 120500 + i * 500, quantity: 38, total: 240, unitPrice: 6.3158 }),
    );
  });

const sentBody = async () => {
  await waitFor(() => expect(fake.callsTo('addFuelEntry')).toHaveLength(1));
  return fake.callsTo('addFuelEntry')[0].body as Record<string, unknown>;
};

const withStats = (alert: { latest: number; baseline: number; deltaPct: number } | null) => {
  seed = (api) => {
    api.state.vehicles.push(aVehicle({ fuel: 'DIESEL' }));
    const entryId = globalThis.crypto.randomUUID();
    api.state.fuelStats[SAMPLE_VIN] = aFuelStats({
      currency: 'RON',
      entryCount: 4,
      lastOdometerKm: 12000,
      byFuelType: [
        {
          fuelType: 'DIESEL',
          unit: 'L',
          avgConsumption: 6.9,
          lastConsumption: alert?.latest ?? 6.9,
          avgUnitPrice: 7.2,
          segmentCount: 3,
          points: [{ entryId, date: '2026-10-01', odometerKm: 12000, unitPrice: 7.2, consumption: alert?.latest ?? 6.9 }],
          alert: alert ? { ...alert, entryId } : null,
          gradeComparison: [],
        },
      ],
    });
  };
};

/** A saved sheet that has no consumption: no hero, comparison, bars, facts, zero or NaN. */
function expectBare() {
  expect(screen.queryByText(en.fuelLog.saved.thisTank)).toBeNull();
  expect(screen.queryByTestId('saved-bars')).toBeNull();
  expect(screen.queryByText(en.fuelLog.saved.costPerKm)).toBeNull();
  expect(screen.queryByText(en.fuelLog.saved.sinceLast)).toBeNull();
  expect(screen.queryByText(/lower than your average|higher than your average/)).toBeNull();
  expect(screen.queryByText(/NaN|\b0\.0\b/)).toBeNull();
}

defineFeature(feature, (test) => {
  test('A fill-up is added from the car screen without a unit price', ({ given, when, and, then }) => {
    given('a diesel car with no fill-ups', () => withCar('DIESEL'));
    when('I open Fuel from the car screen', async () => {
      fake = await openApp('/', { seed });
      await fireEvent.press(await screen.findByRole('button', { name: en.fuelLog.carRow }));
    });
    and('I add a fill-up of 38.2 litres for 312 at 84210 km', async () => {
      const add = await screen.findByRole('button', { name: en.fuelLog.addFuel });
      await fireEvent.press(add);
      await fillLitres('312', '38.2');
      await typeOdometer('84210');
      await fireEvent.press(saveButton());
    });
    then('the fill-up is saved with quantity 38.2, total 312 and no unit price', async () => {
      await waitFor(() => expect(fake.callsTo('addFuelEntry')).toHaveLength(1));
      const body = fake.callsTo('addFuelEntry')[0].body as Record<string, unknown>;
      expect(body).toMatchObject({ odometerKm: 84210, quantity: 38.2, total: 312, fuelType: 'DIESEL' });
      expect(body).not.toHaveProperty('unitPrice');
    });
  });

  test('An electric car counts energy and asks how it was charged', ({ given, when, then, and }) => {
    given('an electric car with no fill-ups', () => withCar('ELECTRIC'));
    when('I open the new fill-up form', async () => {
      await openApp(`${fuelUrl}/new`, { seed, routes: { 'vehicles/[vin]/fuel/index': () => null } });
    });
    then('I see the energy field and the charging choice', async () => {
      expect(await screen.findByRole('button', { name: f.kwh })).toBeTruthy();
      await fireEvent.press(screen.getByRole('button', { name: f.details }));
      expect(await screen.findByText(en.fuelLog.charge.label)).toBeTruthy();
    });
    and('I do not see the fuel grade choice', () => {
      expect(screen.queryByText(en.fuelLog.grade.label)).toBeNull();
    });
  });

  test('A partial fill-up produces no consumption', ({ given, when, then }) => {
    given('a diesel car with a full tank at 10000 km and a partial fill-up at 10300 km', () =>
      withCar('DIESEL', (api) => {
        api.state.fuel[SAMPLE_VIN] = [
          aFuelEntry({ date: '2026-10-01', odometerKm: 10000, quantity: 40, total: 300, fullTank: true }),
          aFuelEntry({ date: '2026-10-10', odometerKm: 10300, quantity: 20, total: 150, fullTank: false }),
        ];
      }),
    );
    when('I open Fuel', async () => {
      await openApp(fuelUrl, { seed });
    });
    then('no consumption is shown anywhere', async () => {
      expect(await screen.findByText(s.history)).toBeTruthy();
      expect(screen.queryByText(/L\/100 km/)).toBeNull();
    });
  });

  test('The alert card appears when the server reports a sudden increase', ({ given, when, then }) => {
    given('the server reports consumption of 8.4 against 6.9 usual', () => withStats({ latest: 8.4, baseline: 6.9, deltaPct: 21.7 }));
    when('I open Fuel', async () => {
      await openApp(fuelUrl, { seed });
    });
    then('I read the alert with both numbers', async () => {
      expect(await screen.findByText(s.alertTitle('22 %'))).toBeTruthy();
      expect(screen.getByText(s.alertBody('8.4 L/100 km', '6.9 L/100 km'))).toBeTruthy();
    });
  });

  test('Fuel reports', ({ given, when, then, and }) => {
    given('a diesel car whose server reports six months of fuel statistics', () => {
      seed = (api) => {
        api.state.vehicles.push(aVehicle({ fuel: 'DIESEL' }));
        api.state.fuel[SAMPLE_VIN] = [aFuelEntry({ date: '2026-10-01' })];
        api.state.fuelStats[SAMPLE_VIN] = aFuelStats({
          currency: 'RON',
          entryCount: 3,
          lastOdometerKm: 11200,
          costPerKm: 0.42,
          monthly: [
            { month: '2026-09', cost: 300, quantity: 40, entries: 1, distanceKm: 600 },
            { month: '2026-10', cost: 655, quantity: 55, entries: 2, distanceKm: 600 },
          ],
          monthEstimate: { month: '2026-11', spentSoFar: 512, projected: 780 },
          byFuelType: [
            {
              fuelType: 'DIESEL',
              unit: 'L',
              avgConsumption: 6.5,
              previousAvgConsumption: 6.8,
              lastConsumption: 6.1,
              avgUnitPrice: 6.4,
              segmentCount: 3,
              points: [
                { entryId: globalThis.crypto.randomUUID(), date: '2026-06-01', odometerKm: 10000, unitPrice: 6.31, consumption: 6.9 },
                { entryId: globalThis.crypto.randomUUID(), date: '2026-09-01', odometerKm: 10600, unitPrice: 6.4, consumption: 6.5 },
                { entryId: globalThis.crypto.randomUUID(), date: '2026-10-01', odometerKm: 11200, unitPrice: 6.43, consumption: 6.1 },
              ],
              alert: null,
              gradeComparison: [],
            },
          ],
        });
      };
    });
    when('I open Fuel', async () => {
      await openApp(fuelUrl, { seed });
    });
    then('6 mo is selected in the period control', async () => {
      const six = await screen.findByRole('tab', { name: en.fuelLog.periods['6m'] });
      expect(six.props.accessibilityState).toMatchObject({ selected: true });
    });
    and('I read the average consumption 6.5 with "0.3 less than the 6 months before"', () => {
      expect(screen.getByText(s.consumption)).toBeTruthy();
      expect(screen.getByText(/^6\.5 /)).toBeTruthy();
      expect(screen.getByText('0.3 less than the 6 months before')).toBeTruthy();
    });
    and('I see the tiles Cost per km, This month with a projection and Price / L with its change', () => {
      expect(screen.getByTestId(`stat-${s.costPerKm}`)).toBeTruthy();
      expect(screen.getByText('≈ 780 by end of month')).toBeTruthy();
      expect(screen.getByTestId(`stat-${s.priceLitre}`)).toBeTruthy();
      expect(screen.getByText('↑ 0.12 since Jun')).toBeTruthy();
    });
    and('I see the Spent per month chart', () => {
      expect(screen.getByText('Spent per month')).toBeTruthy();
      expect(screen.getByTestId('monthly-chart')).toBeTruthy();
    });
    and('there is no plus in the app bar and the footer offers Add fuel', () => {
      expect(screen.queryByRole('button', { name: en.fuelLog.add })).toBeNull();
      expect(screen.getByRole('button', { name: en.fuelLog.addFuel })).toBeTruthy();
    });
  });

  test('Fill-ups load as you scroll', ({ given, when, then, and }) => {
    let calls: () => number = () => 0;
    let oldest = '';
    given('a diesel car with 35 fill-ups', () =>
      withCar('DIESEL', (api) => {
        const all = Array.from({ length: 35 }, (_, i) =>
          aFuelEntry({ date: `2026-${String(1 + Math.floor(i / 28)).padStart(2, '0')}-${String(1 + (i % 28)).padStart(2, '0')}`, odometerKm: 10000 + i * 500 }),
        );
        oldest = all[0].id;
        api.state.fuel[SAMPLE_VIN] = all;
      }),
    );
    when('I open Fuel', async () => {
      fake = await openApp(fuelUrl, { seed });
      calls = () => fake.callsTo('listFuelEntries').length;
    });
    then('the caption says older fill-ups load as you scroll and there is no Load more button', async () => {
      expect(await screen.findByText(s.olderLoad)).toBeTruthy();
      expect(screen.queryByRole('button', { name: /show more|load more/i })).toBeNull();
      expect((screen.getByTestId('fuel-list').props.data as unknown[]).length).toBe(30);
    });
    and('scrolling to the end loads the next page', async () => {
      await fireEvent(screen.getByTestId('fuel-list'), 'onEndReached');
      await waitFor(() => expect(calls()).toBe(2));
      await waitFor(() => expect((screen.getByTestId('fuel-list').props.data as unknown[]).length).toBe(35));
      // The list is virtualised, so the second page's rows are checked in its data.
      expect((screen.getByTestId('fuel-list').props.data as { id: string }[]).some((r) => r.id === oldest)).toBe(true);
    });
  });

  test('Grade comparison only with server data', ({ given, when, then }) => {
    given('the server reports no grade comparison', () => withStats(null));
    when('I open Fuel', async () => {
      await openApp(fuelUrl, { seed });
    });
    then('I do not see the Standard vs Premium card', async () => {
      expect(await screen.findByText(s.history)).toBeTruthy();
      expect(screen.queryByText(s.gradeTitle)).toBeNull();
    });
  });

  test('Log a fill-up with the receipt', ({ given, when, and, then }) => {
    given('a diesel car whose last reading is 122000 km after fill-ups every 500 km', withEvery500);
    when('I open the new fill-up form', async () => {
      fake = await openApp(newUrl, { seed, routes: formOnly });
    });
    and('I tap the amount and press 2 4 5 . 5 0 on the pad', async () => {
      await enterAmount(f.youPaid, '245.50');
    });
    then('the amount reads "245.50"', () => {
      expect(amountShown('total', '245.50')).toBeTruthy();
    });
    when('I press "Next: litres" and type 38.20', async () => {
      await fireEvent.press(screen.getByRole('button', { name: f.next.litres }));
      await pressPad('38.20');
    });
    then('the price shows "6.43" with "Worked out for you"', () => {
      expect(amountShown('unitPrice', '6.43')).toBeTruthy();
      expect(amountShown('unitPrice', f.workedOut)).toBeTruthy();
      expect(amountShown('quantity', '38.20')).toBeTruthy();
    });
    when('I tap the suggested odometer "122,500" to accept it', async () => {
      await fireEvent.press(await screen.findByRole('button', { name: f.useSuggested('122 500') }));
    });
    and('I save the fill-up', async () => {
      await fireEvent.press(saveButton());
    });
    then('the fill-up is sent with total 245.5, quantity 38.2, odometer 122500 and a full tank', async () => {
      const body = await sentBody();
      // The contract has no unit price on a request (additionalProperties: false); the server works it out.
      expect(body).toMatchObject({ total: 245.5, quantity: 38.2, odometerKm: 122500, fullTank: true });
      expect(body).not.toHaveProperty('unitPrice');
    });
  });

  test('Shortcut chips', ({ given, when, and, then }) => {
    given('a diesel car with a previous fill-up of 238.00', () =>
      withCar('DIESEL', (api) => {
        api.state.fuel[SAMPLE_VIN] = [aFuelEntry({ date: '2026-11-01', total: 238, quantity: 37, unitPrice: 6.4324 })];
      }),
    );
    when('I open the new fill-up form', async () => {
      fake = await openApp(newUrl, { seed, routes: formOnly });
    });
    and('I tap the chip "Same as last time · 238.00"', async () => {
      expect(await screen.findByRole('button', { name: f.lastPrice('6.43', 'L') })).toBeTruthy();
      await fireEvent.press(screen.getByRole('button', { name: f.sameAsLast('238.00') }));
    });
    then('the amount reads "238.00"', () => {
      expect(amountShown('total', '238.00')).toBeTruthy();
    });
  });

  test('Topped up partly', ({ given, when, and, then }) => {
    given('a diesel car whose last reading is 122000 km after fill-ups every 500 km', withEvery500);
    when('I open the new fill-up form', async () => {
      fake = await openApp(newUrl, { seed, routes: formOnly });
    });
    and('I fill in 245.50 for 38.20 litres and accept the suggested odometer', async () => {
      await fillLitres('245.50', '38.20');
      await fireEvent.press(await screen.findByRole('button', { name: f.useSuggested('122 500') }));
    });
    and('I tap the tank gauge', async () => {
      const gauge = screen.getByRole('switch', { name: f.fullTank });
      expect(gauge.props.accessibilityState).toMatchObject({ checked: true });
      await fireEvent.press(gauge);
    });
    then('it says "Topped up partly"', () => {
      expect(screen.getByText(f.tankPartial)).toBeTruthy();
      expect(screen.getByRole('switch', { name: f.fullTank }).props.accessibilityState).toMatchObject({ checked: false });
    });
    when('I save the fill-up', async () => {
      await fireEvent.press(saveButton());
    });
    then('the fill-up is sent as a partial tank', async () => {
      expect(await sentBody()).toMatchObject({ fullTank: false });
    });
  });

  test('Suggestion must be accepted', ({ given, when, and, then }) => {
    given('a diesel car whose last reading is 122000 km after fill-ups every 500 km', withEvery500);
    when('I open the new fill-up form', async () => {
      fake = await openApp(newUrl, { seed, routes: formOnly });
    });
    and('I fill in 245.50 for 38.20 litres without touching the odometer', async () => {
      await fillLitres('245.50', '38.20');
    });
    then('the odometer shows the suggestion 122500, marked Suggested', async () => {
      expect(await screen.findByRole('button', { name: f.useSuggested('122 500') })).toBeTruthy();
      expect(screen.getByText(f.suggested)).toBeTruthy();
    });
    and('Save fill-up stays disabled', async () => {
      expect(saveButton()).toBeDisabled();
      await fireEvent.press(saveButton());
      expect(fake.callsTo('addFuelEntry')).toHaveLength(0);
    });
  });

  test('Backdated fill-up', ({ given, when, and, then }) => {
    given('a diesel car whose last reading is 122000 km after fill-ups every 500 km', withEvery500);
    when('I open the new fill-up form', async () => {
      fake = await openApp(newUrl, { seed, routes: formOnly });
      expect(await screen.findByRole('button', { name: f.useSuggested('122 500') })).toBeTruthy();
    });
    and('I pick a date before the newest fill-up', async () => {
      await fireEvent.press(screen.getByRole('button', { name: f.dateChip(f.today) }));
      await fireEvent(screen.getByTestId('fuel-date-picker'), 'onChange', { type: 'set', nativeEvent: {} }, new Date(2026, 9, 15, 12));
    });
    then('no odometer suggestion is shown and the reading must be typed', async () => {
      await waitFor(() => expect(screen.queryByRole('button', { name: f.useSuggested('122 500') })).toBeNull());
      expect(screen.getByText(f.odometerEmpty)).toBeTruthy();
      await fillLitres('245.50', '38.20');
      expect(saveButton()).toBeDisabled();
      await typeOdometer('121700');
      expect(saveButton()).toBeEnabled();
    });
  });

  test('Edit opens ready', ({ given, when, then, and }) => {
    const entry = aFuelEntry({ quantity: 40, total: 300, unitPrice: 7.5, odometerKm: 12000 });
    given('a diesel car with a fill-up of 40 litres for 300 at 12000 km', () =>
      withCar('DIESEL', (api) => {
        api.state.fuel[SAMPLE_VIN] = [{ ...entry }];
      }),
    );
    when('I open that fill-up', async () => {
      fake = await openApp(`${fuelUrl}/${entry.id}`, { seed, routes: formOnly });
    });
    then('I see its values with no number pad open', async () => {
      expect(await screen.findByTestId('amount-total')).toBeTruthy();
      expect(screen.getByText(en.fuelLog.edit)).toBeTruthy();
      expect(amountShown('total', '300')).toBeTruthy();
      expect(amountShown('quantity', '40')).toBeTruthy();
      expect(amountShown('unitPrice', '7.50')).toBeTruthy();
      expect(screen.getByText('12 000 km')).toBeTruthy();
      expect(screen.queryByRole('button', { name: f.padDelete })).toBeNull();
    });
    and('the footer offers Save fill-up and a quiet Delete fill-up', () => {
      expect(saveButton()).toBeEnabled();
      expect(screen.getByRole('button', { name: f.delete })).toBeTruthy();
    });
  });

  test('A first fill-up has an empty odometer', ({ given, when, then }) => {
    given('a diesel car with no fill-ups', () => withCar('DIESEL'));
    when('I open the new fill-up form', async () => {
      fake = await openApp(newUrl, { seed, routes: formOnly });
    });
    then('the odometer is empty and asks for the reading', async () => {
      expect(await screen.findByText(f.odometerEmpty)).toBeTruthy();
      expect(screen.queryByText(/NaN|^0 km$/)).toBeNull();
      expect(screen.queryByRole('button', { name: /^Use / })).toBeNull();
      // No previous fill-up, so no shortcut chips.
      expect(screen.queryByText(/Same as last time/)).toBeNull();
    });
  });

  const lightestTank = () =>
    withCar('DIESEL', (api) => {
      api.state.fuel[SAMPLE_VIN] = [aFuelEntry({ date: '2026-10-20', odometerKm: 121000, quantity: 38, total: 240 })];
      const points = [6.8, 6.5, 6.9, 6.4, 6.5, 6.1].map((consumption, i) => ({
        entryId: globalThis.crypto.randomUUID(),
        date: `2026-0${3 + i}-01`,
        odometerKm: 118000 + i * 600,
        unitPrice: 6.4,
        consumption,
      }));
      api.state.fuelStats[SAMPLE_VIN] = aFuelStats({
        currency: 'RON',
        entryCount: 7,
        lastOdometerKm: 121000,
        byFuelType: [
          {
            fuelType: 'DIESEL',
            unit: 'L',
            avgConsumption: 6.5,
            previousAvgConsumption: 6.8,
            lastConsumption: 6.1,
            avgUnitPrice: 6.4,
            segmentCount: 6,
            points,
            alert: null,
            gradeComparison: [],
          },
        ],
      });
    });

  /** From the car screen to Fuel, then the add form, filled and saved. */
  const logFromFuel = async (total: string, litres: string, km: string, partly = false) => {
    fake = await openApp('/', { seed });
    await fireEvent.press(await screen.findByRole('button', { name: en.fuelLog.carRow }));
    await fireEvent.press(await screen.findByRole('button', { name: en.fuelLog.addFuel }));
    await fillLitres(total, litres);
    await typeOdometer(km);
    if (partly) await fireEvent.press(screen.getByRole('switch', { name: f.fullTank }));
    // The refetch after the save asks for the Fuel screen's period, the form's and the sheet's own.
    if (failStatsAfterSave) for (let i = 0; i < 6; i++) fake.failNext('getFuelStats', 500, null);
    await fireEvent.press(saveButton());
  };
  /** From the Car screen: its footer pushes the add form straight on top, with Fuel not in the stack. */
  const logFromCar = async (total: string, litres: string, km: string) => {
    fake = await openApp('/', { seed });
    await fireEvent.press(await screen.findByRole('button', { name: en.fuelLog.addFuel }));
    await fillLitres(total, litres);
    await typeOdometer(km);
    await fireEvent.press(saveButton());
  };
  let failStatsAfterSave = false;
  beforeEach(() => {
    failStatsAfterSave = false;
  });
  const sheet = () => screen.findByText(en.fuelLog.saved.title);
  const sv = en.fuelLog.saved;

  test('Saved sheet with consumption', ({ given, when, then, and }) => {
    given('a diesel car with a last reading of 121000 km and statistics averaging 6.5 over six tanks', lightestTank);
    when('I add a fill-up of 38.2 litres for 245.5 at 121626 km from the Fuel screen', () => logFromFuel('245.5', '38.2', '121626'));
    then('the saved sheet shows 6.1 with "0.4 lower than your average" and "Your lightest tank in six fill-ups."', async () => {
      await sheet();
      expect(screen.getByTestId('saved-hero-value')).toHaveTextContent('6.1');
      expect(screen.getByText(sv.thisTank)).toBeTruthy();
      expect(await screen.findByText(sv.lower('0.4'))).toBeTruthy();
      expect(screen.getByText(sv.sentence.lightest(6))).toBeTruthy();
      expect(screen.getByTestId('saved-bars')).toBeTruthy();
    });
    and('it shows the cost per km 0.39 and 626 km since the last fill-up', () => {
      expect(screen.getByText(sv.costPerKm)).toBeTruthy();
      expect(screen.getByText('0.39')).toBeTruthy();
      expect(screen.getByText(sv.sinceLast)).toBeTruthy();
      expect(screen.getByText('626')).toBeTruthy();
    });
    when('I press Done', async () => {
      await fireEvent.press(within(screen.getByTestId('saved-sheet')).getByRole('button', { name: sv.done }));
    });
    then('I am back on the Fuel screen', async () => {
      await waitFor(() => expect(screen.queryByText(sv.title)).toBeNull());
      expect(await screen.findByText(s.history)).toBeTruthy();
      expect(screen.queryByRole('button', { name: f.save })).toBeNull();
    });
  });

  test('Saved sheet leads to the fuel history', ({ given, when, and, then }) => {
    given('a diesel car with a last reading of 121000 km and statistics averaging 6.5 over six tanks', lightestTank);
    when('I add a fill-up of 38.2 litres for 245.5 at 121626 km from the Fuel screen', () => logFromFuel('245.5', '38.2', '121626'));
    and('I press See fuel history', async () => {
      await sheet();
      await fireEvent.press(screen.getByRole('button', { name: sv.history }));
    });
    then('I am on the Fuel screen', async () => {
      await waitFor(() => expect(screen.queryByText(sv.title)).toBeNull());
      expect(await screen.findByText(s.history)).toBeTruthy();
      expect(screen.queryByRole('button', { name: f.save })).toBeNull();
    });
  });

  test('Saved sheet without consumption', ({ given, when, then, and }) => {
    given('a diesel car with a last reading of 121000 km and statistics averaging 6.5 over six tanks', lightestTank);
    when('I add a partial fill-up of 20 litres for 130 at 121300 km from the Fuel screen', () => logFromFuel('130', '20', '121300', true));
    then('the saved sheet shows the totals and "Consumption appears after your next full tank."', async () => {
      await sheet();
      expect(screen.getByText(sv.noConsumption)).toBeTruthy();
      expect(screen.getByText(/20\.00 L · 130\.00 RON/)).toBeTruthy();
    });
    and('it shows no consumption, comparison, bars or facts', () => {
      expectBare();
    });
  });

  test('A first fill-up has nothing to compare', ({ given, when, then, and }) => {
    given('a diesel car with no fill-ups', () => withCar('DIESEL'));
    when('I add a fill-up of 38.2 litres for 245.5 at 84210 km from the Fuel screen', () => logFromFuel('245.5', '38.2', '84210'));
    then('the saved sheet shows the totals and "Consumption appears after your next full tank."', async () => {
      await sheet();
      expect(screen.getByText(sv.noConsumption)).toBeTruthy();
      expect(screen.getByText(/38\.20 L · 245\.50 RON/)).toBeTruthy();
    });
    and('it shows no consumption, comparison, bars or facts', () => {
      expectBare();
    });
  });

  test('Stats refetch fails', ({ given, and, when, then }) => {
    given('a diesel car with a last reading of 121000 km and statistics averaging 6.5 over six tanks', lightestTank);
    and('the statistics fail to load after saving', () => {
      failStatsAfterSave = true;
    });
    when('I add a fill-up of 38.2 litres for 245.5 at 121626 km from the Fuel screen', () => logFromFuel('245.5', '38.2', '121626'));
    then('the saved sheet shows 6.1 and the totals', async () => {
      await sheet();
      expect(screen.getByTestId('saved-hero-value')).toHaveTextContent('6.1');
      expect(screen.getByText(/38\.20 L · 245\.50 RON/)).toBeTruthy();
    });
    and('the comparison and bars are absent', async () => {
      await waitFor(() => expect(screen.queryByLabelText(en.common.loading)).toBeNull());
      expect(screen.queryByText(/lower than your average|higher than your average/)).toBeNull();
      expect(screen.queryByTestId('saved-bars')).toBeNull();
      expect(screen.queryByText(sv.sentence.lightest(6))).toBeNull();
    });
  });

  test('Done returns to the Car screen when the flow started there', ({ given, when, and, then }) => {
    given('a diesel car with a last reading of 121000 km and statistics averaging 6.5 over six tanks', lightestTank);
    when('I add a fill-up of 38.2 litres for 245.5 at 121626 km from the Car screen', () => logFromCar('245.5', '38.2', '121626'));
    and('I press Done', async () => {
      await sheet();
      await fireEvent.press(within(screen.getByTestId('saved-sheet')).getByRole('button', { name: sv.done }));
    });
    then('I am back on the Car screen', async () => {
      await waitFor(() => expect(screen.queryByText(sv.title)).toBeNull());
      expect(screen).toHavePathname('/');
      expect(await screen.findByRole('button', { name: en.fuelLog.addFuel })).toBeTruthy();
      expect(screen.queryByRole('button', { name: f.save })).toBeNull();
    });
  });

  test('See fuel history reaches Fuel when the flow started on the Car screen', ({ given, when, and, then }) => {
    given('a diesel car with a last reading of 121000 km and statistics averaging 6.5 over six tanks', lightestTank);
    when('I add a fill-up of 38.2 litres for 245.5 at 121626 km from the Car screen', () => logFromCar('245.5', '38.2', '121626'));
    and('I press See fuel history', async () => {
      await sheet();
      await fireEvent.press(screen.getByRole('button', { name: sv.history }));
    });
    then('I am on the Fuel screen', async () => {
      await waitFor(() => expect(screen.queryByText(sv.title)).toBeNull());
      await waitFor(() => expect(screen).toHavePathname(fuelUrl));
      expect(await screen.findByText(s.history)).toBeTruthy();
    });
  });
});

