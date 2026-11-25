import { formatCurrency, formatNumber as formatLocaleNumber } from '@/shared/i18n/format';
import type { Locale } from '@/shared/i18n';

import type { FuelEntryType } from './fuelForm';

export type QuantityUnit = 'L' | 'kWh';

export const unitOf = (type: FuelEntryType): QuantityUnit => (type === 'ELECTRIC' ? 'kWh' : 'L');

export const consumptionUnit = (type: FuelEntryType): `${QuantityUnit}/100 km` => `${unitOf(type)}/100 km`;

/** A plain number with a fixed count of decimals, in the locale's separators. */
export function formatNumber(value: number, digits: number, locale: Locale): string {
  return formatLocaleNumber(locale, value, { minimumFractionDigits: digits, maximumFractionDigits: digits });
}

export function formatQuantity(quantity: number, unit: QuantityUnit, locale: Locale): string {
  const n = formatLocaleNumber(locale, quantity, { maximumFractionDigits: 2 });
  return `${n} ${unit}`;
}

/** One decimal and the unit, or a dash when there is no value yet. */
export function formatConsumption(value: number | null, type: FuelEntryType, locale: Locale): string {
  if (value === null) return '–';
  const n = formatLocaleNumber(locale, value, { minimumFractionDigits: 1, maximumFractionDigits: 1 });
  return `${n} ${consumptionUnit(type)}`;
}

export function formatMoney(amount: number, currency: string, locale: Locale): string {
  return formatCurrency(locale, amount, currency);
}

/** `84210` as `84 210`. */
export function formatKm(km: number): string {
  return String(km).replace(/\B(?=(\d{3})+(?!\d))/g, ' ');
}

/** A price per unit, such as `0.52 RON/km` or `7.18 RON/L`, or a dash when there is no value yet. */
export function formatRate(value: number | null, currency: string, per: string, locale: Locale): string {
  if (value === null) return '–';
  const n = formatLocaleNumber(locale, value, { minimumFractionDigits: 2, maximumFractionDigits: 2 });
  return `${n} ${currency}/${per}`;
}
