import { useRouter } from 'expo-router';
import { Pressable, View } from 'react-native';

import { BUTTON_HEIGHT, Icon, Text, tokens, useTheme, type ColorName } from '@/shared/design';
import { useStrings, type Strings } from '@/shared/i18n';

import { useDeadlines, type DeadlineItem } from '../api/useDeadlines';
import { DOCUMENT_CONFIG } from '../model/documentRegistry';
import { mostUrgent } from '../model/mostUrgent';

/** The row's value: the most urgent document in words and its colour, or all clear. */
export function urgentLine(items: DeadlineItem[], strings: Strings): { text: string; tone: ColorName } {
  const item = mostUrgent(items);
  if (!item) return { text: strings.deadlines.row.allClear, tone: 'ink-muted' };
  const label = DOCUMENT_CONFIG[item.kind].label(strings);
  const s = strings.deadlines.row;
  if (item.status === 'EXPIRED' || (item.daysLeft !== null && item.daysLeft < 0)) return { text: s.expired(label), tone: 'danger' };
  if (item.daysLeft === 0) return { text: s.today(label), tone: 'warning' };
  if (item.daysLeft === null) return { text: `${label} · ${strings.deadlines.status.EXPIRING}`, tone: 'warning' };
  return { text: s.inDays(label, item.daysLeft), tone: 'warning' };
}

/**
 * The Car screen's way into Document status, naming the most urgent document. While the status loads or fails it shows
 * no value, never a guess. The value wraps under the label at large text sizes rather than being cut.
 */
export function DeadlinesRow({ vin }: { vin: string }) {
  const router = useRouter();
  const strings = useStrings();
  const { colors } = useTheme();
  const { data } = useDeadlines(vin);
  const line = data ? urgentLine(data.items, strings) : null;
  return (
    <Pressable
      testID="deadlines-row"
      accessibilityRole="button"
      accessibilityLabel={strings.deadlines.row.label}
      accessibilityValue={line ? { text: line.text } : undefined}
      onPress={() => router.push(`/vehicles/${vin}/deadlines`)}
      style={({ pressed }) => ({
        minHeight: BUTTON_HEIGHT,
        flexDirection: 'row',
        alignItems: 'center',
        gap: tokens.space['space-3'],
        paddingHorizontal: tokens.space['space-4'],
        paddingVertical: tokens.space['space-2'],
        backgroundColor: pressed ? colors['surface-raised'] : 'transparent',
      })}
    >
      <Icon name="clock" size={22} color={line && line.tone !== 'ink-muted' ? line.tone : 'ink-muted'} />
      <View style={{ flex: 1, flexDirection: 'row', flexWrap: 'wrap', alignItems: 'center', columnGap: tokens.space['space-3'] }}>
        <Text style={{ flexGrow: 1 }}>{strings.deadlines.row.label}</Text>
        {line ? (
          <Text variant="label" color={line.tone}>
            {line.text}
          </Text>
        ) : null}
      </View>
      <Icon name="chevron" size={18} color="ink-muted" />
    </Pressable>
  );
}
