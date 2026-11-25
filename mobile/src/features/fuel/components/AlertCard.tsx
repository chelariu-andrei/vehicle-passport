import { Pressable, View } from 'react-native';

import { Icon, Text, tokens, useTheme } from '@/shared/design';
import { useStrings } from '@/shared/i18n';

/** The server's consumption warning in plain words with both numbers. It has no dismiss: it goes when the next full tank is normal. */
export function AlertCard({ deltaPct, latest, baseline, onPress }: { deltaPct: number; latest: string; baseline: string; onPress(): void }) {
  const str = useStrings();
  const { colors } = useTheme();
  const title = str.fuelLog.stats.alertTitle(`${Math.round(deltaPct)} %`);
  const body = str.fuelLog.stats.alertBody(latest, baseline);
  return (
    <Pressable
      accessibilityRole="alert"
      accessibilityLabel={`${title}. ${body}`}
      onPress={onPress}
      style={{
        flexDirection: 'row',
        gap: tokens.space['space-3'],
        padding: tokens.space['space-4'],
        borderRadius: tokens.radius['radius-lg'],
        borderWidth: 1,
        borderColor: colors.warning,
        backgroundColor: colors['surface-raised'],
      }}
    >
      <Icon name="alert" size={24} color="warning" />
      <View style={{ flex: 1, gap: tokens.space['space-1'] }}>
        <Text variant="title">{title}</Text>
        <Text>{body}</Text>
      </View>
    </Pressable>
  );
}
