import AsyncStorage from '@react-native-async-storage/async-storage';
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react-native';
import { AccessibilityInfo, Platform, Text as RNText } from 'react-native';
import { SafeAreaProvider } from 'react-native-safe-area-context';

import { en } from '@/shared/i18n/en';

import { tokens } from './tokens.generated';
import { BUTTON_HEIGHT } from './primitives/Button';
import { ActionBar, AppBar, AsyncList, Button, ConfirmSheet, EvidenceBadge, Field, FilterChip, SelectSheet, Ground, Screen, ThemeProvider, toast, ToastHost } from '.';

const METRICS = { frame: { x: 0, y: 0, width: 390, height: 844 }, insets: { top: 47, left: 0, right: 0, bottom: 34 } };

describe('EvidenceBadge', () => {
  it.each([
    ['ESTIMATED', 'Estimated'],
    ['USER_CONFIRMED', 'Confirmed'],
    ['DOCUMENTED', 'Documented'],
    ['VERIFIED', 'Verified'],
  ] as const)('%s reads as %s', async (level, word) => {
    await render(<EvidenceBadge evidence={level} />);
    expect(screen.getByText(word)).toBeTruthy();
    expect(screen.getByLabelText(`Evidence: ${word.toLowerCase()}`)).toBeTruthy();
  });
});

describe('Button', () => {
  it('is at least 48 tall', async () => {
    await render(<Button title="Save" onPress={jest.fn()} />);
    const style = screen.getByRole('button').props.style;
    expect([style].flat(Infinity).some((s) => s && s.minHeight >= 48)).toBe(true);
  });

  it('calls onPress', async () => {
    const onPress = jest.fn();
    await render(<Button title="Save" onPress={onPress} />);
    await fireEvent.press(screen.getByText('Save'));
    expect(onPress).toHaveBeenCalledTimes(1);
  });

  it('does not call onPress when disabled', async () => {
    const onPress = jest.fn();
    await render(<Button title="Save" onPress={onPress} disabled />);
    await fireEvent.press(screen.getByText('Save'));
    expect(onPress).not.toHaveBeenCalled();
  });

  it('does not call onPress while loading', async () => {
    const onPress = jest.fn();
    await render(<Button title="Save" onPress={onPress} loading />);
    await fireEvent.press(screen.getByRole('button'));
    expect(onPress).not.toHaveBeenCalled();
  });
});

describe('Button system', () => {
  const flat = (style: unknown) => Object.assign({}, ...[style].flat(Infinity).filter(Boolean));

  it.each(['primary', 'secondary', 'danger'] as const)('%s is a 52 pt pill with a 16 pt semibold label', async (kind) => {
    await render(<Button kind={kind} title="Go" onPress={jest.fn()} />);
    const style = flat(screen.getByRole('button').props.style);
    expect(BUTTON_HEIGHT).toBe(52);
    expect(style.minHeight).toBe(52);
    expect(style.borderRadius).toBe(tokens.radius['radius-pill']);
    const label = flat(screen.getByText('Go').props.style);
    expect(label.fontSize).toBe(16);
    expect(label.fontFamily).toBe('Figtree_600SemiBold');
  });

  it('quiet is 48 tall with a 15 pt brand label', async () => {
    await render(<Button kind="quiet" title="Later" onPress={jest.fn()} />);
    expect(flat(screen.getByRole('button').props.style).minHeight).toBe(48);
    const label = flat(screen.getByText('Later').props.style);
    expect(label.fontSize).toBe(15);
    expect(label.color).toBe(tokens.color.dark.brand);
  });

  it('quiet danger uses the danger colour', async () => {
    await render(<Button kind="quiet" danger title="Delete" onPress={jest.fn()} />);
    expect(flat(screen.getByText('Delete').props.style).color).toBe(tokens.color.dark.danger);
  });

  it('fill makes the button full width, and ActionBar fills by default', async () => {
    await render(<Button fill title="Wide" onPress={jest.fn()} />);
    expect(flat(screen.getByRole('button').props.style).alignSelf).toBe('stretch');
    await render(<ActionBar primary={{ title: 'Bar', onPress: jest.fn() }} />);
    expect(flat(screen.getByLabelText('Bar').props.style).alignSelf).toBe('stretch');
  });
});

describe('Field', () => {
  it('shows its label and error text', async () => {
    await render(<Field label="Mileage" value="" onChangeText={jest.fn()} error="Enter a number" />);
    expect(screen.getByLabelText('Mileage')).toBeTruthy();
    expect(screen.getByText('Enter a number')).toBeTruthy();
  });
});

describe('ConfirmSheet', () => {
  it('confirms and cancels', async () => {
    const onConfirm = jest.fn();
    const onCancel = jest.fn();
    await render(
      <ConfirmSheet visible title="Delete?" body="Cannot be undone" confirmLabel="Delete" dismissLabel="Keep it" danger onConfirm={onConfirm} onCancel={onCancel} />,
    );
    expect(screen.getByText('Cannot be undone')).toBeTruthy();
    await fireEvent.press(screen.getByText('Delete'));
    await fireEvent.press(screen.getByText('Keep it'));
    expect(onConfirm).toHaveBeenCalledTimes(1);
    expect(onCancel).toHaveBeenCalledTimes(1);
  });

  it('renders children between body and buttons', async () => {
    await render(
      <ConfirmSheet visible title="Verify?" body="Body" confirmLabel="Confirm" dismissLabel="Later" onConfirm={jest.fn()} onCancel={jest.fn()}>
        <RNText>row</RNText>
      </ConfirmSheet>,
    );
    expect(screen.getByText('row')).toBeTruthy();
    expect(within(screen.getAllByRole('button')[0]).getByText('Confirm')).toBeTruthy();
  });
});

describe('AsyncList', () => {
  const base = { keyExtractor: (i: string) => i, renderItem: ({ item }: { item: string }) => <RNText>{item}</RNText> };

  it('renders a skeleton while pending', async () => {
    const query = { isPending: true, isError: false, refetch: jest.fn() };
    await render(<AsyncList {...base} query={query} data={undefined} empty={<RNText>nothing</RNText>} />);
    expect(screen.getByLabelText('Loading')).toBeTruthy();
  });

  it('renders the empty node for an empty list', async () => {
    const query = { isPending: false, isError: false, refetch: jest.fn() };
    await render(<AsyncList {...base} query={query} data={[]} empty={<RNText>nothing</RNText>} />);
    expect(screen.getByText('nothing')).toBeTruthy();
  });

  it('renders items', async () => {
    const query = { isPending: false, isError: false, refetch: jest.fn() };
    await render(<AsyncList {...base} query={query} data={['a', 'b']} empty={<RNText>nothing</RNText>} />);
    expect(screen.getByText('a')).toBeTruthy();
    expect(screen.getByText('b')).toBeTruthy();
  });

  it('renders a retry that calls refetch on error', async () => {
    const refetch = jest.fn();
    const query = { isPending: false, isError: true, refetch };
    await render(<AsyncList {...base} query={query} data={undefined} empty={<RNText>nothing</RNText>} />);
    await fireEvent.press(screen.getByText('Try again'));
    expect(refetch).toHaveBeenCalledTimes(1);
  });
});

describe('toast', () => {
  it('shows the message and then clears it', async () => {
    jest.useFakeTimers();
    const announce = jest.spyOn(AccessibilityInfo, 'announceForAccessibility').mockImplementation(() => {});
    await render(
      <SafeAreaProvider
        initialMetrics={{ frame: { x: 0, y: 0, width: 390, height: 844 }, insets: { top: 0, left: 0, right: 0, bottom: 34 } }}
      >
        <ToastHost />
      </SafeAreaProvider>,
    );
    await act(async () => toast('Saved'));
    expect(screen.getByText('Saved')).toBeTruthy();
    expect(announce).toHaveBeenCalledWith('Saved');
    await act(async () => {
      jest.advanceTimersByTime(5000);
    });
    expect(screen.queryByText('Saved')).toBeNull();
    jest.useRealTimers();
  });
});

describe('AppBar', () => {
  it('shows Back only when it can go back', async () => {
    const onBack = jest.fn();
    const { unmount } = await render(<AppBar onBack={onBack} title="Garage" />);
    await fireEvent.press(screen.getByRole('button', { name: en.common.back }));
    expect(onBack).toHaveBeenCalledTimes(1);
    expect(screen.getByText('Garage')).toBeTruthy();
    await unmount();
    await render(<AppBar title="Garage" />);
    expect(screen.queryByRole('button', { name: en.common.back })).toBeNull();
  });
});

describe('ActionBar', () => {
  it('renders one primary and an optional quiet action', async () => {
    const primary = jest.fn();
    const quiet = jest.fn();
    await render(<ActionBar primary={{ title: 'Continue', onPress: primary }} quiet={{ title: 'Later', onPress: quiet }} />);
    expect(screen.getAllByRole('button')).toHaveLength(2);
    await fireEvent.press(screen.getByText('Continue'));
    await fireEvent.press(screen.getByText('Later'));
    expect(primary).toHaveBeenCalledTimes(1);
    expect(quiet).toHaveBeenCalledTimes(1);
  });

  it('renders only the primary action without a quiet one', async () => {
    await render(<ActionBar primary={{ title: 'Continue', onPress: jest.fn() }} />);
    expect(screen.getAllByRole('button')).toHaveLength(1);
  });

  it('quiet is not pressable while disabled', async () => {
    const quiet = jest.fn();
    await render(<ActionBar primary={{ title: 'Continue', onPress: jest.fn() }} quiet={{ title: 'Later', onPress: quiet, disabled: true }} />);
    const button = screen.getByRole('button', { name: 'Later' });
    expect(button.props.accessibilityState).toMatchObject({ disabled: true });
    await fireEvent.press(button);
    expect(quiet).not.toHaveBeenCalled();
  });

  it('primary is disabled while loading', async () => {
    const onPress = jest.fn();
    await render(<ActionBar primary={{ title: 'Continue', onPress, loading: true }} />);
    const button = screen.getByRole('button', { name: 'Continue' });
    expect(button.props.accessibilityState).toMatchObject({ busy: true, disabled: true });
    await fireEvent.press(button);
    expect(onPress).not.toHaveBeenCalled();
  });
});

describe('Screen', () => {
  it('renders its footer outside the scroll area', async () => {
    await render(
      <SafeAreaProvider initialMetrics={METRICS}>
        <Screen scroll header={<RNText>head</RNText>} footer={<RNText>foot</RNText>}>
          <RNText>body</RNText>
        </Screen>
      </SafeAreaProvider>,
    );
    const scroll = screen.getByTestId('screen-scroll');
    expect(within(scroll).getByText('body')).toBeTruthy();
    expect(within(scroll).queryByText('foot')).toBeNull();
    expect(within(scroll).queryByText('head')).toBeNull();
    expect(screen.getByText('foot')).toBeTruthy();
  });

  it('adds 24 bottom padding to the scroll content', async () => {
    await render(
      <SafeAreaProvider initialMetrics={METRICS}>
        <Screen scroll>
          <RNText>body</RNText>
        </Screen>
      </SafeAreaProvider>,
    );
    const style = Object.assign({}, ...[screen.getByTestId('screen-scroll').props.contentContainerStyle].flat(Infinity));
    expect(style.paddingBottom).toBe(24);
  });
});

describe('Ground', () => {
  beforeEach(() => AsyncStorage.clear());

  it('draws grain in the dark theme', async () => {
    await AsyncStorage.setItem('appearance', 'dark');
    await render(
      <ThemeProvider>
        <Ground>
          <RNText>x</RNText>
        </Ground>
      </ThemeProvider>,
    );
    await waitFor(() => expect(screen.getByTestId('ground-grain')).toBeTruthy());
  });

  it('draws no grain in the light theme', async () => {
    await AsyncStorage.setItem('appearance', 'light');
    await render(
      <ThemeProvider>
        <Ground>
          <RNText>x</RNText>
        </Ground>
      </ThemeProvider>,
    );
    await waitFor(() => expect(screen.queryByTestId('ground-grain')).toBeNull());
    await act(async () => {});
    expect(screen.queryByTestId('ground-grain')).toBeNull();
  });
});

describe('FilterChip', () => {
  it('shows badge and active state', async () => {
    const onPress = jest.fn();
    await render(<FilterChip label="Type" active badge="2" onPress={onPress} />);
    expect(screen.getByText('2')).toBeTruthy();
    const chip = screen.getByRole('button');
    expect(chip.props.accessibilityState.selected).toBe(true);
    await fireEvent.press(chip);
    expect(onPress).toHaveBeenCalledTimes(1);
  });

  it.each([
    ['ios', 4],
    ['android', 6],
  ] as const)('on %s the hit area grows the 36 pt chip by %s pt above and below', async (os, slop) => {
    const original = Platform.OS;
    Platform.OS = os;
    try {
      await render(<FilterChip label="Type" active={false} onPress={jest.fn()} />);
      expect(screen.getByRole('button').props.hitSlop).toEqual({ top: slop, bottom: slop });
    } finally {
      Platform.OS = original;
    }
  });
});

describe('SelectSheet', () => {
  const options = [
    { value: 'a', label: 'Alpha' },
    { value: 'b', label: 'Beta' },
  ];

  it('toggles multiple values', async () => {
    const onChange = jest.fn();
    await render(<SelectSheet visible title="Pick" options={options} selected={['a']} multiple onChange={onChange} onClose={jest.fn()} />);
    expect(screen.getByRole('checkbox', { name: 'Alpha' }).props.accessibilityState.checked).toBe(true);
    await fireEvent.press(screen.getByText('Beta'));
    expect(onChange).toHaveBeenLastCalledWith(['a', 'b']);
    await fireEvent.press(screen.getByText('Alpha'));
    expect(onChange).toHaveBeenLastCalledWith([]);
  });

  it('single mode replaces value', async () => {
    const onChange = jest.fn();
    await render(<SelectSheet visible title="Pick" options={options} selected={['a']} multiple={false} onChange={onChange} onClose={jest.fn()} />);
    await fireEvent.press(screen.getByText('Beta'));
    expect(onChange).toHaveBeenLastCalledWith(['b']);
  });
});
