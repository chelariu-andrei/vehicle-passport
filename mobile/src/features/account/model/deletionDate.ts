import type { Locale } from '@/shared/i18n';
import { formatDate } from '@/shared/i18n/format';

/** The day the account is deleted on, written in the person's language (day, month, year; their time zone). */
export function formatDeletionDate(locale: Locale, iso: string): string {
  return formatDate(locale, new Date(iso), { day: 'numeric', month: 'long', year: 'numeric' });
}
