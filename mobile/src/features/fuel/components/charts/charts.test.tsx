import { fireEvent, render, screen } from '@testing-library/react-native';

import { ThemeProvider } from '@/shared/design';

import { BarChart } from './BarChart';
import { LineChart } from './LineChart';

/** The text of an SVG text node: react-native-svg wraps the string in a span element. */
const textOf = (id: string) => {
  const kids = screen.getByTestId(id).props.children;
  const first = Array.isArray(kids) ? kids[0] : kids;
  return typeof first === 'string' ? first : first.props.children;
};
const wrap = (node: React.ReactElement) => render(<ThemeProvider>{node}</ThemeProvider>);
const points = (n: number) =>
  Array.from({ length: n }, (_, i) => ({ x: i * 86_400_000, y: 6 + i / 10, label: `p${i}`, flagged: i === n - 1 }));

describe('LineChart', () => {
  test.each([0, 1, 5])('renders with %i points and carries the summary label', async (n) => {
    await wrap(<LineChart series={points(n)} ariaSummary="Consumption, average 6.9" />);
    expect(screen.getByLabelText('Consumption, average 6.9')).toBeTruthy();
  });
});

describe('LineChart average', () => {
  const series = points(5).map((p) => ({ ...p, flagged: false }));
  test('draws a dashed average line labelled with the average, and labels the newest point', async () => {
    await wrap(<LineChart series={series} average={{ value: 6.2, label: 'avg 6.2' }} ariaSummary="Consumption, average 6.2" />);
    expect(screen.getByTestId('chart-average-line').props.strokeDasharray).toBeTruthy();
    expect(textOf('chart-average-label')).toBe('avg 6.2');
    expect(textOf('chart-latest-label')).toBe('6.4');
    expect(screen.getByLabelText('Consumption, average 6.2')).toBeTruthy();
  });
  test('without an average there is no dashed line', async () => {
    await wrap(<LineChart series={series} ariaSummary="Consumption" />);
    expect(screen.queryByTestId('chart-average-line')).toBeNull();
  });
  test('tapping a point reports its index', async () => {
    const onPointPress = jest.fn();
    await wrap(<LineChart series={series} ariaSummary="Consumption" onPointPress={onPointPress} />);
    await fireEvent.press(screen.getByTestId('chart-point-2'));
    expect(onPointPress).toHaveBeenCalledWith(2);
  });
});

describe('BarChart', () => {
  test.each([0, 1, 6])('renders with %i bars and carries the summary label', async (n) => {
    const bars = Array.from({ length: n }, (_, i) => ({ label: `${i}`, value: 100 + i, partial: i === n - 1 }));
    await wrap(<BarChart bars={bars} ariaSummary="Cost per month" />);
    expect(screen.getByLabelText('Cost per month')).toBeTruthy();
  });

  test('labels the unfinished month', async () => {
    const bars = [
      { label: '10', value: 655, partial: false },
      { label: '11', value: 512, partial: true },
    ];
    await wrap(<BarChart bars={bars} ariaSummary="Spent per month" />);
    expect(textOf('chart-bar-value')).toBe('512');
  });
});
