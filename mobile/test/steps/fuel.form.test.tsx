import { onlineManager } from '@tanstack/react-query';
import { act, fireEvent, screen, waitFor } from 'expo-router/testing-library';
import { AccessibilityInfo } from 'react-native';

import { en } from '@/shared/i18n/en';

import type { FakeApi, VehicleResponse } from '../fake-api';
import { aFuelEntry, aFuelStats, aVehicle, SAMPLE_VIN } from '../fake-api';
import { openApp } from '../harness';
import { amountShown, closePad, enterAmount, fillLitres, pressPad, saveButton, typeOdometer } from './fuelFormHelpers';

const f = en.fuelLog.form;
const newUrl = `/vehicles/${SAMPLE_VIN}/fuel/new`;
// The fuel screen is where "back" lands; a stand-in keeps these tests about the form alone.
const routes = { 'vehicles/[vin]/fuel/index': () => null };

afterEach(() => onlineManager.setOnline(true));

function seedWith(car: Partial<VehicleResponse> = {}, extra?: (api: FakeApi) => void) {
  return (api: FakeApi) => {
    api.state.vehicles.push(aVehicle(car));
    extra?.(api);
  };
}

const open = (url: string, seed: (api: FakeApi) => void) => openApp(url, { seed, routes });
const type = async (label: string, value: string) => fireEvent.changeText(await screen.findByLabelText(label), value);
const openDetails = async () => fireEvent.press(await screen.findByRole('button', { name: f.details }));

test('a new fill-up opens with the pad on the amount paid', async () => {
  await open(newUrl, seedWith());
  expect(await screen.findByRole('button', { name: f.next.litres })).toBeTruthy();
  expect(screen.getByRole('button', { name: f.padDelete })).toBeTruthy();
  expect(screen.getByText(f.anyTwo)).toBeTruthy();
  // The pad replaces the system keyboard: the amounts are not text inputs.
  expect(screen.queryByLabelText(f.odometer)).toBeNull();
});

test('with fewer than three readings the last one is offered greyed, and tapping it accepts it', async () => {
  await open(newUrl, seedWith({}, (api) => (api.state.fuelStats[SAMPLE_VIN] = aFuelStats({ lastOdometerKm: 84210 }))));
  const offer = await screen.findByRole('button', { name: f.useLast('84 210') });
  expect(screen.getByText(f.lastReading)).toBeTruthy();
  await fireEvent.press(offer);
  expect(screen.queryByRole('button', { name: f.useLast('84 210') })).toBeNull();
  expect(screen.getByRole('button', { name: f.odometerRow }).props.accessibilityValue).toMatchObject({ text: '84 210 km' });
});

test('an accepted suggestion is taken back when the date moves before the newest fill-up', async () => {
  await open(
    newUrl,
    seedWith({}, (api) => {
      api.state.fuel[SAMPLE_VIN] = ['2026-08-01', '2026-09-01', '2026-10-01', '2026-11-01'].map((date, i) => aFuelEntry({ date, odometerKm: 120500 + i * 500 }));
    }),
  );
  await fillLitres('245.50', '38.20');
  await fireEvent.press(await screen.findByRole('button', { name: f.useSuggested('122 500') }));
  expect(saveButton()).toBeEnabled();
  await fireEvent.press(screen.getByRole('button', { name: f.dateChip(f.today) }));
  await fireEvent(screen.getByTestId('fuel-date-picker'), 'onChange', { type: 'set', nativeEvent: {} }, new Date(2026, 9, 15, 12));
  await waitFor(() => expect(screen.getByText(f.odometerEmpty)).toBeTruthy());
  expect(saveButton()).toBeDisabled();
});

test('the amounts are announced as they change: typed, filled by a chip, and worked out', async () => {
  const announce = jest.spyOn(AccessibilityInfo, 'announceForAccessibility').mockImplementation(() => undefined);
  try {
    await open(newUrl, seedWith({}, (api) => (api.state.fuel[SAMPLE_VIN] = [aFuelEntry({ date: '2026-11-01', total: 238, quantity: 37, unitPrice: 6.4324 })])));
    await enterAmount(f.youPaid, '2');
    expect(announce).toHaveBeenLastCalledWith(f.announce(f.youPaid, '2'));
    await fireEvent.press(screen.getByRole('button', { name: f.sameAsLast('238.00') }));
    expect(announce).toHaveBeenLastCalledWith(f.announce(f.youPaid, '238.00'));
    await fireEvent.press(screen.getByRole('button', { name: f.lastPrice('6.43', 'L') }));
    expect(announce).toHaveBeenCalledWith(f.announce(f.pricePerLitre, '6.432'));
    expect(announce).toHaveBeenLastCalledWith(f.announceWorkedOut(f.litres, '37.002'));
  } finally {
    announce.mockRestore();
  }
});

test('after a chip fills the amount, the first key starts it over', async () => {
  await open(newUrl, seedWith({}, (api) => (api.state.fuel[SAMPLE_VIN] = [aFuelEntry({ date: '2026-11-01', total: 238 })])));
  await fireEvent.press(await screen.findByRole('button', { name: f.sameAsLast('238.00') }));
  await pressPad('25');
  expect(amountShown('total', '25')).toBeTruthy();
});

test('a currency problem shows on the details row, not only inside the sheet', async () => {
  await open(newUrl, seedWith());
  await fillLitres('312', '38.2');
  await typeOdometer('84210');
  expect(saveButton()).toBeEnabled();
  await fireEvent.press(screen.getByRole('button', { name: f.details }));
  await type(f.currency, '');
  await fireEvent.press(screen.getByRole('button', { name: f.detailsDone }));
  expect(screen.getByText(f.detailsProblem(f.currency, f.required))).toBeTruthy();
  expect(saveButton()).toBeDisabled();
});

test('the pad deletes, takes one decimal point and stops at two decimals of money', async () => {
  await open(newUrl, seedWith());
  await enterAmount(f.youPaid, '312.459<');
  expect(amountShown('total', '312.4')).toBeTruthy();
  await pressPad('.55');
  expect(amountShown('total', '312.45')).toBeTruthy();
});

test('quantity and total show the worked-out price', async () => {
  await open(newUrl, seedWith());
  await fillLitres('312', '38.2');
  expect(amountShown('unitPrice', '8.17')).toBeTruthy();
  expect(amountShown('unitPrice', f.workedOut)).toBeTruthy();
});

test('Save waits for the amounts and the odometer', async () => {
  await open(newUrl, seedWith());
  await typeOdometer('84210');
  expect(saveButton()).toBeDisabled();
  await fillLitres('312', '38.2');
  expect(saveButton()).toBeEnabled();
  await enterAmount(f.litres, '<<<<0');
  await closePad();
  expect(saveButton()).toBeDisabled();
});

test('saving posts only quantity and total, then opens the saved sheet', async () => {
  const fake = await open(newUrl, seedWith());
  await typeOdometer('84210');
  await enterAmount(f.litres, '38.2');
  await fireEvent.press(screen.getByRole('button', { name: f.next.price }));
  await pressPad('8.17');
  await closePad();
  expect(amountShown('total', '312.09')).toBeTruthy();
  await fireEvent.press(saveButton());
  await waitFor(() => expect(fake.callsTo('addFuelEntry')).toHaveLength(1));
  const body = fake.callsTo('addFuelEntry')[0].body as Record<string, unknown>;
  expect(body).toMatchObject({ odometerKm: 84210, fuelType: 'DIESEL', quantity: 38.2, total: 312.09, currency: 'RON', fullTank: true });
  expect(body).not.toHaveProperty('unitPrice');
  expect(await screen.findByText(en.fuelLog.saved.title)).toBeTruthy();
  expect(screen.getByText(en.fuelLog.saved.noConsumption)).toBeTruthy();
});

test('the currency can be changed in the details sheet and is what gets sent', async () => {
  const fake = await open(newUrl, seedWith());
  await fillLitres('312', '38.2');
  await typeOdometer('84210');
  await openDetails();
  await type(f.currency, 'eur');
  await fireEvent.press(screen.getByRole('button', { name: f.detailsDone }));
  expect(screen.getByText('EUR')).toBeTruthy();
  await fireEvent.press(saveButton());
  await waitFor(() => expect(fake.callsTo('addFuelEntry')).toHaveLength(1));
  expect(fake.callsTo('addFuelEntry')[0].body).toMatchObject({ currency: 'EUR' });
});

test('station and note stop at the limits the server accepts', async () => {
  await open(newUrl, seedWith());
  await openDetails();
  expect(await screen.findByLabelText(f.station)).toHaveProp('maxLength', 60);
  expect(screen.getByLabelText(f.note)).toHaveProp('maxLength', 200);
});

test('a fill-up that closes a full-tank segment shows its consumption on the saved sheet', async () => {
  await open(newUrl, seedWith({}, (api) => (api.state.fuel[SAMPLE_VIN] = [aFuelEntry({ date: '2026-10-01', odometerKm: 10000 })])));
  await fillLitres('262.5', '35');
  await typeOdometer('10500');
  await fireEvent.press(saveButton());
  expect(await screen.findByText(en.fuelLog.saved.title)).toBeTruthy();
  expect(screen.getByTestId('saved-hero-value')).toHaveTextContent('7.0');
});

test('the tank gauge is full by default and a tap sets a partial fill-up', async () => {
  await open(newUrl, seedWith());
  const gauge = await screen.findByRole('switch', { name: f.fullTank });
  expect(gauge.props.accessibilityState).toMatchObject({ checked: true });
  expect(screen.getByText(f.tankCaption)).toBeTruthy();
  await fireEvent.press(gauge);
  expect(screen.getByText(f.tankPartial)).toBeTruthy();
  await fireEvent.press(screen.getByRole('switch', { name: f.fullTank }));
  expect(screen.getByRole('switch', { name: f.fullTank }).props.accessibilityState).toMatchObject({ checked: true });
});

test('a lower km is only a hint, and the server refusal shows on the km field and keeps the form', async () => {
  const fake = await open(
    newUrl,
    seedWith({}, (api) => {
      api.state.fuelStats[SAMPLE_VIN] = aFuelStats({ lastOdometerKm: 84210 });
      api.failNext('addFuelEntry', 422, 'odometer-inconsistent');
    }),
  );
  await fillLitres('312', '38.2');
  await typeOdometer('84000');
  expect(screen.getByText(f.belowLast('84 210'))).toBeTruthy();
  expect(saveButton()).toBeEnabled();
  await fireEvent.press(saveButton());
  expect(await screen.findByText(f.odometerInconsistent)).toBeTruthy();
  expect(fake.callsTo('addFuelEntry')).toHaveLength(1);
  expect(screen).toHavePathname(newUrl);
  expect(amountShown('quantity', '38.2')).toBeTruthy();
});

test('a hybrid switches units and Grade/Charging with the fuel type, keeping the typed numbers', async () => {
  await open(newUrl, seedWith({ fuel: 'HYBRID' }));
  await fillLitres('240', '30');
  await fireEvent.press(screen.getByRole('button', { name: f.switchFuel(en.fuelLog.type.PETROL) }));
  expect(screen.getByRole('button', { name: f.switchFuel(en.fuelLog.type.ELECTRIC) })).toBeTruthy();
  expect(screen.getByRole('button', { name: f.kwh })).toBeTruthy();
  expect(amountShown('quantity', '30')).toBeTruthy();
  expect(amountShown('unitPrice', '8.00')).toBeTruthy();
  await openDetails();
  expect(screen.getByText(en.fuelLog.charge.label)).toBeTruthy();
  expect(screen.queryByText(en.fuelLog.grade.label)).toBeNull();
});

test('an OTHER car must pick the fuel before saving', async () => {
  await open(newUrl, seedWith({ fuel: 'OTHER' }));
  await fillLitres('240', '30');
  await typeOdometer('1000');
  expect(saveButton()).toBeDisabled();
  await fireEvent.press(screen.getByRole('button', { name: f.chooseFuel }));
  expect(screen.getByRole('button', { name: f.switchFuel(en.fuelLog.type.PETROL) })).toBeTruthy();
  expect(saveButton()).toBeEnabled();
});

test('an electric car shows kWh and Charging, not Grade', async () => {
  await open(newUrl, seedWith({ fuel: 'ELECTRIC' }));
  expect(await screen.findByRole('button', { name: f.kwh })).toBeTruthy();
  expect(screen.getByRole('button', { name: f.pricePerKwh })).toBeTruthy();
  expect(screen.getByRole('button', { name: f.next.kwh })).toBeTruthy();
  expect(screen.queryByRole('button', { name: f.switchFuel(en.fuelLog.type.ELECTRIC) })).toBeNull();
  await openDetails();
  expect(screen.getByText(en.fuelLog.charge.label)).toBeTruthy();
  expect(screen.getByRole('button', { name: en.fuelLog.charge.DC_FAST })).toBeTruthy();
  expect(screen.queryByText(en.fuelLog.grade.label)).toBeNull();
});

test('a quantity above a sane tank asks once', async () => {
  const fake = await open(newUrl, seedWith({}, (api) => api.failNext('addFuelEntry', 422, 'odometer-inconsistent')));
  await fillLitres('1600', '201');
  await typeOdometer('84210');
  await fireEvent.press(saveButton());
  expect(await screen.findByText(f.largeTitle)).toBeTruthy();
  expect(fake.callsTo('addFuelEntry')).toHaveLength(0);
  await fireEvent.press(screen.getByRole('button', { name: f.largeConfirm }));
  await waitFor(() => expect(fake.callsTo('addFuelEntry')).toHaveLength(1));
  expect(await screen.findByText(f.odometerInconsistent)).toBeTruthy();
  await fireEvent.press(saveButton());
  await waitFor(() => expect(fake.callsTo('addFuelEntry')).toHaveLength(2));
  expect(screen.queryByText(f.largeTitle)).toBeNull();
});

test('the details are a closed row with a Today chip in the header; the row opens the sheet', async () => {
  await open(newUrl, seedWith());
  expect(await screen.findByRole('button', { name: f.details })).toBeTruthy();
  expect(screen.queryByLabelText(f.station)).toBeNull();
  expect(screen.queryByText(f.missed)).toBeNull();
  expect(screen.getByText(f.today)).toBeTruthy();
  await openDetails();
  expect(screen.getByLabelText(f.station)).toBeTruthy();
  expect(screen.getByLabelText(f.note)).toBeTruthy();
  expect(screen.getByLabelText(f.currency)).toBeTruthy();
  expect(screen.getByText(f.missed)).toBeTruthy();
});

test('the Today chip opens the date picker', async () => {
  await open(newUrl, seedWith());
  await fireEvent.press(await screen.findByRole('button', { name: f.dateChip(f.today) }));
  expect(screen.getByTestId('fuel-date-picker')).toBeTruthy();
});

test('station is carried over from the last entry', async () => {
  await open(newUrl, seedWith({}, (api) => (api.state.fuel[SAMPLE_VIN] = [aFuelEntry({ station: 'Petrom' })])));
  await openDetails();
  await waitFor(() => expect(screen.getByLabelText(f.station)).toHaveDisplayValue('Petrom'));
});

describe('edit', () => {
  const entry = aFuelEntry({ quantity: 40, total: 300, unitPrice: 7.5, odometerKm: 12000 });
  const editUrl = `/vehicles/${SAMPLE_VIN}/fuel/${entry.id}`;
  const seed = seedWith({}, (api) => (api.state.fuel[SAMPLE_VIN] = [{ ...entry }]));

  it('loads the entry and saves it with PUT', async () => {
    const fake = await open(editUrl, seed);
    expect(await screen.findByTestId('amount-total')).toBeTruthy();
    expect(screen.getByText(en.fuelLog.edit)).toBeTruthy();
    expect(amountShown('total', '300')).toBeTruthy();
    expect(amountShown('quantity', '40')).toBeTruthy();
    expect(amountShown('unitPrice', '7.50')).toBeTruthy();
    await enterAmount(f.youPaid, '<<<320');
    await closePad();
    await fireEvent.press(saveButton());
    await waitFor(() => expect(fake.callsTo('updateFuelEntry')).toHaveLength(1));
    expect(fake.callsTo('updateFuelEntry')[0].body).toMatchObject({ quantity: 40, total: 320, odometerKm: 12000 });
  });

  it('shows the Saved toast and goes back, with no saved sheet', async () => {
    await open(editUrl, seed);
    await enterAmount(f.youPaid, '<<<320');
    await closePad();
    await fireEvent.press(saveButton());
    expect(await screen.findByText(f.saved)).toBeTruthy();
    await waitFor(() => expect(screen).toHavePathname(`/vehicles/${SAMPLE_VIN}/fuel`));
    expect(screen.queryByText(en.fuelLog.saved.title)).toBeNull();
  });

  it('says the consumption in the toast when the edited fill-up has one', async () => {
    const earlier = aFuelEntry({ date: '2026-09-01', odometerKm: 10000, quantity: 38, total: 250 });
    const later = aFuelEntry({ date: '2026-10-01', odometerKm: 10500, quantity: 35, total: 262.5 });
    await open(`/vehicles/${SAMPLE_VIN}/fuel/${later.id}`, seedWith({}, (api) => (api.state.fuel[SAMPLE_VIN] = [earlier, { ...later }])));
    await screen.findByTestId('amount-total');
    await fireEvent.press(saveButton());
    expect(await screen.findByText(f.savedWithConsumption('7.0 L/100 km'))).toBeTruthy();
    expect(screen.queryByText(en.fuelLog.saved.title)).toBeNull();
  });

  it('asks before deleting', async () => {
    const fake = await open(editUrl, seed);
    await fireEvent.press(await screen.findByRole('button', { name: f.delete }));
    expect(await screen.findByText(f.deleteTitle)).toBeTruthy();
    expect(fake.callsTo('deleteFuelEntry')).toHaveLength(0);
    await fireEvent.press(screen.getByRole('button', { name: f.deleteKeep }));
    await waitFor(() => expect(screen.queryByText(f.deleteTitle)).toBeNull());
    expect(fake.callsTo('deleteFuelEntry')).toHaveLength(0);
    await fireEvent.press(screen.getByRole('button', { name: f.delete }));
    await fireEvent.press(await screen.findByRole('button', { name: f.deleteConfirm }));
    await waitFor(() => expect(fake.callsTo('deleteFuelEntry')).toHaveLength(1));
    await waitFor(() => expect(screen).toHavePathname(`/vehicles/${SAMPLE_VIN}/fuel`));
    expect(fake.state.fuel[SAMPLE_VIN]).toHaveLength(0);
  });

  it('says so when the entry is gone', async () => {
    await open(`/vehicles/${SAMPLE_VIN}/fuel/${globalThis.crypto.randomUUID()}`, seed);
    expect(await screen.findByText(f.notFound)).toBeTruthy();
  });
});

test('offline shows the banner and blocks Save', async () => {
  const fake = await open(newUrl, seedWith());
  await fillLitres('312', '38.2');
  await typeOdometer('84210');
  expect(saveButton()).toBeEnabled();
  await act(async () => onlineManager.setOnline(false));
  expect(screen.getByText(en.errors.offlineBanner)).toBeTruthy();
  expect(saveButton()).toBeDisabled();
  await fireEvent.press(saveButton());
  expect(fake.callsTo('addFuelEntry')).toHaveLength(0);
});
