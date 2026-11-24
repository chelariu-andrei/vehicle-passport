import AsyncStorage from '@react-native-async-storage/async-storage';
import { screen, waitFor, within } from 'expo-router/testing-library';

import { formatLocalDate } from '@/features/event';
import { en } from '@/shared/i18n/en';

import type { FakeApi } from '../fake-api';
import { aVehicle, anEvent, SAMPLE_VIN } from '../fake-api';
import { openApp } from '../harness';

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

const row = () => screen.findByRole('button', { name: en.deadlines.row.label });

beforeEach(async () => {
  await AsyncStorage.clear();
});

/* The Deadlines row on the car screen; the most urgent document and its tone are covered in garage.feature. */
describe('the Deadlines row', () => {
  it('names a document that expires today', async () => {
    await openApp('/', { seed: seedWith(itp(plusDays(0))) });
    const r = await row();
    await waitFor(() => expect(r.props.accessibilityValue).toEqual({ text: en.deadlines.row.today('ITP') }));
  });

  it('says one day, not one days', async () => {
    await openApp('/', { seed: seedWith(itp(plusDays(1))) });
    const r = await row();
    await waitFor(() => expect(r.props.accessibilityValue).toEqual({ text: 'ITP in 1 day' }));
  });

  it('shows no value, and no guess, while the status cannot be loaded', async () => {
    const fake = await openApp('/', {
      seed: (api) => {
        seedWith(itp(plusDays(12)))(api);
        api.failNext('getDeadlines', 500, null);
      },
    });
    const r = await row();
    await waitFor(() => expect(fake.callsTo('getDeadlines').length).toBeGreaterThan(0));
    expect(r.props.accessibilityValue?.text).toBeUndefined();
    expect(within(r).queryByText(en.deadlines.row.allClear)).toBeNull();
  });
});
