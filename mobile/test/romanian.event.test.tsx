/* With the app in Romanian, the history and the record screens speak Romanian, with Romanian dates and numbers. */
import AsyncStorage from '@react-native-async-storage/async-storage';
import { screen } from 'expo-router/testing-library';

import { lockedEvents } from '@/features/event';
import { ro } from '@/shared/i18n/ro';

import type { FakeApi } from './fake-api';
import { aVehicle, anEvent, SAMPLE_VIN } from './fake-api';
import { openApp } from './harness';

const EVENT_ID = '3f0c2f6e-5b0a-4d58-9d0e-1c7f2a9b4e11';

const seed = (api: FakeApi) => {
  api.state.vehicles.push(aVehicle());
  api.state.events[SAMPLE_VIN] = [anEvent({ id: EVENT_ID, type: 'SERVICE', date: '2024-03-10', odometerKm: 84200, costAmount: 350, currency: 'RON' })];
};

beforeEach(async () => {
  await AsyncStorage.setItem('language', 'ro');
  lockedEvents.clear();
});

test('the history lists a record with a Romanian title, month and number grouping', async () => {
  await openApp('/history', { seed });
  expect(await screen.findByText(ro.timeline!.tabSubtitle!(1))).toBeTruthy();
  expect(screen.getByText(ro.event!.type!.SERVICE!)).toBeTruthy();
  expect(screen.getByText('mar.')).toBeTruthy();
  expect(screen.getByText('84.200 km · 350 RON')).toBeTruthy();
  expect(screen.getByRole('button', { name: ro.vehicle!.addEvent! })).toBeTruthy();
});

test('a record opens with its odometer in Romanian grouping', async () => {
  await openApp(`/vehicles/${SAMPLE_VIN}/events/${EVENT_ID}`, { seed });
  expect(await screen.findByText(ro.event!.odometer!)).toBeTruthy();
  expect(screen.getByText('84.200')).toBeTruthy();
});
