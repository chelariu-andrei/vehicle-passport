import type { components } from '@/shared/api/generated/schema';

type GradeComparison = components['schemas']['FuelGradeComparison'];
type Grade = GradeComparison['grade'];
type EntryLike = { fuelType: string; grade?: Grade | null; unitPrice: number; currency: string };

/**
 * Cost per km of each grade, worked out from the loaded fill-ups' prices (the stats only carry consumption):
 * consumption per 100 km times the grade's average price per unit. A grade with no priced fill-up has none.
 */
export function gradeCosts(rows: GradeComparison[], entries: EntryLike[], fuelType: string): Partial<Record<Grade, number>> {
  const out: Partial<Record<Grade, number>> = {};
  for (const row of rows) {
    const prices = entries.filter((e) => e.fuelType === fuelType && e.grade === row.grade).map((e) => e.unitPrice);
    if (prices.length === 0) continue;
    const average = prices.reduce((a, b) => a + b, 0) / prices.length;
    out[row.grade] = (row.avgConsumption / 100) * average;
  }
  return out;
}

export type GradeConclusion =
  | { kind: 'same' }
  | { kind: 'sameCheaper'; grade: Grade }
  | { kind: 'less'; grade: Grade; much: boolean }
  | { kind: 'lessCheaper'; grade: Grade; much: boolean }
  | { kind: 'lessDearer'; grade: Grade; much: boolean };

const SAME_FUEL = 0.05;
const MUCH = 0.1;
const SAME_COST = 0.005;

/** One line comparing the two grades on fuel and, when the prices are known, on cost per km. Null with fewer than two grades. */
export function gradeConclusion(rows: GradeComparison[], costs: Partial<Record<Grade, number>>): GradeConclusion | null {
  const standard = rows.find((r) => r.grade === 'STANDARD');
  const premium = rows.find((r) => r.grade === 'PREMIUM');
  if (!standard || !premium) return null;
  const known = costs.STANDARD !== undefined && costs.PREMIUM !== undefined;
  const cheaper: Grade | null = known && Math.abs(costs.STANDARD! - costs.PREMIUM!) >= SAME_COST ? (costs.STANDARD! < costs.PREMIUM! ? 'STANDARD' : 'PREMIUM') : null;
  const gap = standard.avgConsumption - premium.avgConsumption;
  if (Math.abs(gap) < SAME_FUEL) return cheaper ? { kind: 'sameCheaper', grade: cheaper } : { kind: 'same' };
  const lower: Grade = gap > 0 ? 'PREMIUM' : 'STANDARD';
  const higher = gap > 0 ? standard : premium;
  const much = Math.abs(gap) / higher.avgConsumption >= MUCH;
  if (!known) return { kind: 'less', grade: lower, much };
  return cheaper === lower || cheaper === null ? { kind: 'lessCheaper', grade: lower, much } : { kind: 'lessDearer', grade: lower, much };
}
