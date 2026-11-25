/* With the app in Romanian, the passport screens speak Romanian and write dates the Romanian way. */
import AsyncStorage from '@react-native-async-storage/async-storage';
import { screen } from 'expo-router/testing-library';

import { ro } from '@/shared/i18n/ro';

import { aPassport, aVehicle } from './fake-api';
import { openApp } from './harness';

beforeEach(async () => {
  await AsyncStorage.setItem('language', 'ro');
});

test('the passport list shows its expiry in Romanian', async () => {
  const passport = aPassport({ createdAt: '2026-03-10T10:00:00Z', expiresAt: '2026-09-10T10:00:00Z' });
  await openApp('/passports', {
    seed: (api) => {
      api.state.vehicles.push(aVehicle());
      api.state.passports.push(passport);
    },
  });
  expect(await screen.findByText(ro.passport!.expires!('10 sept. 2026'))).toBeTruthy();
});

test('a passport opens with its frozen-snapshot text and created date in Romanian', async () => {
  const passport = aPassport({ createdAt: '2026-03-10T10:00:00Z' });
  await openApp(`/passports/${passport.id}`, {
    seed: (api) => {
      api.state.vehicles.push(aVehicle());
      api.state.passports.push(passport);
    },
  });
  expect(await screen.findByText(ro.passport!.frozen!)).toBeTruthy();
  expect(screen.getByText(ro.passport!.created!('10 mar. 2026'))).toBeTruthy();
  expect(screen.getByRole('button', { name: ro.passport!.revoke! })).toBeTruthy();
});
