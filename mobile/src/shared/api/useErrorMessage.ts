import { useCallback } from 'react';

import { useStrings } from '../i18n';
import { errorMessage } from './errorMessage';

/** `errorMessage` in the current language. */
export function useErrorMessage(): (e: unknown) => string {
  const strings = useStrings();
  return useCallback((e) => errorMessage(e, strings), [strings]);
}
