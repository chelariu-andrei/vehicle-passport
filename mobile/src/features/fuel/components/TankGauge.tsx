import { Pressable, View } from 'react-native';

import { Text, tokens, useTheme } from '@/shared/design';
import { useStrings } from '@/shared/i18n';

const SEGMENTS = 10;
/** A partial fill-up draws the gauge half way; the exact level is not recorded. */
const PARTIAL_LEVEL = 5;
const SEGMENT_HEIGHT = 22;

/**
 * "How full is it now?": an E-to-F gauge of ten segments, deep to bright green, full by default. A tap toggles between a
 * full tank and "Topped up partly"; for screen readers it is a switch labelled "Full tank".
 */
export function TankGauge({ full, onChange }: { full: boolean; onChange(full: boolean): void }) {
  const str = useStrings();
  const f = str.fuelLog.form;
  const { colors } = useTheme();
  const level = full ? SEGMENTS : PARTIAL_LEVEL;
  return (
    <Pressable
      accessibilityRole="switch"
      accessibilityLabel={f.fullTank}
      accessibilityState={{ checked: full }}
      accessibilityHint={f.tankCaption}
      onPress={() => onChange(!full)}
      style={{
        backgroundColor: colors.surface,
        borderWidth: 1,
        borderColor: colors.line,
        borderRadius: tokens.radius['radius-lg'],
        padding: tokens.space['space-4'],
        gap: tokens.space['space-3'],
      }}
    >
      <View style={{ flexDirection: 'row', flexWrap: 'wrap', alignItems: 'center', justifyContent: 'space-between', columnGap: tokens.space['space-2'] }}>
        <Text variant="label">{f.tankTitle}</Text>
        <Text variant="caption" color={full ? 'brand' : 'ink-muted'}>
          {full ? f.fullTank : f.tankPartial}
        </Text>
      </View>
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: tokens.space['space-2'] }}>
        <Text variant="label" color="ink-muted">
          {f.gaugeEmpty}
        </Text>
        <View style={{ flex: 1, flexDirection: 'row', gap: tokens.space['space-1'] }}>
          {Array.from({ length: SEGMENTS }, (_, i) => (
            <View
              key={i}
              style={{
                flex: 1,
                height: SEGMENT_HEIGHT,
                borderRadius: tokens.radius['radius-sm'] / 2,
                backgroundColor: i < level ? colors.brand : colors['surface-raised'],
                // Deep to bright: the brand green fades in along the gauge rather than adding colours.
                opacity: i < level ? 0.4 + (0.6 * (i + 1)) / SEGMENTS : 1,
              }}
            />
          ))}
        </View>
        <Text variant="label" color={full ? 'brand' : 'ink-muted'}>
          {f.gaugeFull}
        </Text>
      </View>
      <Text variant="caption" color="ink-muted">
        {f.tankCaption}
      </Text>
    </Pressable>
  );
}
