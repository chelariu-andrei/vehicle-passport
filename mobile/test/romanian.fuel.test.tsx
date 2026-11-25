/* With the app in Romanian, the fuel screen speaks Romanian and writes numbers the Romanian way. */
import AsyncStorage from '@react-native-async-storage/async-storage';
import { screen } from 'expo-router/testing-library';

import { ro } from '@/shared/i18n/ro';

import type { FakeApi } from './fake-api';
import { aFuelEntry, aFuelStats, aVehicle, SAMPLE_VIN } from './fake-api';
import { openApp } from './harness';

const url = `/vehicles/${SAMPLE_VIN}/fuel`;
const stub = () => null;
const routes = { 'vehicles/[vin]/fuel/new': stub, 'vehicles/[vin]/fuel/[entryId]': stub };

beforeEach(async () => {
  await AsyncStorage.setItem('language', 'ro');
});

test('with no fill-ups the screen invites the first one in Romanian', async () => {
  await openApp(url, {
    routes,
    seed: (api: FakeApi) => {
      api.state.vehicles.push(aVehicle());
      api.state.fuel[SAMPLE_VIN] = [];
    },
  });
  expect(await screen.findByText(ro.fuelLog!.empty!.title!)).toBeTruthy();
  expect(screen.getByText(ro.fuelLog!.empty!.body!)).toBeTruthy();
  expect(screen.getByRole('button', { name: ro.fuelLog!.addFuel! })).toBeTruthy();
});

test('the statistics read in Romanian with a decimal comma', async () => {
  await openApp(url, {
    routes,
    seed: (api: FakeApi) => {
      api.state.vehicles.push(aVehicle());
      api.state.fuel[SAMPLE_VIN] = [aFuelEntry()];
      api.state.fuelStats[SAMPLE_VIN] = aFuelStats({
        currency: 'RON',
        entryCount: 3,
        lastOdometerKm: 11200,
        totalCost: 900,
        costPerKm: 0.52,
        byFuelType: [
          {
            fuelType: 'DIESEL',
            unit: 'L',
            avgConsumption: 6.9,
            lastConsumption: 7.1,
            previousAvgConsumption: 7.2,
            avgUnitPrice: 7.18,
            segmentCount: 3,
            points: [],
            alert: null,
            gradeComparison: [],
          },
        ],
      });
    },
  });
  expect(await screen.findByText(ro.fuelLog!.stats!.consumption!)).toBeTruthy();
  expect(screen.getByText(ro.fuelLog!.stats!.history!)).toBeTruthy();
  expect(screen.getAllByText(/6,9/).length).toBeGreaterThan(0);
});
