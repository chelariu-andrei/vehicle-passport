/* With the app in Romanian, the deadlines row, the document status screen and the reminders speak Romanian. */
import AsyncStorage from '@react-native-async-storage/async-storage';
import { screen, waitFor } from 'expo-router/testing-library';

import { formatLocalDate } from '@/features/event';
import { ro } from '@/shared/i18n/ro';

import type { FakeApi } from './fake-api';
import { aVehicle, anEvent, SAMPLE_VIN } from './fake-api';
import { openApp } from './harness';

const plusDays = (days: number) => {
  const d = new Date();
  d.setDate(d.getDate() + days);
  return formatLocalDate(d);
};
const itp = (validUntil: string) => anEvent({ type: 'ITP', date: '2025-01-01', validFrom: '2025-01-01', validUntil });
const seedWith = (...events: ReturnType<typeof anEvent>[]) => (api: FakeApi) => {
  api.state.vehicles.push(aVehicle());
  api.state.events[SAMPLE_VIN] = events;
};

beforeEach(async () => {
  await AsyncStorage.setItem('language', 'ro');
});

test('the Deadlines row on the car screen names the document and counts days in Romanian', async () => {
  await openApp('/', { seed: seedWith(itp(plusDays(20))) });
  const row = await screen.findByRole('button', { name: ro.deadlines!.row!.label! });
  await waitFor(() => expect(row.props.accessibilityValue).toEqual({ text: ro.deadlines!.row!.inDays!('ITP', 20) }));
  expect(ro.deadlines!.row!.inDays!('ITP', 20)).toBe('ITP în 20 de zile');
});

test('the document status screen lists every document in Romanian', async () => {
  await openApp(`/vehicles/${SAMPLE_VIN}/deadlines`, { seed: seedWith(itp(plusDays(20))) });
  expect(await screen.findByText(ro.deadlines!.title!)).toBeTruthy();
  expect(screen.getByText(ro.deadlines!.kind!.FIRST_AID_KIT!)).toBeTruthy();
  expect(screen.getAllByText(ro.deadlines!.status!.NOT_RECORDED!).length).toBeGreaterThan(0);
});
