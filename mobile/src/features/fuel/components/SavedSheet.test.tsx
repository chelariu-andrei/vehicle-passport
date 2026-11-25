import { onlineManager, QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act, fireEvent, render, screen } from '@testing-library/react-native';

import { ThemeProvider } from '@/shared/design';
import { en } from '@/shared/i18n/en';

import { aFuelEntry } from '../../../../test/fake-api';
import { SavedSheet } from './SavedSheet';

const t = en.fuelLog.saved;

let client: QueryClient;
afterEach(() => {
  onlineManager.setOnline(true);
  client.clear();
});

const open = async (consumption: number | null) => {
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const done = jest.fn();
  await render(
    <QueryClientProvider client={client}>
      <ThemeProvider>
        <SavedSheet
          vin="WVWZZZ1JZXW000001"
          saved={aFuelEntry({ quantity: 38.2, total: 245.5, consumption, date: '2026-11-25' })}
          kmSince={626}
          today="2026-11-25"
          onDone={done}
          onHistory={jest.fn()}
        />
      </ThemeProvider>
    </QueryClientProvider>,
  );
  return done;
};

describe('SavedSheet offline', () => {
  test('a paused stats fetch falls back to the hero and totals, with no skeleton', async () => {
    await act(async () => onlineManager.setOnline(false));
    await open(6.1);
    expect(screen.getByTestId('saved-hero-value')).toHaveTextContent('6.1');
    expect(screen.getByText(/38\.20 L · 245\.50 RON · today/)).toBeTruthy();
    expect(screen.getByText(t.costPerKm)).toBeTruthy();
    expect(screen.queryByLabelText(en.common.loading)).toBeNull();
    expect(screen.queryByTestId('saved-bars')).toBeNull();
    expect(screen.queryByText(/than your average/)).toBeNull();
  });

  test('without consumption the totals and the note show, and Done is offered', async () => {
    await act(async () => onlineManager.setOnline(false));
    const done = await open(null);
    expect(screen.getByText(t.noConsumption)).toBeTruthy();
    await fireEvent.press(screen.getByRole('button', { name: t.done }));
    expect(done).toHaveBeenCalled();
  });
});
