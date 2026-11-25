import { useEffect, useState } from 'react';
import { AccessibilityInfo, Animated, Modal, Pressable, ScrollView, View } from 'react-native';

import { useSafeAreaInsets } from 'react-native-safe-area-context';

import type { components } from '@/shared/api/generated/schema';
import { Button, Icon, Skeleton, Text, tokens, useTheme } from '@/shared/design';
import { useLocale, type Locale, useStrings } from '@/shared/i18n';

import { useFuelStats } from '../api/useFuelStats';
import { consumptionDelta, lastConsumptions, oldestFirst } from '../model/fuelCard';
import { consumptionUnit, formatNumber } from '../model/fuelDisplay';
import { savedSentence } from '../model/savedSentence';

type FuelEntryResponse = components['schemas']['FuelEntryResponse'];

const BAR_MIN = 24;
const BAR_MAX = 60;

type Props = {
  vin: string;
  saved: FuelEntryResponse;
  /** Km driven since the previous fill-up; null when unknown (a first fill-up, or a backdated one). */
  kmSince: number | null;
  /** Local date, to say "today". */
  today: string;
  /** Done, or dismissing the sheet: back to where the flow started. */
  onDone(): void;
  onHistory(): void;
};

function useReduceMotion(): boolean {
  // Until the system answers, assume the careful setting.
  const [reduce, setReduce] = useState(true);
  useEffect(() => {
    let live = true;
    void AccessibilityInfo.isReduceMotionEnabled().then((value) => live && setReduce(value));
    const subscription = AccessibilityInfo.addEventListener('reduceMotionChanged', setReduce);
    return () => {
      live = false;
      subscription.remove();
    };
  }, []);
  return reduce;
}

/** Fades its children in when they mount, unless the system asks for less motion. */
function FadeIn({ children, still }: { children: React.ReactNode; still: boolean }) {
  const [opacity] = useState(() => new Animated.Value(still ? 1 : 0));
  useEffect(() => {
    if (still) {
      opacity.setValue(1);
      return;
    }
    Animated.timing(opacity, { toValue: 1, duration: 240, useNativeDriver: true }).start();
  }, [still, opacity]);
  return <Animated.View style={{ opacity, gap: tokens.space['space-3'] }}>{children}</Animated.View>;
}

function Bars({ values, unit, locale }: { values: number[]; unit: string; locale: Locale }) {
  const str = useStrings();
  const t = str.fuelLog.saved;
  const { colors } = useTheme();
  const max = Math.max(...values);
  const min = Math.min(...values);
  const label = values.map((v) => v.toFixed(1)).join(', ');
  return (
    <View
      testID="saved-bars"
      accessible
      accessibilityRole="image"
      accessibilityLabel={`${t.barsLabel(label)} ${unit}`}
      style={{ flexDirection: 'row', alignItems: 'flex-end', gap: tokens.space['space-2'], minHeight: 76 }}
    >
      {values.map((v, i) => {
        const latest = i === values.length - 1;
        const height = max === min ? 42 : BAR_MIN + ((v - min) / (max - min)) * (BAR_MAX - BAR_MIN);
        return (
          <View key={i} style={{ flex: 1, alignItems: 'center', gap: tokens.space['space-1'] }}>
            <View
              style={{
                alignSelf: 'stretch',
                height,
                borderRadius: tokens.radius['radius-sm'],
                backgroundColor: latest ? colors.brand : colors['on-brand-deep'],
                opacity: latest ? 1 : 0.14,
              }}
            />
            <Text variant="caption" color="on-brand-deep" style={{ fontWeight: latest ? '700' : '400', opacity: latest ? 1 : 0.8 }}>
              {formatNumber(v, 1, locale)}
            </Text>
          </View>
        );
      })}
    </View>
  );
}

function Fact({ label, value, unit }: { label: string; value: string; unit: string }) {
  const { colors } = useTheme();
  return (
    <View style={{ flex: 1, backgroundColor: colors['surface-raised'], borderRadius: tokens.radius['radius-md'], paddingVertical: tokens.space['space-3'], paddingHorizontal: tokens.space['space-4'] }}>
      <Text variant="caption" color="ink-muted">
        {label}
      </Text>
      <View style={{ flexDirection: 'row', flexWrap: 'wrap', alignItems: 'baseline', columnGap: tokens.space['space-1'] }}>
        <Text variant="title">{value}</Text>
        <Text variant="caption" color="ink-muted">
          {unit}
        </Text>
      </View>
    </View>
  );
}

/**
 * The "Fill-up saved" sheet (spec 4.10, board 7). It opens at once from the add response: the totals, the consumption and
 * the two facts are the response's own. The comparison, the six bars and the sentence come from the refetched 6-month
 * stats (skeleton until then, left out if the refetch fails), so nothing here ever shows a made-up `0.0`.
 */
export function SavedSheet({ vin, saved, kmSince, today, onDone, onHistory }: Props) {
  const str = useStrings();
  const t = str.fuelLog.saved;
  const { colors, scheme } = useTheme();
  const insets = useSafeAreaInsets();
  const { locale } = useLocale();
  const reduceMotion = useReduceMotion();
  const stats = useFuelStats(vin, '6m');

  const consumption = saved.consumption ?? null;
  const unit = consumptionUnit(saved.fuelType);
  const number = (n: number, digits: number) => formatNumber(n, digits, locale);
  const quantityUnit = saved.fuelType === 'ELECTRIC' ? 'kWh' : 'L';
  const totals = `${number(saved.quantity, 2)} ${quantityUnit} · ${number(saved.total, 2)} ${saved.currency} · ${saved.date === today ? t.today : saved.date}`;
  const costPerKm = kmSince !== null && kmSince > 0 ? saved.total / kmSince : null;

  // The stats after the save: only trusted once the refetch has finished. A failed or paused (offline) one is settled without stats: the hero and totals stay, the rest is left out.
  const loading = consumption !== null && stats.fetchStatus === 'fetching';
  const type = stats.isSuccess && !stats.isFetching ? (stats.data.byFuelType.find((x) => x.fuelType === saved.fuelType) ?? null) : null;
  const average = type?.avgConsumption ?? null;
  const values = type ? lastConsumptions(oldestFirst(type.points)) : [];
  // Gates the bars and the sentence (not the delta, which compares the response with the average): the newest value must be this fill-up, else the stats are a stale answer.
  const current = values.length > 0 && consumption !== null && Math.abs(values[values.length - 1] - consumption) < 0.05;
  const delta = consumption !== null && average !== null ? consumptionDelta(consumption, average) : null;
  const bars = current && values.length >= 2 ? values : null;
  const key = consumption !== null && current && average !== null ? savedSentence(values, average, type?.alert != null) : null;
  const sentence =
    key === 'lightest' ? t.sentence.lightest(values.slice(-6).length) : key === 'heavier' ? t.sentence.heavier : key === 'onAverage' ? t.sentence.onAverage : key === 'better' ? t.sentence.better : null;
  const showMore = delta !== null || bars !== null;

  return (
    <Modal visible transparent animationType="slide" onRequestClose={onDone}>
      <View style={{ flex: 1, justifyContent: 'flex-end', backgroundColor: colors.scrim }}>
        <Pressable accessibilityLabel={str.common.dismiss} style={{ flex: 1 }} onPress={onDone} />
        <View
          testID="saved-sheet"
          accessibilityViewIsModal
          style={{
            maxHeight: '92%',
            backgroundColor: colors.surface,
            borderTopLeftRadius: tokens.radius['radius-xl'],
            borderTopRightRadius: tokens.radius['radius-xl'],
            boxShadow: tokens.shadow[scheme]['shadow-lift'],
          }}
        >
          <ScrollView testID="saved-scroll" contentContainerStyle={{ padding: tokens.space['space-5'], paddingTop: tokens.space['space-3'], gap: tokens.space['space-5'] }}>
            <View accessibilityElementsHidden importantForAccessibility="no-hide-descendants" style={{ alignSelf: 'center', width: 40, height: 5, borderRadius: 3, backgroundColor: colors['line-strong'] }} />

            <View style={{ flexDirection: 'row', alignItems: 'center', gap: tokens.space['space-3'] }}>
              <View style={{ width: 44, height: 44, borderRadius: tokens.radius['radius-pill'], backgroundColor: colors.brand, alignItems: 'center', justifyContent: 'center' }}>
                <Icon name="check" size={22} color="on-brand" />
              </View>
              <View style={{ flex: 1 }}>
                <Text variant="title-lg" accessibilityRole="header">
                  {t.title}
                </Text>
                <Text color="ink-muted">{totals}</Text>
              </View>
            </View>

            {consumption === null ? (
              <Text variant="body-lg" color="ink-muted">
                {t.noConsumption}
              </Text>
            ) : (
              <>
                <View style={{ backgroundColor: colors['brand-deep'], borderRadius: tokens.radius['radius-lg'], padding: tokens.space['space-4'], gap: tokens.space['space-3'] }}>
                  <Text variant="label" color="on-brand-deep" style={{ opacity: 0.8 }}>
                    {t.thisTank}
                  </Text>
                  <View style={{ flexDirection: 'row', flexWrap: 'wrap', alignItems: 'baseline', columnGap: tokens.space['space-2'] }}>
                    <Text testID="saved-hero-value" variant="display-xl" color="on-brand-deep">
                      {number(consumption, 1)}
                    </Text>
                    <Text variant="label" color="on-brand-deep" style={{ opacity: 0.8 }}>
                      {unit}
                    </Text>
                  </View>
                  {loading ? (
                    <View accessible accessibilityLabel={str.common.loading} style={{ gap: tokens.space['space-3'] }}>
                      <Skeleton width={200} height={30} />
                      <Skeleton height={76} />
                    </View>
                  ) : showMore ? (
                    <FadeIn still={reduceMotion}>
                      {delta ? (
                        <View
                          style={{ alignSelf: 'flex-start', minHeight: 30, paddingHorizontal: tokens.space['space-3'], paddingVertical: tokens.space['space-1'], borderRadius: tokens.radius['radius-pill'], backgroundColor: colors.brand, justifyContent: 'center' }}
                        >
                          <Text variant="label" color="on-brand">
                            {delta.direction === 'less' ? t.lower(number(delta.amount, 1)) : t.higher(number(delta.amount, 1))}
                          </Text>
                        </View>
                      ) : null}
                      {bars ? <Bars values={bars} unit={unit} locale={locale} /> : null}
                    </FadeIn>
                  ) : null}
                </View>

                {costPerKm !== null && kmSince !== null ? (
                  <View style={{ flexDirection: 'row', gap: tokens.space['space-3'] }}>
                    <Fact label={t.costPerKm} value={number(costPerKm, 2)} unit={saved.currency} />
                    <Fact label={t.sinceLast} value={number(kmSince, 0)} unit="km" />
                  </View>
                ) : null}

                {sentence ? (
                  <FadeIn still={reduceMotion}>
                    <Text variant="body-lg" color="ink-muted">
                      {sentence}
                    </Text>
                  </FadeIn>
                ) : null}
              </>
            )}

          </ScrollView>
          <View
            testID="saved-footer"
            style={{
              gap: tokens.space['space-1'],
              paddingHorizontal: tokens.space['space-5'],
              paddingTop: tokens.space['space-3'],
              paddingBottom: Math.max(insets.bottom, tokens.space['space-4']),
            }}
          >
            <Button title={t.done} onPress={onDone} fill />
            <Button kind="quiet" title={t.history} onPress={onHistory} fill />
          </View>
        </View>
      </View>
    </Modal>
  );
}
