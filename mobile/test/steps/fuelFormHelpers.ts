/* Drives the add-fuel form: the receipt amounts take the in-app number pad, the odometer row opens a numeric field. */
import { fireEvent, screen, within } from 'expo-router/testing-library';

import { en } from '@/shared/i18n/en';

const f = en.fuelLog.form;

/** Presses each character on the number pad; `.` is the decimal point, `<` deletes. */
export async function pressPad(keys: string) {
  for (const k of keys) {
    const name = k === '.' ? f.padDecimal : k === '<' ? f.padDelete : k;
    await fireEvent.press(screen.getByRole('button', { name }));
  }
}

/** Taps one of the receipt amounts (by its label) and types on the pad. */
export async function enterAmount(label: string, value: string) {
  await fireEvent.press(await screen.findByRole('button', { name: label }));
  await pressPad(value);
}

/** What the receipt shows for an amount. */
export const amountShown = (field: 'total' | 'quantity' | 'unitPrice', text: string) =>
  within(screen.getByTestId(`amount-${field}`)).queryByText(text);

export async function closePad() {
  await fireEvent.press(screen.getByRole('button', { name: f.padDone }));
}

/** Pays `total` for `quantity` litres: the pad opens on the total, Next moves to litres, Done closes it. */
export async function fillLitres(total: string, quantity: string) {
  await enterAmount(f.youPaid, total);
  await fireEvent.press(screen.getByRole('button', { name: f.next.litres }));
  await pressPad(quantity);
  await closePad();
}

/** Opens the odometer field (unless it is open) and types the reading. */
export async function typeOdometer(value: string) {
  if (!screen.queryByLabelText(f.odometer)) await fireEvent.press(await screen.findByRole('button', { name: f.odometerRow }));
  await fireEvent.changeText(await screen.findByLabelText(f.odometer), value);
}

export const saveButton = () => screen.getByRole('button', { name: f.save });
