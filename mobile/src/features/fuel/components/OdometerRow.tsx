import { Pressable, View } from 'react-native';

import { Field, Icon, MIN_TOUCH, Text, tokens, useTheme } from '@/shared/design';
import { useStrings } from '@/shared/i18n';

import { formatKm } from '../model/fuelDisplay';

const ROW_MIN_HEIGHT = 60;
/** The label column's width before the reading has to wrap under it. */
const LABEL_BASIS = 140;

type Props = {
  /** The reading in the form, as typed or accepted. */
  value: string;
  accepted: boolean;
  /** What the row offers until the user accepts or types: last reading plus the usual tank, or just the last reading. */
  suggestion: { km: number; kind: 'suggested' | 'last' } | null;
  /** The numeric field is open. */
  editing: boolean;
  onEdit(): void;
  onChangeText(raw: string): void;
  onBlur(): void;
  onAccept(km: number): void;
  error?: string;
  helper?: string;
};

/**
 * The odometer as a row. A suggestion shows greyed and marked; it counts only once tapped. Tapping the row itself opens
 * a numeric field for the real reading. With no reading at all the row is empty and says what it needs.
 */
export function OdometerRow({ value, accepted, suggestion, editing, onEdit, onChangeText, onBlur, onAccept, error, helper }: Props) {
  const str = useStrings();
  const f = str.fuelLog.form;
  const { colors } = useTheme();
  if (editing) {
    return (
      <View style={{ padding: tokens.space['space-4'] }}>
        <Field
          label={f.odometer}
          value={value}
          onChangeText={onChangeText}
          onBlur={onBlur}
          keyboardType="number-pad"
          maxLength={9}
          autoFocus
          error={error}
          helper={helper}
        />
      </View>
    );
  }

  const reading = value.trim();
  const shown = accepted && reading !== '' ? f.km(/^\d+$/.test(reading) ? formatKm(Number(reading)) : reading) : null;
  const offer = shown === null ? suggestion : null;
  const caption = shown !== null ? null : offer ? (offer.kind === 'suggested' ? f.suggested : f.lastReading) : f.odometerEmpty;
  return (
    <View>
      <View
        style={{
          minHeight: ROW_MIN_HEIGHT,
          flexDirection: 'row',
          flexWrap: 'wrap',
          alignItems: 'center',
          paddingHorizontal: tokens.space['space-4'],
          paddingVertical: tokens.space['space-1'],
          columnGap: tokens.space['space-3'],
        }}
      >
        <Pressable
          accessibilityRole="button"
          accessibilityLabel={f.odometerRow}
          accessibilityValue={shown !== null ? { text: shown } : undefined}
          accessibilityHint={caption ?? undefined}
          onPress={onEdit}
          // Wraps at large text: the reading moves under the label rather than squeezing it to nothing.
          style={{
            flexGrow: 1,
            flexShrink: 1,
            flexBasis: 180,
            minHeight: MIN_TOUCH,
            flexDirection: 'row',
            flexWrap: 'wrap',
            alignItems: 'center',
            columnGap: tokens.space['space-3'],
            rowGap: tokens.space['space-1'],
          }}
        >
          <Icon name="road" size={22} color="ink-muted" />
          <View testID="odometer-label" style={{ flexGrow: 1, flexShrink: 1, flexBasis: LABEL_BASIS }}>
            <Text variant="label">{f.odometerRow}</Text>
            {caption ? (
              <Text variant="caption" color="ink-muted">
                {caption}
              </Text>
            ) : null}
          </View>
          {shown !== null ? (
            <Text variant="title" style={{ flexShrink: 1 }}>
              {shown}
            </Text>
          ) : null}
        </Pressable>
        {offer ? (
          <Pressable
            accessibilityRole="button"
            accessibilityLabel={offer.kind === 'suggested' ? f.useSuggested(formatKm(offer.km)) : f.useLast(formatKm(offer.km))}
            onPress={() => onAccept(offer.km)}
            hitSlop={4}
            style={{
              minHeight: MIN_TOUCH,
              justifyContent: 'center',
              paddingHorizontal: tokens.space['space-3'],
              borderRadius: tokens.radius['radius-pill'],
              borderWidth: 1,
              borderStyle: 'dashed',
              borderColor: colors['line-strong'],
              marginLeft: 'auto',
              flexShrink: 1,
              maxWidth: '100%',
            }}
          >
            {/* Greyed until accepted. */}
            <Text variant="title" color="ink-muted">
              {f.km(formatKm(offer.km))}
            </Text>
          </Pressable>
        ) : null}
      </View>
      {error ? (
        <Text variant="caption" color="danger" accessibilityRole="alert" style={{ paddingHorizontal: tokens.space['space-4'], paddingBottom: tokens.space['space-2'] }}>
          {error}
        </Text>
      ) : null}
    </View>
  );
}
