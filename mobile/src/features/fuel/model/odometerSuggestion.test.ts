import type { StatsPoint } from './chartData';
import { suggestOdometer } from './odometerSuggestion';

const pt = (date: string, odometerKm: number): StatsPoint => ({
  entryId: '00000000-0000-0000-0000-000000000000',
  date,
  odometerKm,
  unitPrice: 6,
});

const points = [
  pt('2026-01-01', 120000),
  pt('2026-02-01', 120600),
  pt('2026-03-01', 121250),
  pt('2026-04-01', 121800),
];

describe('suggestOdometer', () => {
  it('adds the median gap to the last reading', () => {
    expect(suggestOdometer({ lastOdometerKm: 121900, points, date: '2026-05-01' })).toEqual({
      km: 122500,
      kind: 'suggested',
    });
  });
  it('averages the two middle gaps for an even count', () => {
    const five = [...points, pt('2026-04-15', 122500)];
    // gaps 600, 650, 550, 700 -> median 625
    expect(suggestOdometer({ lastOdometerKm: 122500, points: five, date: '2026-05-01' })?.km).toBe(123125);
  });
  it('falls back to the last reading with fewer than 3 readings', () => {
    expect(suggestOdometer({ lastOdometerKm: 121900, points: points.slice(0, 2), date: '2026-05-01' })).toEqual({
      km: 121900,
      kind: 'last',
    });
  });
  it('is null without a last reading', () => {
    expect(suggestOdometer({ lastOdometerKm: null, points, date: '2026-05-01' })).toBeNull();
  });
  it('is null when the date is before the newest fill-up', () => {
    expect(suggestOdometer({ lastOdometerKm: 121900, points, date: '2026-03-15' })).toBeNull();
  });
});
