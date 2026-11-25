import AsyncStorage from '@react-native-async-storage/async-storage';
import { focusManager, onlineManager } from '@tanstack/react-query';
import { act, fireEvent, screen, waitFor, within } from 'expo-router/testing-library';
import { router } from 'expo-router';
import { defineFeature, loadFeature, setJestCucumberConfiguration } from 'jest-cucumber';
import { StyleSheet } from 'react-native';

import { formatLocalDate } from '@/features/event';
import { claimStore } from '@/features/vehicle';
import { tokens, type ColorName } from '@/shared/design';
import { en } from '@/shared/i18n/en';

import { fakeAuth } from '../fakes/auth';
import type { FakeApi, FuelStatsResponse } from '../fake-api';
import { aClaim, aFuelEntry, aFuelStats, aVehicle, anEvent, SAMPLE_VIN } from '../fake-api';
import { openApp, registerVin } from '../harness';

setJestCucumberConfiguration({ errors: true });
const feature = loadFeature('../../features/garage.feature', { loadRelativePath: true });

const OTHER_VIN = 'WBAZZZ1JZXW000002';

beforeEach(async () => {
  await AsyncStorage.clear();
});
afterEach(() => {
  onlineManager.setOnline(true);
  jest.restoreAllMocks();
});

const me = () => fakeAuth.userId!;
const press = (name: string) => fireEvent.press(screen.getByRole('button', { name }));

/** The app comes back to the foreground: stale queries refetch. */
async function returnToApp() {
  await act(async () => {
    focusManager.setFocused(false);
    focusManager.setFocused(true);
  });
}

/** Claims sit in the car list, which opens from the title when there are two cars or more. */
async function openCarList() {
  await fireEvent.press(await screen.findByRole('button', { name: new RegExp(`${en.cars.switch}$`) }));
  expect(await screen.findByText(en.cars.title)).toBeTruthy();
}
async function closeCarList() {
  await fireEvent.press(screen.getByLabelText(en.common.dismiss, { includeHiddenElements: true }));
  await waitFor(() => expect(screen.queryByText(en.cars.title)).toBeNull());
}

const plusDays = (days: number) => {
  const d = new Date();
  d.setDate(d.getDate() + days);
  return formatLocalDate(d);
};

type TypeStats = FuelStatsResponse['byFuelType'][number];
const point = (i: number, consumption: number | null) => ({
  entryId: `00000000-0000-4000-8000-00000000000${i}`,
  date: `2026-0${i + 1}-01`,
  odometerKm: 10_000 + i * 600,
  unitPrice: 7.2,
  consumption,
});
const typeStats = (o: Partial<TypeStats> = {}): TypeStats => ({
  fuelType: 'DIESEL',
  unit: 'L',
  avgConsumption: 6.5,
  previousAvgConsumption: null,
  lastConsumption: 6.2,
  avgUnitPrice: 7.2,
  segmentCount: 6,
  points: [null, 6.9, 6.4, 6.8, 6.5, 6.6, 6.2].map((c, i) => point(i, c)),
  alert: null,
  gradeComparison: [],
  ...o,
});
const fuelStats = (...byFuelType: TypeStats[]): FuelStatsResponse =>
  aFuelStats({ currency: 'RON', entryCount: 7, totalCost: 2100, costPerKm: 0.42, byFuelType });

const itp = (validUntil: string) => anEvent({ type: 'ITP', date: '2025-01-01', validFrom: '2025-01-01', validUntil });
const rca = (validUntil: string) =>
  anEvent({
    type: 'INSURANCE',
    date: '2025-01-01',
    validFrom: '2025-01-01',
    validUntil,
    details: { kind: 'INSURANCE', coverage: 'RCA', insurer: 'Allianz', policyNumber: null } as never,
  });
const DOCUMENTS: Record<string, () => ReturnType<typeof anEvent>[]> = {
  'ITP expires in 12 days': () => [itp(plusDays(12)), rca(plusDays(200))],
  'RCA expired 2 days ago': () => [rca(plusDays(-2)), itp(plusDays(5))],
  'documents are all far away': () => [itp(plusDays(300)), rca(plusDays(200))],
};

const fuelCard = () => screen.findByTestId('fuel-card');
const deadlinesRow = () => screen.findByRole('button', { name: en.deadlines.row.label });

async function openGarageWithClaim(claimId = aClaim().claimId) {
  const fake = await openApp('/', {
    seed: (seeded) => {
      seeded.state.vehicles.push(aVehicle(), aVehicle({ vin: 'WVWZZZ1JZXW000003', model: 'Polo' }));
      seeded.state.claims[OTHER_VIN] = [{ claimId, filedAt: '2025-01-15T10:00:00Z' }];
    },
  });
  await claimStore.upsert(me(), { claimId, vin: OTHER_VIN, filedAt: '2025-01-15T10:00:00Z' });
  // The car list may already have read the (empty) store; coming back to the app is how the user would see the row.
  await returnToApp();
  await openCarList();
  expect(await screen.findByText(en.garage.waiting)).toBeTruthy();
  return { fake, claimId };
}

defineFeature(feature, (test) => {
  let fake: FakeApi;
  let claimId = '';

  test('An approved claim resolves itself', ({ given, when, then }) => {
    given('I have a pending claim row for a VIN', async () => {
      ({ fake } = await openGarageWithClaim());
    });
    when('my garage list contains that VIN', async () => {
      fake.state.vehicles.push(aVehicle({ vin: OTHER_VIN, model: 'Passat' }));
      await returnToApp();
    });
    then('the claim row is gone and the vehicle is in the car list', async () => {
      expect(await screen.findByRole('button', { name: `Volkswagen Passat, ${OTHER_VIN}` })).toBeTruthy();
      await waitFor(() => expect(screen.queryByText(en.garage.waiting)).toBeNull());
      expect(await claimStore.list(me())).toEqual([]);
    });
  });

  test('The odometer comes from the latest entry', ({ given, when, then }) => {
    given('a car with entries at 100 km, confirmed and 200 km, documented', async () => {
      fake = await openApp('/', {
        seed: (seeded) => {
          seeded.state.vehicles.push(aVehicle());
          seeded.state.events[SAMPLE_VIN] = [
            anEvent({ date: '2024-06-01', odometerKm: 200, evidence: 'DOCUMENTED' }),
            anEvent({ date: '2024-01-01', odometerKm: 100, evidence: 'USER_CONFIRMED' }),
          ];
        },
      });
    });
    when('I open the app', async () => {
      expect(await screen.findByText(SAMPLE_VIN)).toBeTruthy();
    });
    then(/^the home screen shows "(.*)" with no evidence badge next to it$/, async (odometer: string) => {
      const facts = within(await screen.findByTestId('car-facts'));
      expect(await facts.findByText(odometer)).toBeTruthy();
      expect(facts.queryByLabelText(en.evidence.a11y('documented'))).toBeNull();
      expect(facts.queryByLabelText(en.evidence.a11y('confirmed'))).toBeNull();
    });
  });

  test('A car with no history', ({ given, then }) => {
    given('a car with no entries', async () => {
      fake = await openApp('/', { seed: (seeded) => seeded.state.vehicles.push(aVehicle()) });
    });
    then(/^the home screen shows "(.*)"$/, async (text: string) => {
      expect(await screen.findByText(text)).toBeTruthy();
    });
  });

  test('The car screen holds only what recurs', ({ given, when, then, and }) => {
    given('a car with history and fill-ups', () => undefined);
    when('I open the app', async () => {
      fake = await openApp('/', {
        seed: (seeded) => {
          seeded.state.vehicles.push(aVehicle());
          seeded.state.events[SAMPLE_VIN] = [anEvent({ date: '2024-06-01', odometerKm: 200 })];
          seeded.state.fuelStats[SAMPLE_VIN] = fuelStats(typeStats());
        },
        routes: { 'vehicles/[vin]/fuel/index': () => null, 'vehicles/[vin]/fuel/new': () => null },
      });
      expect(await screen.findByText(SAMPLE_VIN)).toBeTruthy();
    });
    then(/^the car screen shows "(.*)", the Fuel card with "(.*)" and the Deadlines row$/, async (action: string, value: string) => {
      expect(await screen.findByRole('button', { name: action })).toBeTruthy();
      expect(await within(await fuelCard()).findByText(value)).toBeTruthy();
      expect(await deadlinesRow()).toBeTruthy();
    });
    and(/^it does not show "(.*)", "(.*)", a History heading or "(.*)"$/, (record: string, passport: string, scan: string) => {
      expect(screen.queryByRole('button', { name: record })).toBeNull();
      expect(screen.queryByRole('button', { name: passport })).toBeNull();
      expect(screen.queryByRole('button', { name: scan })).toBeNull();
      expect(screen.queryByRole('header', { name: en.vehicle.history })).toBeNull();
      expect(screen.queryByRole('button', { name: en.deadlines.bellLabel })).toBeNull();
    });
    when('I tap the Fuel card', async () => {
      await fireEvent.press(await fuelCard());
    });
    then('the fuel screen opens', async () => {
      await waitFor(() => expect(screen).toHavePathname(`/vehicles/${SAMPLE_VIN}/fuel`));
    });
    when(/^I go back and tap "(.*)"$/, async (action: string) => {
      await act(async () => router.back());
      await waitFor(() => expect(screen).toHavePathname('/'));
      await press(action);
    });
    then('the add-fuel form opens', async () => {
      await waitFor(() => expect(screen).toHavePathname(`/vehicles/${SAMPLE_VIN}/fuel/new`));
    });
  });

  test('The Fuel card compares with the 6 months before', ({ given, when, then }) => {
    given('a car whose average went from 6.8 to 6.5 L/100 km', () => undefined);
    when('I open the app', async () => {
      fake = await openApp('/', {
        seed: (seeded) => {
          seeded.state.vehicles.push(aVehicle());
          seeded.state.fuelStats[SAMPLE_VIN] = fuelStats(typeStats({ previousAvgConsumption: 6.8 }));
        },
      });
    });
    then(/^the Fuel card shows "(.*)" and "(.*)"$/, async (delta: string, cost: string) => {
      const card = within(await fuelCard());
      expect(await card.findByText(delta)).toBeTruthy();
      expect(card.getByText(cost)).toBeTruthy();
    });
  });

  test("A hybrid's Fuel card names the fuel it shows", ({ given, when, then, and }) => {
    given('a hybrid with more petrol than electric fill-ups', () => undefined);
    when('I open the app', async () => {
      fake = await openApp('/', {
        seed: (seeded) => {
          seeded.state.vehicles.push(aVehicle({ fuel: 'HYBRID' }));
          seeded.state.fuelStats[SAMPLE_VIN] = fuelStats(
            typeStats({ fuelType: 'ELECTRIC', unit: 'KWH', avgConsumption: 15.2, points: [point(0, null), point(1, 15.2)] }),
            typeStats({ fuelType: 'PETROL' }),
          );
        },
      });
    });
    then(/^the Fuel card shows "(.*)"$/, async (value: string) => {
      expect(await within(await fuelCard()).findByText(value)).toBeTruthy();
    });
    and('it shows nothing in kWh', async () => {
      expect(within(await fuelCard()).queryByText(/kWh/)).toBeNull();
    });
  });

  test("The Fuel card's bars run oldest to newest", ({ given, when, then }) => {
    // Oldest to newest: 6.9, 6.4, 6.8, 6.5, 6.6, 6.2.
    const values = [6.9, 6.4, 6.8, 6.5, 6.6, 6.2];
    given('a car whose stats list its fill-ups newest first', () => undefined);
    when('I open the app', async () => {
      fake = await openApp('/', {
        seed: (seeded) => {
          seeded.state.vehicles.push(aVehicle());
          const points = values.map((c, i) => point(i, c)).reverse();
          seeded.state.fuelStats[SAMPLE_VIN] = fuelStats(typeStats({ points }));
        },
      });
    });
    then('the bars run oldest to newest and only the newest is in the brand colour', async () => {
      const bars = await screen.findAllByTestId('fuel-card-bar', { includeHiddenElements: true });
      expect(bars).toHaveLength(6);
      const style = (i: number) => StyleSheet.flatten(bars[i].props.style);
      const heights = bars.map((_, i) => style(i).height as number);
      // Highest first (6.9), lowest last (6.2).
      expect(heights[0]).toBe(Math.max(...heights));
      expect(heights[5]).toBe(Math.min(...heights));
      const brand = [tokens.color.dark.brand, tokens.color.light.brand];
      expect(brand).toContain(style(5).backgroundColor);
      for (let i = 0; i < 5; i++) expect(brand).not.toContain(style(i).backgroundColor);
    });
  });

  test("The Fuel card says when fuel data cannot be loaded", ({ given, when, then }) => {
    given('the fuel stats cannot be loaded', () => undefined);
    when('I open the app', async () => {
      fake = await openApp('/', {
        seed: (seeded) => {
          seeded.state.vehicles.push(aVehicle());
          seeded.failNext('getFuelStats', 500, null);
        },
      });
    });
    then(/^the Fuel card reads "(.*)" and shows no number$/, async (text: string) => {
      const card = await fuelCard();
      expect(await within(card).findByText(text)).toBeTruthy();
      expect(within(card).queryByText(/L\/100 km|NaN|0\.0/)).toBeNull();
    });
  });

  test('Fuel card without a number to show', ({ given, when, then }) => {
    let fillUps = '';
    given(/^a car with (.*)$/, (text: string) => {
      fillUps = text;
    });
    when('I open the app', async () => {
      fake = await openApp('/', {
        seed: (seeded) => {
          seeded.state.vehicles.push(aVehicle());
          if (fillUps === 'fill-ups but no consumption') {
            // One full tank: an entry, but nothing to measure yet.
            seeded.state.fuel[SAMPLE_VIN] = [aFuelEntry({ date: '2026-10-01', odometerKm: 10_000 })];
          } else if (fillUps === 'only fill-ups older than 6 months') {
            seeded.state.fuel[SAMPLE_VIN] = [aFuelEntry({ date: '2024-03-01', odometerKm: 10_000 })];
            // The 6-month stats see none of them.
            seeded.state.fuelStats[SAMPLE_VIN] = aFuelStats();
          }
        },
      });
    });
    then(/^the Fuel card reads "(.*)" and shows no number$/, async (text: string) => {
      const card = await fuelCard();
      expect(await within(card).findByText(text)).toBeTruthy();
      expect(within(card).queryByText(/L\/100 km|NaN|0\.0/)).toBeNull();
    });
  });

  test('Deadlines row names the most urgent document', ({ given, when, then }) => {
    let documents = '';
    given(/^a car whose (.*)$/, (text: string) => {
      documents = text;
    });
    when('I open the app', async () => {
      fake = await openApp('/', {
        seed: (seeded) => {
          seeded.state.vehicles.push(aVehicle());
          seeded.state.events[SAMPLE_VIN] = DOCUMENTS[documents]();
        },
      });
    });
    then(/^the Deadlines row reads "(.*)" in the (.*) colour$/, async (value: string, tone: string) => {
      const row = await deadlinesRow();
      await waitFor(() => expect(row.props.accessibilityValue).toEqual({ text: value }));
      const shown = within(row).getByText(value);
      const colour = tone as ColorName;
      expect([tokens.color.dark[colour], tokens.color.light[colour]]).toContain(StyleSheet.flatten(shown.props.style).color);
    });
  });

  test('The Deadlines row opens Document status', ({ given, when, then }) => {
    given(/^a car whose (.*)$/, async (text: string) => {
      fake = await openApp('/', {
        seed: (seeded) => {
          seeded.state.vehicles.push(aVehicle());
          seeded.state.events[SAMPLE_VIN] = DOCUMENTS[text]();
        },
      });
    });
    when('I tap the Deadlines row', async () => {
      await fireEvent.press(await deadlinesRow());
    });
    then('Document status opens', async () => {
      await waitFor(() => expect(screen).toHavePathname(`/vehicles/${SAMPLE_VIN}/deadlines`));
    });
  });

  test('Filing the same claim twice shows one row', ({ given, when, then }) => {
    given('I have a pending claim row for a VIN', async () => {
      claimId = aClaim().claimId;
      ({ fake } = await openGarageWithClaim(claimId));
    });
    when('I register that VIN and the API answers 202 with the same claim id', async () => {
      await closeCarList();
      fake.state.otherOwnerVins.add(OTHER_VIN);
      // The fake issues claim ids with randomUUID; this makes it answer with the one already filed.
      jest.spyOn(globalThis.crypto, 'randomUUID').mockReturnValue(claimId as ReturnType<typeof crypto.randomUUID>);
      await registerVin(OTHER_VIN);
      expect(await screen.findByText(en.vehicleForm.filedBody)).toBeTruthy();
      await press(en.journey.done);
    });
    then('I see one pending claim row', async () => {
      await openCarList();
      await waitFor(() => expect(screen.getAllByText(en.garage.waiting)).toHaveLength(1));
      expect(await claimStore.list(me())).toHaveLength(1);
    });
  });

  test('Withdrawing removes the row', ({ given, when, then }) => {
    let answer = '';
    given('I have a pending claim row for a VIN', async () => {
      ({ fake, claimId } = await openGarageWithClaim());
    });
    when(/^I withdraw it and the API answers (.*)$/, async (text: string) => {
      answer = text;
      const refused = /^(\d{3}) "(.*)"$/.exec(text);
      if (refused) fake.failNext('withdrawClaim', Number(refused[1]), refused[2]);
      await press(en.garage.withdraw);
    });
    then('the row is gone', async () => {
      await waitFor(() => expect(screen.queryByText(en.garage.waiting)).toBeNull());
      expect(await claimStore.list(me())).toEqual([]);
      expect(fake.callsTo('withdrawClaim')).toHaveLength(1);
      if (answer === '204') expect(screen.queryByText(en.errors.codes['claim-not-pending'])).toBeNull();
      else expect(await screen.findByText('That claim was already decided.')).toBeTruthy();
    });
  });

  test('Offline garage', ({ given, when, then }) => {
    given('my garage has loaded', async () => {
      fake = await openApp('/', { seed: (seeded) => seeded.state.vehicles.push(aVehicle()) });
      expect(await screen.findByText('Volkswagen Golf')).toBeTruthy();
    });
    when('the connection drops', async () => {
      await act(async () => onlineManager.setOnline(false));
    });
    then('I see the offline banner and my car is still shown', () => {
      expect(screen.getByText(en.errors.offlineBanner)).toBeTruthy();
      expect(screen.getByText('Volkswagen Golf')).toBeTruthy();
    });
  });
});
