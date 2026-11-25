import { render, screen } from '@testing-library/react-native';

import { ThemeProvider } from '@/shared/design';
import { en } from '@/shared/i18n/en';

import { aFuelStats } from '../../../../test/fake-api';
import { FuelCard } from './FuelCard';

jest.mock('expo-router', () => ({ useRouter: () => ({ push: jest.fn() }) }));
const mockStats = jest.fn();
jest.mock('../api/useFuelStats', () => ({ useFuelStats: () => mockStats() }));
jest.mock('../api/useFuelEntries', () => ({ useFuelEntries: () => ({ isPending: false, data: [] }) }));

const data = aFuelStats({
  currency: 'RON',
  entryCount: 3,
  byFuelType: [
    {
      fuelType: 'DIESEL',
      unit: 'L',
      avgConsumption: 6.9,
      lastConsumption: 7.1,
      previousAvgConsumption: null,
      avgUnitPrice: 7.18,
      segmentCount: 2,
      points: [],
      alert: null,
      gradeComparison: [],
    },
  ],
});

const renderCard = () =>
  render(
    <ThemeProvider>
      <FuelCard vin="WVWZZZ1JZXW000001" vehicleFuel="DIESEL" />
    </ThemeProvider>,
  );

describe('FuelCard refetch failure', () => {
  test('a failed background refetch keeps the cached numbers', async () => {
    mockStats.mockReturnValue({ isPending: false, isError: true, data });
    await renderCard();
    expect(screen.getByText(/6\.9/)).toBeTruthy();
    expect(screen.queryByText(en.fuelLog.loadError)).toBeNull();
  });

  test('an error with nothing cached says the load failed', async () => {
    mockStats.mockReturnValue({ isPending: false, isError: true, data: undefined });
    await renderCard();
    expect(screen.getByText(en.fuelLog.loadError)).toBeTruthy();
  });
});
