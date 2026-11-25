import { fireEvent, render, screen } from '@testing-library/react-native';

import { MIN_TOUCH, ThemeProvider } from '@/shared/design';
import { en } from '@/shared/i18n/en';

import { PeriodControl } from './PeriodControl';

const wrap = (node: React.ReactElement) => render(<ThemeProvider>{node}</ThemeProvider>);

describe('PeriodControl', () => {
  test('marks the current period and reports a tap', async () => {
    const onChange = jest.fn();
    await wrap(<PeriodControl value="6m" onChange={onChange} />);
    expect(screen.getByRole('tab', { name: en.fuelLog.periods['6m'] }).props.accessibilityState).toMatchObject({ selected: true });
    await fireEvent.press(screen.getByRole('tab', { name: en.fuelLog.periods.all }));
    expect(onChange).toHaveBeenCalledWith('all');
  });

  test('every segment has a hit area of at least 48', async () => {
    await wrap(<PeriodControl value="3m" onChange={jest.fn()} />);
    for (const period of ['3m', '6m', '12m', 'all'] as const) {
      const tab = screen.getByRole('tab', { name: en.fuelLog.periods[period] });
      const flat = Object.assign({}, ...[tab.props.style].flat(Infinity).filter(Boolean));
      const slop = tab.props.hitSlop as { top: number; bottom: number };
      expect(flat.minHeight + slop.top + slop.bottom).toBeGreaterThanOrEqual(MIN_TOUCH);
    }
  });
});
