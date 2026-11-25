import { render, screen } from '@testing-library/react-native';

import { ThemeProvider } from '@/shared/design';
import { en } from '@/shared/i18n/en';

import { OdometerRow } from './OdometerRow';

const f = en.fuelLog.form;
const flat = (style: unknown) => Object.assign({}, ...[style].flat(Infinity).filter(Boolean));
const noop = () => undefined;

const row = (props: Partial<React.ComponentProps<typeof OdometerRow>> = {}) =>
  render(
    <ThemeProvider>
      <OdometerRow
        value=""
        accepted={false}
        suggestion={null}
        editing={false}
        onEdit={noop}
        onChangeText={noop}
        onBlur={noop}
        onAccept={noop}
        {...props}
      />
    </ThemeProvider>,
  );

describe('OdometerRow', () => {
  test('at large text the reading wraps under the label instead of squeezing it away', async () => {
    await row({ value: '122500', accepted: true });
    const pressable = screen.getByRole('button', { name: f.odometerRow });
    expect(flat(pressable.props.style)).toMatchObject({ flexDirection: 'row', flexWrap: 'wrap' });
    const label = flat(screen.getByTestId('odometer-label').props.style);
    expect(label.flexBasis).toBeGreaterThanOrEqual(120);
    expect(label.flexGrow).toBe(1);
    expect(label.flex).toBeUndefined();
    const value = screen.getByText('122 500 km');
    expect(flat(value.props.style).flexShrink).toBe(1);
    expect(value.props.numberOfLines).toBeUndefined();
  });

  test('a suggestion says it is one, a last reading says so too', async () => {
    await row({ suggestion: { km: 122500, kind: 'suggested' } });
    expect(screen.getByRole('button', { name: f.useSuggested('122 500') })).toBeTruthy();
    screen.unmount();
    await row({ suggestion: { km: 84210, kind: 'last' } });
    expect(screen.getByRole('button', { name: f.useLast('84 210') })).toBeTruthy();
  });
});
