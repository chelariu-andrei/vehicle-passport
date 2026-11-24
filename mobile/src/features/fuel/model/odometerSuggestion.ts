import type { StatsPoint } from './chartData';

function median(values: number[]): number {
  const sorted = [...values].sort((a, b) => a - b);
  const mid = Math.floor(sorted.length / 2);
  return sorted.length % 2 === 1 ? sorted[mid] : Math.round((sorted[mid - 1] + sorted[mid]) / 2);
}

/** Pre-filled odometer: last reading plus the typical km between fill-ups, or just the last reading. */
export function suggestOdometer(input: {
  lastOdometerKm: number | null;
  points: StatsPoint[];
  date: string;
}): { km: number; kind: 'suggested' | 'last' } | null {
  const { lastOdometerKm, points, date } = input;
  if (lastOdometerKm === null) return null;
  const sorted = [...points].sort((a, b) => (a.date < b.date ? -1 : a.date > b.date ? 1 : 0));
  const newest = sorted[sorted.length - 1];
  if (newest && date < newest.date) return null;
  const readings = sorted.filter((p) => p.odometerKm != null);
  if (readings.length < 3) return { km: lastOdometerKm, kind: 'last' };
  const gaps = readings.slice(1).map((p, i) => p.odometerKm - readings[i].odometerKm);
  return { km: lastOdometerKm + median(gaps), kind: 'suggested' };
}
