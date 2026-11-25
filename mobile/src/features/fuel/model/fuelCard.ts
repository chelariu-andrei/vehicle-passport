import type { components } from '@/shared/api/generated/schema';
import type { FuelStats } from '../api/useFuelStats';
import type { StatsPoint } from './chartData';
import { fuelTypeChoice } from './fuelDefaults';

type FuelTypeStats = components['schemas']['FuelTypeStats'];
type VehicleFuelType = components['schemas']['FuelType'];

/** The fuel type the Car card shows: most fill-ups in the period, ties in the car's option order. */
export function pickCardStats(stats: FuelStats, vehicleFuel: VehicleFuelType): FuelTypeStats | null {
  const order = fuelTypeChoice(vehicleFuel).options;
  const rank = (s: FuelTypeStats) => {
    const i = order.indexOf(s.fuelType);
    return i === -1 ? order.length : i;
  };
  let best: FuelTypeStats | null = null;
  for (const s of stats.byFuelType) {
    if (
      best === null ||
      s.points.length > best.points.length ||
      (s.points.length === best.points.length && rank(s) < rank(best))
    ) {
      best = s;
    }
  }
  return best;
}

/** Stats points oldest first, which `lastConsumptions` and `priceChange` assume; the API does not promise an order. */
export const oldestFirst = (points: StatsPoint[]): StatsPoint[] =>
  [...points].sort((a, b) => (a.date === b.date ? a.odometerKm - b.odometerKm : a.date < b.date ? -1 : 1));

export function consumptionDelta(
  current: number | null,
  previous: number | null,
): { amount: number; direction: 'less' | 'more' } | null {
  if (current === null || previous === null) return null;
  const diff = current - previous;
  if (Math.abs(diff) < 0.05) return null;
  return { amount: Math.round(Math.abs(diff) * 10) / 10, direction: diff < 0 ? 'less' : 'more' };
}

export function lastConsumptions(points: StatsPoint[], n = 6): number[] {
  const values = points.flatMap((p) => (p.consumption == null ? [] : [p.consumption]));
  return values.slice(-n);
}

export function priceChange(points: StatsPoint[]): number | null {
  if (points.length < 2) return null;
  return points[points.length - 1].unitPrice - points[0].unitPrice;
}
