import { useMemo } from 'react';

import { useLocale, type Locale } from './index';

export type LocaleTag = 'ro-RO' | 'en-GB';

/** The one place the app's language becomes an `Intl` locale tag. */
export const localeTag = (locale: Locale): LocaleTag => (locale === 'ro' ? 'ro-RO' : 'en-GB');

export function formatNumber(locale: Locale, value: number, options?: Intl.NumberFormatOptions): string {
  return new Intl.NumberFormat(localeTag(locale), options).format(value);
}

/** The amount with the currency shown as its code (`250,00 RON`). */
export function formatCurrency(locale: Locale, amount: number, currency: string): string {
  return new Intl.NumberFormat(localeTag(locale), { style: 'currency', currency, currencyDisplay: 'code' }).format(amount);
}

const DATE_ONLY = /^\d{4}-\d{2}-\d{2}$/;

/** A date-only string (`2026-03-10`) is formatted in UTC so it never moves to another day. */
export function formatDate(locale: Locale, value: string | Date, options: Intl.DateTimeFormatOptions): string {
  const date = typeof value === 'string' ? new Date(DATE_ONLY.test(value) ? `${value}T00:00:00Z` : value) : value;
  const timeZone = options.timeZone ?? (typeof value === 'string' && DATE_ONLY.test(value) ? 'UTC' : undefined);
  return new Intl.DateTimeFormat(localeTag(locale), { ...options, timeZone }).format(date);
}

/** The name of month 1-12. */
export function formatMonth(locale: Locale, month: number, style: 'short' | 'long'): string {
  return new Intl.DateTimeFormat(localeTag(locale), { month: style, timeZone: 'UTC' }).format(new Date(Date.UTC(2000, month - 1, 1)));
}

/**
 * `"<n> <form>"` in Romanian: `one` for 1, `few` for 0 and for 1-19 modulo 100, `other` otherwise.
 * Pass `other` with its "de " already in it (`'de alimentări'`).
 */
export function roCount(n: number, one: string, few: string, other: string): string {
  const rest = n % 100;
  const form = n === 1 ? one : n === 0 || (rest >= 1 && rest <= 19) ? few : other;
  return `${n} ${form}`;
}

/** The formatters bound to the current language. */
export function useFormat() {
  const { locale } = useLocale();
  return useMemo(
    () => ({
      number: (value: number, options?: Intl.NumberFormatOptions) => formatNumber(locale, value, options),
      currency: (amount: number, currency: string) => formatCurrency(locale, amount, currency),
      date: (value: string | Date, options: Intl.DateTimeFormatOptions) => formatDate(locale, value, options),
      month: (month: number, style: 'short' | 'long') => formatMonth(locale, month, style),
    }),
    [locale],
  );
}
