import type { components } from '@/shared/api/generated/schema';
import type { Lang, Locale } from '@/shared/i18n';
import { formatMonth } from '@/shared/i18n/format';

import type { EventResponse } from './timeline';

export type RovinietaDuration = components['schemas']['RovinietaDuration'];

const DAY_MS = 86_400_000;
const DAYS: Record<Exclude<RovinietaDuration, 'TWELVE_MONTHS'>, number> = {
  ONE_DAY: 1,
  SEVEN_DAYS: 7,
  THIRTY_DAYS: 30,
  NINETY_DAYS: 90,
};

function parse(iso: string): { y: number; m: number; d: number } {
  const [y, m, d] = iso.split('-').map(Number);
  return { y, m, d };
}

function format(ms: number): string {
  return new Date(ms).toISOString().slice(0, 10);
}

/** Whole days from `from` to `to` (both ISO dates); negative when `to` is earlier. */
export function daysBetween(from: string, to: string): number {
  const a = parse(from);
  const b = parse(to);
  return Math.round((Date.UTC(b.y, b.m - 1, b.d) - Date.UTC(a.y, a.m - 1, a.d)) / DAY_MS);
}

/** "12 Mar 2027" for an ISO date ("12 mar. 2027" in Romanian). */
export function formatDate(iso: string, locale: Locale): string {
  const { y, m, d } = parse(iso);
  const month = formatMonth(locale, m, 'short');
  return `${d} ${month} ${y}`;
}

/**
 * The last day a rovinieta is valid: an N-day one ends N-1 days after `from` (the first day counts); a 12-month one
 * ends the day before the same calendar day a year later (the last day of the month when that day does not exist).
 * The server computes the same value; this is the preview.
 */
export function rovinietaEnd(from: string, duration: RovinietaDuration): string {
  if (duration === 'TWELVE_MONTHS') return monthsEnd(from, 12);
  const { y, m, d } = parse(from);
  return format(Date.UTC(y, m - 1, d + DAYS[duration] - 1));
}

/** The last day of a period of `months` months from `from`: the day before the same calendar day `months` later (the last day of the month when that day does not exist). */
export function monthsEnd(from: string, months: number): string {
  const { y, m, d } = parse(from);
  const lastDayOfMonth = new Date(Date.UTC(y, m + months, 0)).getUTCDate();
  return format(Date.UTC(y, m - 1 + months, Math.min(d, lastDayOfMonth)) - DAY_MS);
}

/** The line under a validity event: how long it is good for. Null when the server has no verdict to show. */
export function validityMarker(e: EventResponse, today: string, { strings, locale }: Lang): { tone: 'ok' | 'warn' | 'danger'; text: string } | null {
  switch (e.validityStatus) {
    case 'VALID':
      return e.validUntil ? { tone: 'ok', text: strings.event.validity.validUntil(formatDate(e.validUntil, locale)) } : null;
    case 'EXPIRING':
      return e.validUntil ? { tone: 'warn', text: strings.event.validity.expiresIn(daysBetween(today, e.validUntil)) } : null;
    case 'EXPIRED':
      return { tone: 'danger', text: strings.event.validity.expired };
    default:
      return null;
  }
}
