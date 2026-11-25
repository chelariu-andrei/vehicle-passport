/* The shared screens' texts follow the app language, including when it changes while they are on screen. */
import { useEffect } from 'react';
import { act, render, screen } from '@testing-library/react-native';
import { SafeAreaProvider } from 'react-native-safe-area-context';

import { AppBar, ErrorState, EvidenceBadge, ThemeProvider } from '@/shared/design';
import { LocaleProvider, useLocale } from '@/shared/i18n';
import { en } from '@/shared/i18n/en';
import { ro } from '@/shared/i18n/ro';

const METRICS = { frame: { x: 0, y: 0, width: 390, height: 844 }, insets: { top: 0, left: 0, right: 0, bottom: 0 } };

const language = { set: (_: 'ro' | 'en') => {} };
function Probe() {
  const { setPreference } = useLocale();
  useEffect(() => {
    language.set = setPreference;
  }, [setPreference]);
  return null;
}

const renderShared = () =>
  render(
    <SafeAreaProvider initialMetrics={METRICS}>
      <ThemeProvider>
        <LocaleProvider>
          <Probe />
          <AppBar onBack={() => {}} title="x" />
          <ErrorState onRetry={() => {}} />
          <EvidenceBadge evidence="VERIFIED" />
        </LocaleProvider>
      </ThemeProvider>
    </SafeAreaProvider>,
  );

test('the shared primitives read Romanian when the language is Romanian', async () => {
  await renderShared();
  await act(async () => language.set('ro'));
  expect(screen.getByText(ro.common!.errorTitle!)).toBeTruthy();
  expect(screen.getByText(ro.common!.errorBody!)).toBeTruthy();
  expect(screen.getByText(ro.common!.retry!)).toBeTruthy();
  expect(screen.getByLabelText(ro.common!.back!)).toBeTruthy();
  expect(screen.getByText(ro.evidence!.VERIFIED!)).toBeTruthy();
});

test('switching the language with the screen open changes its text without a remount', async () => {
  await renderShared();
  await act(async () => language.set('en'));
  expect(screen.getByText(en.common.errorTitle)).toBeTruthy();
  await act(async () => language.set('ro'));
  expect(screen.queryByText(en.common.errorTitle)).toBeNull();
  expect(screen.getByText(ro.common!.errorTitle!)).toBeTruthy();
});
