/* With the app in Romanian, the garage and the car screen speak Romanian. */
import AsyncStorage from '@react-native-async-storage/async-storage';
import { fireEvent, screen, within } from 'expo-router/testing-library';

import { ro } from '@/shared/i18n/ro';

import { aVehicle } from './fake-api';
import { openApp } from './harness';

beforeEach(async () => {
  await AsyncStorage.setItem('language', 'ro');
});

test('the empty garage invites a first car in Romanian', async () => {
  await openApp('/');
  expect(await screen.findByText(ro.garage!.emptyTitle!)).toBeTruthy();
  expect(screen.getByText(ro.garage!.emptyBody!)).toBeTruthy();
  expect(screen.getByRole('button', { name: ro.cars!.add! })).toBeTruthy();
});

test('the car screen shows its facts and menu in Romanian', async () => {
  await openApp('/', { seed: (api) => api.state.vehicles.push(aVehicle()) });
  expect(await screen.findByText(ro.vehicle!.illustrative!)).toBeTruthy();
  expect(screen.getByRole('button', { name: ro.vehicle!.more! })).toBeTruthy();
  expect(within(screen.getByTestId('car-facts')).getByText(`2015 · ${ro.fuel!.DIESEL!} · 1.6 TDI`)).toBeTruthy();
});

test('the add-a-car journey opens in Romanian', async () => {
  await openApp('/', { autoJourney: false });
  await fireEvent.press(await screen.findByRole('button', { name: ro.cars!.add! }));
  expect(await screen.findByText(ro.journey!.vinTitle!)).toBeTruthy();
  expect(screen.getByText(ro.journey!.count!(0))).toBeTruthy();
});
