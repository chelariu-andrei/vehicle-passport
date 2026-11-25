import type { Strings } from '../i18n';
import { ApiError } from './apiError';

/** User-facing text for any failure, in the language of `strings`. Branches on `code` only; `detail` is never shown. */
export function errorMessage(e: unknown, strings: Strings): string {
  const { errors } = strings;
  if (!(e instanceof ApiError)) return errors.network;
  if (e.code === null) return errors.generic;
  const message = (errors.codes as Record<string, string | undefined>)[e.code];
  if (message === undefined) {
    if (!errors.behaviourOnly.includes(e.code)) console.warn(`Unknown API error code: ${e.code}`);
    return errors.generic;
  }
  return message;
}
