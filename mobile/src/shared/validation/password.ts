import { z } from 'zod';

import { en } from '../i18n/en';

/** Sign-in takes any password the account already has; only an empty one is refused. */
export const existingPasswordSchema = z.string().min(1, en.validation.passwordRequired);

export const passwordSchema = z
  .string()
  .min(8, en.validation.passwordTooShort)
  .max(72, en.validation.passwordTooLong);
