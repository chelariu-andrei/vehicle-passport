import type { FuelStats } from '../api/useFuelStats';
import { consumptionDelta, lastConsumptions, pickCardStats, priceChange } from './fuelCard';
import type { StatsPoint } from './chartData';

const pt = (consumption: number | null, unitPrice = 6, date = '2026-01-01'): StatsPoint => ({
  entryId: '00000000-0000-0000-0000-000000000000',
  date,
  odometerKm: 1000,
  unitPrice,
  consumption,
});

const typeStats = (fuelType: 'PETROL' | 'ELECTRIC', count: number) => ({
  fuelType,
  unit: fuelType === 'ELECTRIC' ? 'KWH' : 'LITRE',
  segmentCount: 0,
  points: Array.from({ length: count }, () => pt(null)),
  gradeComparison: [],
});

const stats = (byFuelType: unknown[]) => ({ byFuelType }) as unknown as FuelStats;

describe('pickCardStats', () => {
  it('takes the fuel type with the most points', () => {
    const s = stats([typeStats('ELECTRIC', 2), typeStats('PETROL', 5)]);
    expect(pickCardStats(s, 'HYBRID')?.fuelType).toBe('PETROL');
  });
  it('breaks ties by the order of the fuel type options', () => {
    const s = stats([typeStats('ELECTRIC', 2), typeStats('PETROL', 2)]);
    expect(pickCardStats(s, 'HYBRID')?.fuelType).toBe('PETROL');
  });
  it('is null without fuel types', () => {
    expect(pickCardStats(stats([]), 'HYBRID')).toBeNull();
  });
});

describe('consumptionDelta', () => {
  it('reports less', () => expect(consumptionDelta(6.5, 6.8)).toEqual({ amount: 0.3, direction: 'less' }));
  it('reports more', () => expect(consumptionDelta(6.8, 6.5)).toEqual({ amount: 0.3, direction: 'more' }));
  it('ignores tiny differences', () => expect(consumptionDelta(6.5, 6.52)).toBeNull());
  it('needs both sides', () => expect(consumptionDelta(6.5, null)).toBeNull());
});

describe('lastConsumptions', () => {
  it('keeps the newest n consumption values in order', () => {
    const points = [pt(1), pt(null), pt(2), pt(3), pt(4)];
    expect(lastConsumptions(points, 3)).toEqual([2, 3, 4]);
  });
  it('defaults to six', () => {
    expect(lastConsumptions([1, 2, 3, 4, 5, 6, 7].map((v) => pt(v)))).toEqual([2, 3, 4, 5, 6, 7]);
  });
});

describe('priceChange', () => {
  it('is newest minus oldest unit price', () => {
    expect(priceChange([pt(null, 6.4), pt(null, 6.5), pt(null, 6.7)])).toBeCloseTo(0.3);
  });
  it('is null with fewer than two points', () => expect(priceChange([pt(null)])).toBeNull());
});
