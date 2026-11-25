import { en } from '../en';
import { ro } from '../ro';

/** Top-level namespaces of `en` whose Romanian text is complete. Each migration task adds its own. */
export const COVERED_NAMESPACES: readonly string[] = [
  'tabs',
  'common',
  'auth',
  'account',
  'privacy',
  'signInMethods',
  'security',
  'appLock',
  'biometricOffer',
  'settings',
  'profile',
  'consent',
  'legal',
  'support',
  'deletion',
  'export',
  'acknowledgements',
  'validation',
  'errors',
  'evidence',
  'viewer',
  'look',
  'cars',
  'garage',
  'vehicleForm',
  'journey',
  'vehicle',
  'timeline',
  'claims',
  'fuel',
  'event',
  'fuelLog',
  'scans',
  'passport',
  'deadlines',
];

/** Dotted paths whose Romanian text may equal the English one (brand names, units, codes). */
const IDENTICAL_OK: readonly string[] = ['signInMethods.apple', 'signInMethods.google', 'settings.language.ro', 'settings.language.en', 'settings.units.EUR', 'look.body.HATCHBACK', 'look.body.SUV', 'look.body.COUPE', 'look.wheels.AERO', 'vehicleForm.vin', 'vehicleForm.model', 'timeline.cost', 'timeline.noDistance', 'fuel.ELECTRIC', 'event.type.ITP', 'event.coverageValue.RCA', 'event.coverageValue.CASCO', 'event.documents.removeMark', 'event.serviceName', 'event.cost', 'event.type.ACCIDENT', 'event.component.INTERIOR', 'event.check.cost', 'fuelLog.type.ELECTRIC', 'fuelLog.grade.STANDARD', 'fuelLog.grade.PREMIUM', 'fuelLog.form.kwh', 'fuelLog.stats.historyPeriod.all', 'scans.removeMark', 'scans.review.total', 'deadlines.kind.ITP', 'deadlines.kind.RCA', 'deadlines.kind.CASCO', 'deadlines.kind.ROVINIETA'];

type Tree = Record<string, unknown>;
const isTree = (value: unknown): value is Tree => typeof value === 'object' && value !== null && !Array.isArray(value);
const params = (text: string) => [...text.matchAll(/\{(\w+)\}/g)].map((m) => m[1]).sort();

function problems(source: unknown, target: unknown, path: string): string[] {
  if (target === undefined) return [`${path}: missing in ro`];
  if (isTree(source)) {
    if (!isTree(target)) return [`${path}: ro is not an object`];
    return Object.keys(source).flatMap((key) => problems(source[key], target[key], `${path}.${key}`));
  }
  if (typeof source === 'function') {
    if (typeof target !== 'function') return [`${path}: ro is not a function`];
    return source.length === target.length ? [] : [`${path}: ro takes ${target.length} arguments, en takes ${source.length}`];
  }
  if (Array.isArray(source)) {
    return Array.isArray(target) && target.length === source.length ? [] : [`${path}: ro array differs in length`];
  }
  if (typeof source === 'string') {
    if (typeof target !== 'string') return [`${path}: ro is not a string`];
    const found: string[] = [];
    if (params(source).join() !== params(target).join()) found.push(`${path}: {param} names differ`);
    if (source === target && !IDENTICAL_OK.includes(path)) found.push(`${path}: identical to English`);
    return found;
  }
  return [];
}

describe('Romanian coverage', () => {
  it.each(COVERED_NAMESPACES)('%s is translated key for key', (namespace) => {
    const source = (en as unknown as Tree)[namespace];
    const target = (ro as unknown as Tree)[namespace];
    expect(problems(source, target, namespace)).toEqual([]);
  });

  it('only lists namespaces that exist in en', () => {
    for (const namespace of COVERED_NAMESPACES) expect(namespace in en).toBe(true);
  });
});
