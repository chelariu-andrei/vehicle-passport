/* With the app in Romanian, the scans inbox and the capture screen speak Romanian. */
import AsyncStorage from '@react-native-async-storage/async-storage';
import { screen } from 'expo-router/testing-library';

import { ro } from '@/shared/i18n/ro';

import { aVehicle } from './fake-api';
import { openApp } from './harness';

beforeEach(async () => {
  await AsyncStorage.setItem('language', 'ro');
});

test('the empty scans inbox invites a first scan in Romanian', async () => {
  await openApp('/scans', { seed: (api) => api.state.vehicles.push(aVehicle()) });
  expect(await screen.findByText(ro.scans!.emptyTitle!)).toBeTruthy();
  expect(screen.getByText(ro.scans!.emptyBody!)).toBeTruthy();
});
