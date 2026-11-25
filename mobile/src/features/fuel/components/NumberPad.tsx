import { Pressable, View } from 'react-native';

import { Button, Icon, Text, tokens, useTheme } from '@/shared/design';
import { useStrings } from '@/shared/i18n';

import type { PadKey } from '../model/fuelForm';

const KEY_HEIGHT = 52;
const KEY_HEIGHT_COMPACT = 44;
const ROWS: PadKey[][] = [
  ['1', '2', '3'],
  ['4', '5', '6'],
  ['7', '8', '9'],
  ['.', '0', 'del'],
];

/**
 * The in-app pad for the three receipt amounts; it stands in for the system keyboard. Its primary button moves to the
 * next empty amount, or closes the pad. Keys are 52 pt, 44 pt on short windows; the primary stays 52 pt.
 */
export function NumberPad({ onKey, onNext, nextLabel, compact }: { onKey(k: PadKey): void; onNext(): void; nextLabel: string; compact: boolean }) {
  const str = useStrings();
  const f = str.fuelLog.form;
  const { colors } = useTheme();
  const height = compact ? KEY_HEIGHT_COMPACT : KEY_HEIGHT;
  return (
    <View
      style={{
        backgroundColor: colors.surface,
        borderTopWidth: 1,
        borderTopColor: colors.line,
        paddingHorizontal: tokens.space['space-2'],
        paddingTop: tokens.space['space-2'],
        gap: tokens.space['space-2'],
      }}
    >
      {ROWS.map((row) => (
        <View key={row.join('')} style={{ flexDirection: 'row', gap: tokens.space['space-2'] }}>
          {row.map((key) => (
            <Pressable
              key={key}
              accessibilityRole="button"
              accessibilityLabel={key === '.' ? f.padDecimal : key === 'del' ? f.padDelete : key}
              onPress={() => onKey(key)}
              style={({ pressed }) => ({
                flex: 1,
                minHeight: height,
                alignItems: 'center',
                justifyContent: 'center',
                borderRadius: tokens.radius['radius-md'],
                backgroundColor: colors['surface-raised'],
                opacity: pressed ? 0.7 : 1,
              })}
            >
              {key === 'del' ? <Icon name="back" size={24} /> : <Text variant="title-lg">{key}</Text>}
            </Pressable>
          ))}
        </View>
      ))}
      <View style={{ paddingHorizontal: tokens.space['space-2'] }}>
        <Button fill title={nextLabel} onPress={onNext} />
      </View>
    </View>
  );
}
