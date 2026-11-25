import { useState, type ReactNode } from 'react';
import { Pressable, View } from 'react-native';

import { Icon, Text, tokens, useTheme } from '@/shared/design';
import { useStrings } from '@/shared/i18n';

import type { AmountField } from '../model/fuelForm';

/** The amount on the receipt: the board's 52 pt, and 40 pt on short windows (spec 4.12). */
const AMOUNT = { fontSize: 52, lineHeight: 58 };
const AMOUNT_COMPACT = { fontSize: 40, lineHeight: 46 };
const NOTCH = 12;
const NOTCH_STEP = 18;
const DASH = 8;

type Props = {
  /** Each amount as the receipt shows it. */
  shown: Record<AmountField, string>;
  computed: AmountField | undefined;
  /** The amount the pad is typing into. */
  active: AmountField | null;
  currency: string;
  isElectric: boolean;
  /** The fuel's name, or null while an OTHER car has none chosen. */
  fuelName: string | null;
  /** Tapping the fuel switches it; only for cars with more than one. */
  onSwitchFuel?: () => void;
  onPick(field: AmountField): void;
  compact: boolean;
};

/** A faint layer in the card's ink: tiles and lines on `brand-deep` without adding colours. */
function Veil({ opacity, radius, dashed = false, fill = false }: { opacity: number; radius: number; dashed?: boolean; fill?: boolean }) {
  const { colors } = useTheme();
  return (
    <View
      pointerEvents="none"
      style={{
        position: 'absolute',
        top: 0,
        left: 0,
        right: 0,
        bottom: 0,
        borderRadius: radius,
        opacity,
        ...(fill
          ? { backgroundColor: colors['on-brand-deep'] }
          : {
              borderWidth: 1,
              borderStyle: dashed ? 'dashed' : 'solid',
              borderColor: colors['on-brand-deep'],
            }),
      }}
    />
  );
}

function Caret() {
  const { colors } = useTheme();
  return (
    <View
      style={{
        width: 3,
        alignSelf: 'stretch',
        marginVertical: tokens.space['space-1'],
        borderRadius: 2,
        backgroundColor: colors.brand,
      }}
    />
  );
}

function Tile({
  field,
  label,
  value,
  unit,
  computed,
  active,
  onPick,
}: {
  field: AmountField;
  label: string;
  value: string;
  unit?: string;
  computed: boolean;
  active: boolean;
  onPick(field: AmountField): void;
}) {
  const str = useStrings();
  const f = str.fuelLog.form;
  const empty = value === '';
  return (
    <Pressable
      testID={`amount-${field}`}
      accessibilityRole="button"
      accessibilityLabel={label}
      accessibilityValue={{
        text: empty ? '' : `${value}${unit ? ` ${unit}` : ''}${computed ? `, ${f.workedOut}` : ''}`,
      }}
      accessibilityState={{ selected: active }}
      accessibilityLiveRegion="polite"
      onPress={() => onPick(field)}
      style={{
        flexGrow: 1,
        flexBasis: 140,
        minHeight: 64,
        paddingHorizontal: tokens.space['space-3'],
        paddingVertical: tokens.space['space-2'],
        borderRadius: tokens.radius['radius-md'],
        gap: 2,
      }}
    >
      {computed ? null : <Veil fill opacity={0.07} radius={tokens.radius['radius-md']} />}
      <Veil opacity={computed ? 0.3 : active ? 0.6 : 0.12} radius={tokens.radius['radius-md']} dashed={computed} />
      <Text variant="caption" color="on-brand-deep" style={{ opacity: 0.75 }}>
        {label}
      </Text>
      <View
        style={{
          flexDirection: 'row',
          flexWrap: 'wrap',
          alignItems: 'baseline',
          columnGap: tokens.space['space-1'],
        }}
      >
        <Text variant="title-lg" color="on-brand-deep" style={{ opacity: empty ? 0.5 : 1 }}>
          {empty ? '0.00' : value}
        </Text>
        {unit ? (
          <Text variant="body" color="on-brand-deep" style={{ opacity: 0.75 }}>
            {unit}
          </Text>
        ) : null}
        {active ? <Caret /> : null}
      </View>
      {computed && !empty ? (
        <View
          style={{
            flexDirection: 'row',
            alignItems: 'center',
            gap: tokens.space['space-1'],
          }}
        >
          <Icon name="check" size={12} color="on-brand-deep" />
          <Text variant="caption" color="on-brand-deep">
            {f.workedOut}
          </Text>
        </View>
      ) : null}
    </Pressable>
  );
}

/** The receipt's bottom edge: a row of semicircle cut-outs in the ground colour. */
function Notches() {
  const { colors } = useTheme();
  const [width, setWidth] = useState(0);
  const count = Math.floor(width / NOTCH_STEP);
  return (
    <View
      pointerEvents="none"
      onLayout={(e) => setWidth(e.nativeEvent.layout.width)}
      style={{
        position: 'absolute',
        left: 0,
        right: 0,
        bottom: -NOTCH / 2,
        height: NOTCH,
        flexDirection: 'row',
        justifyContent: 'space-evenly',
        overflow: 'hidden',
      }}
    >
      {Array.from({ length: count }, (_, i) => (
        <View
          key={i}
          style={{
            width: NOTCH,
            height: NOTCH,
            borderRadius: NOTCH / 2,
            backgroundColor: colors.bg,
          }}
        />
      ))}
    </View>
  );
}

/** A dashed rule across the card, drawn as dashes (a one-sided dashed border is not reliable on iOS). */
function DashedRule() {
  const { colors } = useTheme();
  const [width, setWidth] = useState(0);
  const count = Math.ceil(width / (DASH * 2));
  return (
    <View
      pointerEvents="none"
      onLayout={(e) => setWidth(e.nativeEvent.layout.width)}
      style={{
        marginHorizontal: -tokens.space['space-5'],
        marginVertical: tokens.space['space-4'],
        height: 2,
        flexDirection: 'row',
        gap: DASH,
        overflow: 'hidden',
        opacity: 0.17,
      }}
    >
      {Array.from({ length: count }, (_, i) => (
        <View
          key={i}
          style={{
            width: DASH,
            height: 2,
            backgroundColor: colors['on-brand-deep'],
          }}
        />
      ))}
    </View>
  );
}

/**
 * The pump receipt: "You paid" as the focal number, then litres (or kWh) and the price per unit. Any two fill the third,
 * which shows dashed and "Worked out for you". Each amount opens the number pad.
 */
export function ReceiptCard({ shown, computed, active, currency, isElectric, fuelName, onSwitchFuel, onPick, compact }: Props) {
  const str = useStrings();
  const f = str.fuelLog.form;
  const { colors, scheme } = useTheme();
  const total = shown.total;
  let fuel: ReactNode = (
    <Text variant="caption" color="on-brand-deep" style={{ opacity: 0.75 }}>
      {fuelName ?? f.chooseFuel}
    </Text>
  );
  if (onSwitchFuel) {
    fuel = (
      <Pressable
        accessibilityRole="button"
        accessibilityLabel={fuelName === null ? f.chooseFuel : f.switchFuel(fuelName)}
        onPress={onSwitchFuel}
        hitSlop={8}
        style={{
          minHeight: 36,
          flexDirection: 'row',
          alignItems: 'center',
          gap: tokens.space['space-1'],
          paddingHorizontal: tokens.space['space-2'],
        }}
      >
        <Icon name={isElectric ? 'bolt' : 'fuel'} size={16} color="on-brand-deep" />
        {fuel}
        <Icon name="down" size={14} color="on-brand-deep" />
      </Pressable>
    );
  }
  return (
    <View
      style={{
        marginBottom: NOTCH / 2,
        paddingHorizontal: tokens.space['space-5'],
        paddingTop: tokens.space['space-5'],
        paddingBottom: tokens.space['space-6'],
        backgroundColor: colors['brand-deep'],
        borderTopLeftRadius: tokens.radius['radius-xl'],
        borderTopRightRadius: tokens.radius['radius-xl'],
        borderBottomLeftRadius: tokens.radius['radius-md'],
        borderBottomRightRadius: tokens.radius['radius-md'],
        boxShadow: tokens.shadow[scheme]['shadow-lift'],
      }}
    >
      <View
        style={{
          flexDirection: 'row',
          flexWrap: 'wrap',
          alignItems: 'center',
          justifyContent: 'space-between',
          columnGap: tokens.space['space-2'],
        }}
      >
        <Text variant="label" color="on-brand-deep" style={{ opacity: 0.75 }}>
          {f.youPaid}
        </Text>
        {fuel}
      </View>
      <Pressable
        testID="amount-total"
        accessibilityRole="button"
        accessibilityLabel={f.youPaid}
        accessibilityValue={{
          text: total === '' ? '' : `${total} ${currency}${computed === 'total' ? `, ${f.workedOut}` : ''}`,
        }}
        accessibilityState={{ selected: active === 'total' }}
        accessibilityLiveRegion="polite"
        onPress={() => onPick('total')}
        style={{
          marginTop: tokens.space['space-1'],
          minHeight: 48,
          flexDirection: 'row',
          flexWrap: 'wrap',
          alignItems: 'baseline',
          columnGap: tokens.space['space-2'],
        }}
      >
        <Text variant="display-xl" color="on-brand-deep" style={[compact ? AMOUNT_COMPACT : AMOUNT, { opacity: total === '' ? 0.5 : 1 }]}>
          {total === '' ? '0.00' : total}
        </Text>
        {active === 'total' ? <Caret /> : null}
        <Text variant="title" color="on-brand-deep" style={{ opacity: 0.75 }}>
          {currency}
        </Text>
        {computed === 'total' && total !== '' ? (
          <Text variant="caption" color="on-brand-deep">
            {f.workedOut}
          </Text>
        ) : null}
      </Pressable>
      <DashedRule />
      <View
        style={{
          flexDirection: 'row',
          flexWrap: 'wrap',
          gap: tokens.space['space-3'],
        }}
      >
        <Tile
          field="quantity"
          label={isElectric ? f.kwh : f.litres}
          value={shown.quantity}
          unit={isElectric ? 'kWh' : 'L'}
          computed={computed === 'quantity'}
          active={active === 'quantity'}
          onPick={onPick}
        />
        <Tile
          field="unitPrice"
          label={isElectric ? f.pricePerKwh : f.pricePerLitre}
          value={shown.unitPrice}
          computed={computed === 'unitPrice'}
          active={active === 'unitPrice'}
          onPick={onPick}
        />
      </View>
      <Notches />
    </View>
  );
}
