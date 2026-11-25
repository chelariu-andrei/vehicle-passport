import { amountText, editAmount, editOdometer, nextAmount, padKey, parseDecimal, shownAmount, typeOnPad, toFuelEntryRequest, validateFuelForm, type FuelFormState } from './fuelForm';

const base: FuelFormState = {
  date: '2026-11-17',
  odometerKm: '84210',
  odometerAccepted: true,
  fuelType: 'PETROL',
  quantity: '',
  unitPrice: '',
  total: '',
  touched: [],
  fullTank: true,
  missedPrevious: false,
  grade: null,
  chargeType: null,
  station: '',
  note: '',
  currency: 'RON',
};

const ctx = { lastKm: 84000, isElectric: false };

describe('parseDecimal', () => {
  test.each([
    ['38.2', 38.2],
    ['38,2', 38.2],
    [' 38,2 ', 38.2],
    ['0', 0],
    ['312', 312],
  ])('%s parses to %s', (raw, expected) => expect(parseDecimal(raw)).toBe(expected));

  test.each(['', '38,', '.', ',', 'abc', '-5', '1.2.3', '1,2,3'])('%j is not a number', (raw) => {
    expect(parseDecimal(raw)).toBeNull();
  });
});

describe('editAmount (any two of three)', () => {
  test('quantity + total gives the unit price', () => {
    const s = editAmount(editAmount(base, 'quantity', '38.2'), 'total', '312');
    expect(s.unitPrice).toBe('8.168');
  });

  test('quantity + unit price gives the total', () => {
    const s = editAmount(editAmount(base, 'quantity', '38.2'), 'unitPrice', '8.17');
    expect(s.total).toBe('312.09');
  });

  test('unit price + total gives the quantity', () => {
    const s = editAmount(editAmount(base, 'unitPrice', '8.17'), 'total', '312');
    expect(s.quantity).toBe('38.188');
  });

  test('the last two edited win on a third edit', () => {
    let s = editAmount(base, 'quantity', '40');
    s = editAmount(s, 'total', '300');
    expect(s.unitPrice).toBe('7.5');
    s = editAmount(s, 'unitPrice', '8');
    expect(s.touched).toEqual(['total', 'unitPrice']);
    expect(s.quantity).toBe('37.5');
    expect(s.total).toBe('300');
  });

  test('editing the same field again keeps the other touched field', () => {
    let s = editAmount(base, 'quantity', '40');
    s = editAmount(s, 'total', '300');
    s = editAmount(s, 'total', '320');
    expect(s.touched).toEqual(['quantity', 'total']);
    expect(s.unitPrice).toBe('8');
  });

  test('a half-typed number leaves the computed field alone and never produces NaN', () => {
    let s = editAmount(base, 'quantity', '40');
    s = editAmount(s, 'total', '300');
    s = editAmount(s, 'quantity', '4,');
    expect(s.quantity).toBe('4,');
    expect(s.unitPrice).toBe('7.5');
    expect(JSON.stringify(s)).not.toContain('NaN');
  });

  test('a decimal comma is accepted', () => {
    const s = editAmount(editAmount(base, 'quantity', '38,2'), 'total', '312');
    expect(s.unitPrice).toBe('8.168');
  });

  test('a zero divisor leaves the third field empty instead of Infinity', () => {
    const s = editAmount(editAmount(base, 'quantity', '0'), 'total', '312');
    expect(s.unitPrice).toBe('');
  });
});

describe('validateFuelForm', () => {
  const filled = editAmount(editAmount(base, 'quantity', '38.2'), 'total', '312');

  test('a complete form has no errors', () => {
    expect(validateFuelForm(filled, ctx).errors).toEqual({});
  });

  test('required fields are reported', () => {
    const r = validateFuelForm({ ...base, odometerKm: '' }, ctx);
    expect(Object.keys(r.errors).sort()).toEqual(['odometerKm', 'quantity', 'total']);
  });

  test('quantity 0 is invalid', () => {
    expect(validateFuelForm(editAmount(filled, 'quantity', '0'), ctx).errors.quantity).toBeDefined();
  });

  test('a missing fuel type is an error', () => {
    expect(validateFuelForm({ ...filled, fuelType: null }, ctx).errors.fuelType).toBeDefined();
  });

  test('a suggested reading the user has not accepted is still required', () => {
    const r = validateFuelForm({ ...filled, odometerKm: '84210', odometerAccepted: false }, ctx);
    expect(r.errors.odometerKm).toBe('required');
  });

  test('km below the last reading is a hint, not an error', () => {
    const r = validateFuelForm({ ...filled, odometerKm: '83000' }, ctx);
    expect(r.errors.odometerKm).toBeUndefined();
    expect(r.hints.odometer).toBe('below-last');
  });

  test('large quantity asks for confirmation: 201 L yes, 200 L no', () => {
    expect(validateFuelForm(editAmount(filled, 'quantity', '201'), ctx).confirmLargeQuantity).toBe(true);
    expect(validateFuelForm(editAmount(filled, 'quantity', '200'), ctx).confirmLargeQuantity).toBe(false);
  });

  test('a currency must be three capital letters', () => {
    expect(validateFuelForm({ ...filled, currency: 'EUR' }, ctx).errors.currency).toBeUndefined();
    expect(validateFuelForm({ ...filled, currency: 'eu' }, ctx).errors.currency).toBe('invalid');
    expect(validateFuelForm({ ...filled, currency: '' }, ctx).errors.currency).toBe('required');
  });

  test('the kWh limit is 150', () => {
    const e = { lastKm: null, isElectric: true };
    expect(validateFuelForm(editAmount(filled, 'quantity', '151'), e).confirmLargeQuantity).toBe(true);
    expect(validateFuelForm(editAmount(filled, 'quantity', '150'), e).confirmLargeQuantity).toBe(false);
  });
});

describe('toFuelEntryRequest', () => {
  const filled = editAmount(editAmount(base, 'quantity', '38,2'), 'total', '312');

  test('sends quantity and total only, never the unit price', () => {
    const body = toFuelEntryRequest(filled);
    expect(body).toEqual({
      date: '2026-11-17',
      odometerKm: 84210,
      fuelType: 'PETROL',
      quantity: 38.2,
      total: 312,
      currency: 'RON',
      fullTank: true,
      missedPrevious: false,
    });
    expect(body).not.toHaveProperty('unitPrice');
  });

  test('amounts are rounded to what the server stores: 3 decimals of quantity, 2 of total', () => {
    const body = toFuelEntryRequest({ ...filled, quantity: '38.1234', total: '312.346' });
    expect(body.quantity).toBe(38.123);
    expect(body.total).toBe(312.35);
  });

  test('the chosen currency is sent', () => {
    expect(toFuelEntryRequest({ ...filled, currency: 'EUR' }).currency).toBe('EUR');
  });

  test('electric drops the grade and keeps the charge type', () => {
    const body = toFuelEntryRequest({ ...filled, fuelType: 'ELECTRIC', grade: 'PREMIUM', chargeType: 'DC_FAST' });
    expect(body.grade).toBeUndefined();
    expect(body.chargeType).toBe('DC_FAST');
  });

  test('liquid fuel drops the charge type and keeps the grade', () => {
    const body = toFuelEntryRequest({ ...filled, grade: 'PREMIUM', chargeType: 'HOME' });
    expect(body.chargeType).toBeUndefined();
    expect(body.grade).toBe('PREMIUM');
  });

  test('empty station and note are omitted, filled ones trimmed', () => {
    expect(toFuelEntryRequest({ ...filled, station: ' ', note: '' })).not.toHaveProperty('station');
    const body = toFuelEntryRequest({ ...filled, station: ' Petrom ', note: ' iarna ' });
    expect(body.station).toBe('Petrom');
    expect(body.note).toBe('iarna');
  });
});

describe('editOdometer', () => {
  test('typing a reading accepts it', () => {
    const s = editOdometer({ ...base, odometerKm: '', odometerAccepted: false }, '84300');
    expect(s.odometerKm).toBe('84300');
    expect(s.odometerAccepted).toBe(true);
    expect(validateFuelForm(editAmount(editAmount(s, 'quantity', '38.2'), 'total', '312'), ctx).errors).toEqual({});
  });
});

describe('padKey', () => {
  test.each([
    ['', '2', 2, '2'],
    ['24', '5', 2, '245'],
    ['245', '.', 2, '245.'],
    ['245.', '.', 2, '245.'],
    ['', '.', 2, '0.'],
    ['0', '7', 2, '7'],
    ['245.5', '0', 2, '245.50'],
    ['245.50', '1', 2, '245.50'],
    ['38.20', '1', 3, '38.201'],
    ['245.50', 'del', 2, '245.5'],
    ['', 'del', 2, ''],
    ['999999', '9', 2, '999999'],
  ] as const)('%j + %s (%i decimals) gives %j', (raw, key, decimals, expected) => {
    expect(padKey(raw, key, decimals)).toBe(expected);
  });
});

describe('nextAmount', () => {
  test('moves from the total to the quantity, then to the price', () => {
    const paid = editAmount(base, 'total', '245.50');
    expect(nextAmount(paid, 'total')).toBe('quantity');
    expect(nextAmount(paid, 'quantity')).toBe('unitPrice');
  });

  test('once two are typed the third is worked out, so there is nothing next', () => {
    const both = editAmount(editAmount(base, 'total', '245.50'), 'quantity', '38.20');
    expect(nextAmount(both, 'quantity')).toBeNull();
  });
});

describe('shownAmount', () => {
  test('a typed amount shows as typed, a worked-out one with two decimals', () => {
    const both = editAmount(editAmount(base, 'total', '245.50'), 'quantity', '38.20');
    expect(both.unitPrice).toBe('6.427');
    expect(shownAmount(both, 'unitPrice')).toBe('6.43');
    expect(shownAmount(both, 'total')).toBe('245.50');
    expect(shownAmount(base, 'total')).toBe('');
  });
});

describe('shownAmount decimals', () => {
  test('a worked-out quantity keeps its third decimal, and at least two', () => {
    const odd = editAmount(editAmount(base, 'total', '312'), 'unitPrice', '8.17');
    expect(odd.quantity).toBe('38.188');
    expect(shownAmount(odd, 'quantity')).toBe('38.188');
    const even = editAmount(editAmount(base, 'total', '250'), 'unitPrice', '6.25');
    expect(shownAmount(even, 'quantity')).toBe('40.00');
  });

  test('a worked-out total shows cents', () => {
    const s = editAmount(editAmount(base, 'quantity', '38.2'), 'unitPrice', '8.17');
    expect(shownAmount(s, 'total')).toBe('312.09');
  });
});

describe('amountText', () => {
  test('a remembered amount is filled with the decimals its field takes', () => {
    expect(amountText(238, 'total')).toBe('238.00');
    expect(amountText(6.4324, 'unitPrice')).toBe('6.432');
    expect(amountText(37.1234, 'quantity')).toBe('37.123');
  });
});

describe('typeOnPad', () => {
  test('appends to an amount the user typed', () => {
    const s = editAmount(base, 'total', '24');
    expect(typeOnPad(s, 'total', '5', false).total).toBe('245');
  });

  test('replaces an amount a chip filled, so the first key starts over', () => {
    const chip = editAmount(base, 'total', '238.00');
    expect(typeOnPad(chip, 'total', '5', false).total).toBe('238.00');
    expect(typeOnPad(chip, 'total', '5', true).total).toBe('5');
  });

  test('replaces a worked-out amount instead of appending to it', () => {
    const both = editAmount(editAmount(base, 'total', '245.50'), 'quantity', '38.20');
    const s = typeOnPad(both, 'unitPrice', '7', false);
    expect(s.unitPrice).toBe('7');
    expect(s.touched).toEqual(['quantity', 'unitPrice']);
  });
});
