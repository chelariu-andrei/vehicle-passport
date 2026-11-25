import type { components } from '@/shared/api/generated/schema';

export type FuelEntryType = components['schemas']['FuelEntryType'];
export type FuelGrade = components['schemas']['FuelGrade'];
export type ChargeType = components['schemas']['ChargeType'];
export type FuelEntryRequest = components['schemas']['FuelEntryRequest'];

export type AmountField = 'quantity' | 'unitPrice' | 'total';

export type FuelFormState = {
  date: string;
  odometerKm: string;
  /** The reading was typed, or a suggestion was tapped to accept it. A suggestion alone never saves. */
  odometerAccepted: boolean;
  fuelType: FuelEntryType | null;
  quantity: string;
  unitPrice: string;
  total: string;
  /** The amount fields the user edited last, oldest first; at most two. The third one is computed. */
  touched: AmountField[];
  fullTank: boolean;
  missedPrevious: boolean;
  grade: FuelGrade | null;
  chargeType: ChargeType | null;
  station: string;
  note: string;
  currency: string;
};

export type FuelFormContext = { lastKm: number | null; isElectric: boolean };

export type FuelFormValidation = {
  /** Error codes by field: `required` or `invalid`. */
  errors: Partial<Record<keyof FuelFormState, 'required' | 'invalid'>>;
  hints: { odometer?: 'below-last' };
  /** True when the quantity is above a sane tank (200 L, or 150 kWh) and the user should confirm it once. */
  confirmLargeQuantity: boolean;
};

const DECIMAL = /^\d+(?:\.\d+)?$/;
const MAX_LITRES = 200;
const MAX_KWH = 150;

/** Accepts `.` and `,` as the separator. Empty, half-typed ("38,"), negative or non-numeric input is null. */
export function parseDecimal(raw: string): number | null {
  const text = raw.trim().replace(',', '.');
  if (!DECIMAL.test(text)) return null;
  const n = Number(text);
  return Number.isFinite(n) ? n : null;
}

const round = (n: number, digits: number) => Math.round(n * 10 ** digits) / 10 ** digits;

function show(n: number, digits: number): string {
  return Number.isFinite(n) ? String(round(n, digits)) : '';
}

/** Sets one amount field and recomputes the one the user did not touch last. */
export function editAmount(state: FuelFormState, field: AmountField, raw: string): FuelFormState {
  const touched = [...state.touched.filter((f) => f !== field), field].slice(-2) as AmountField[];
  const next: FuelFormState = { ...state, [field]: raw, touched };
  if (touched.length < 2) return next;

  const computed = (['quantity', 'unitPrice', 'total'] as const).find((f) => !touched.includes(f))!;
  const quantity = parseDecimal(next.quantity);
  const unitPrice = parseDecimal(next.unitPrice);
  const total = parseDecimal(next.total);
  if (computed === 'unitPrice' && quantity !== null && total !== null) {
    return { ...next, unitPrice: show(total / quantity, 3) };
  }
  if (computed === 'total' && quantity !== null && unitPrice !== null) {
    return { ...next, total: show(quantity * unitPrice, 2) };
  }
  if (computed === 'quantity' && unitPrice !== null && total !== null) {
    return { ...next, quantity: show(total / unitPrice, 3) };
  }
  return next;
}

/** The user typed a reading: it counts as accepted. */
export function editOdometer(state: FuelFormState, raw: string): FuelFormState {
  return { ...state, odometerKm: raw, odometerAccepted: true };
}

export type PadKey = '0' | '1' | '2' | '3' | '4' | '5' | '6' | '7' | '8' | '9' | '.' | 'del';

/** Decimals the pad lets each amount take: money in cents, quantity and price to what the server keeps. */
export const AMOUNT_DECIMALS: Record<AmountField, number> = { total: 2, quantity: 3, unitPrice: 3 };
const MAX_WHOLE_DIGITS = 6;

/** One key pressed on the number pad: one decimal point, no leading zeros, at most `decimals` after the point. */
export function padKey(raw: string, key: PadKey, decimals: number): string {
  if (key === 'del') return raw.slice(0, -1);
  const [whole, fraction] = raw.split('.');
  if (key === '.') return fraction !== undefined ? raw : `${raw === '' ? '0' : raw}.`;
  if (fraction !== undefined) return fraction.length >= decimals ? raw : raw + key;
  if (whole === '0') return key;
  return whole.length >= MAX_WHOLE_DIGITS ? raw : raw + key;
}

/** The amount worked out from the other two, if two are typed. */
export function computedAmount(state: FuelFormState): AmountField | undefined {
  return state.touched.length === 2 ? (['total', 'quantity', 'unitPrice'] as const).find((f) => !state.touched.includes(f)) : undefined;
}

/** Where the pad's Next goes after `current`: the next amount still empty and not worked out, or null when there is none. */
export function nextAmount(state: FuelFormState, current: AmountField): AmountField | null {
  const order: AmountField[] = ['total', 'quantity', 'unitPrice'];
  const computed = computedAmount(state);
  const start = order.indexOf(current);
  for (let i = 1; i < order.length; i++) {
    const field = order[(start + i) % order.length];
    if (field !== computed && state[field].trim() === '') return field;
  }
  return null;
}

/**
 * How many decimals a worked-out amount shows: money in cents, quantity to the litre's thousandth it is stored with,
 * and the price in cents as on the pump board (the board's "6.43"). Never fewer than two.
 */
const SHOWN_DECIMALS: Record<AmountField, number> = { total: 2, quantity: AMOUNT_DECIMALS.quantity, unitPrice: 2 };

/** An amount as the receipt shows it: typed ones as typed, the worked-out one rounded to what its field shows. */
export function shownAmount(state: FuelFormState, field: AmountField): string {
  const raw = state[field];
  if (raw === '' || computedAmount(state) !== field) return raw;
  const n = parseDecimal(raw);
  if (n === null) return raw;
  const text = n.toFixed(SHOWN_DECIMALS[field]);
  // Trailing zeros beyond the second decimal say nothing: 40.000 shows as 40.00.
  return text.replace(/(\.\d\d\d*?)0+$/, '$1');
}

/** A remembered amount (a shortcut chip) as the pad would have typed it: the decimals its field takes. */
export function amountText(n: number, field: AmountField): string {
  return n.toFixed(AMOUNT_DECIMALS[field]);
}

/**
 * One pad key into `field`. A worked-out or untouched amount, or one a chip just filled (`fresh`), is replaced by the
 * key rather than appended to.
 */
export function typeOnPad(state: FuelFormState, field: AmountField, key: PadKey, fresh: boolean): FuelFormState {
  const base = fresh || !state.touched.includes(field) ? '' : state[field];
  return editAmount(state, field, padKey(base, key, AMOUNT_DECIMALS[field]));
}

export function validateFuelForm(state: FuelFormState, ctx: FuelFormContext): FuelFormValidation {
  const errors: FuelFormValidation['errors'] = {};
  const hints: FuelFormValidation['hints'] = {};

  const km = /^\d+$/.test(state.odometerKm.trim()) ? Number(state.odometerKm.trim()) : null;
  if (state.odometerKm.trim() === '' || !state.odometerAccepted) errors.odometerKm = 'required';
  else if (km === null) errors.odometerKm = 'invalid';
  else if (ctx.lastKm !== null && km < ctx.lastKm) hints.odometer = 'below-last';

  const quantity = parseDecimal(state.quantity);
  if (state.quantity.trim() === '') errors.quantity = 'required';
  else if (quantity === null || quantity <= 0) errors.quantity = 'invalid';

  if (state.total.trim() === '') errors.total = 'required';
  else if (parseDecimal(state.total) === null) errors.total = 'invalid';

  if (state.currency.trim() === '') errors.currency = 'required';
  else if (!/^[A-Z]{3}$/.test(state.currency)) errors.currency = 'invalid';

  if (state.fuelType === null) errors.fuelType = 'required';

  const limit = ctx.isElectric ? MAX_KWH : MAX_LITRES;
  return { errors, hints, confirmLargeQuantity: quantity !== null && quantity > limit };
}

/** The request for a form that passed `validateFuelForm`. The unit price is derived and never sent. */
export function toFuelEntryRequest(state: FuelFormState): FuelEntryRequest {
  const electric = state.fuelType === 'ELECTRIC';
  const station = state.station.trim();
  const note = state.note.trim();
  return {
    date: state.date,
    odometerKm: Number(state.odometerKm.trim()),
    fuelType: state.fuelType!,
    // The server keeps 3 decimals of quantity and 2 of total, so that is what it is sent.
    quantity: round(parseDecimal(state.quantity)!, 3),
    total: round(parseDecimal(state.total)!, 2),
    currency: state.currency,
    fullTank: state.fullTank,
    missedPrevious: state.missedPrevious,
    ...(!electric && state.grade ? { grade: state.grade } : {}),
    ...(electric && state.chargeType ? { chargeType: state.chargeType } : {}),
    ...(station ? { station } : {}),
    ...(note ? { note } : {}),
  };
}
