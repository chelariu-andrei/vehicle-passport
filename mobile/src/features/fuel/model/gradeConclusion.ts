import type { components } from '@/shared/api/generated/schema';

type GradeComparison = components['schemas']['FuelGradeComparison'];
type Grade = GradeComparison['grade'];

export type GradeConclusion = { kind: 'same' } | { kind: 'less'; grade: Grade; much: boolean };

const SAME_FUEL = 0.05;
const MUCH = 0.1;

/** One line comparing the two grades on the server's average consumption. Null with fewer than two grades. */
export function gradeConclusion(rows: GradeComparison[]): GradeConclusion | null {
  const standard = rows.find((r) => r.grade === 'STANDARD');
  const premium = rows.find((r) => r.grade === 'PREMIUM');
  if (!standard || !premium) return null;
  const gap = standard.avgConsumption - premium.avgConsumption;
  if (Math.abs(gap) < SAME_FUEL) return { kind: 'same' };
  const lower: Grade = gap > 0 ? 'PREMIUM' : 'STANDARD';
  const higher = gap > 0 ? standard : premium;
  return { kind: 'less', grade: lower, much: Math.abs(gap) / higher.avgConsumption >= MUCH };
}
