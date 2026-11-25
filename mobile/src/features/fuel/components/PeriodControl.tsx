import { Pressable, View } from 'react-native';

import { MIN_TOUCH, Text, tokens, useTheme } from '@/shared/design';
import { useStrings } from '@/shared/i18n';

import type { FuelPeriod } from '../api/useFuelStats';

const PERIODS: FuelPeriod[] = ['3m', '6m', '12m', 'all'];
const SEGMENT_HEIGHT = 36;
const HIT_SLOP = (MIN_TOUCH - SEGMENT_HEIGHT) / 2;

/** The period as one segmented control: 3 mo, 6 mo, 12 mo, All. Segments are 36 tall; the hit area is MIN_TOUCH (48). */
export function PeriodControl({ value, onChange }: { value: FuelPeriod; onChange(period: FuelPeriod): void }) {
  const str = useStrings();
  const { colors } = useTheme();
  return (
    <View
      accessibilityRole="tablist"
      accessibilityLabel={str.fuelLog.stats.periods}
      style={{
        flexDirection: 'row',
        gap: tokens.space['space-1'],
        padding: tokens.space['space-1'],
        borderRadius: tokens.radius['radius-pill'],
        borderWidth: 1,
        borderColor: colors.line,
        backgroundColor: colors.surface,
      }}
    >
      {PERIODS.map((period) => {
        const active = period === value;
        return (
          <Pressable
            key={period}
            accessibilityRole="tab"
            accessibilityLabel={str.fuelLog.periods[period]}
            accessibilityState={{ selected: active }}
            hitSlop={{ top: HIT_SLOP, bottom: HIT_SLOP }}
            onPress={() => onChange(period)}
            style={{
              flex: 1,
              minHeight: SEGMENT_HEIGHT,
              alignItems: 'center',
              justifyContent: 'center',
              paddingHorizontal: tokens.space['space-1'],
              borderRadius: tokens.radius['radius-pill'],
              backgroundColor: active ? colors.brand : 'transparent',
            }}
          >
            <Text variant="label" color={active ? 'on-brand' : 'ink-muted'} style={{ textAlign: 'center' }}>
              {str.fuelLog.periods[period]}
            </Text>
          </Pressable>
        );
      })}
    </View>
  );
}
