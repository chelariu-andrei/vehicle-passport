import { useRouter } from 'expo-router';
import { Pressable, View } from 'react-native';

import type { components } from '@/shared/api/generated/schema';
import { Icon, Skeleton, Text, tokens, useTheme } from '@/shared/design';
import { useLocale } from '@/shared/i18n';
import { en } from '@/shared/i18n/en';

import { useFuelEntries } from '../api/useFuelEntries';
import { useFuelStats } from '../api/useFuelStats';
import { consumptionDelta, lastConsumptions, pickCardStats } from '../model/fuelCard';
import { fuelTypeChoice } from '../model/fuelDefaults';
import { consumptionUnit, formatConsumption, formatRate } from '../model/fuelDisplay';

type VehicleFuelType = components['schemas']['FuelType'];
type StatsPoint = components['schemas']['FuelStatsPoint'];

const BAR_MAX = 40;
const BAR_MIN = 8;

const oldestFirst = (points: StatsPoint[]) =>
  [...points].sort((a, b) => (a.date === b.date ? a.odometerKm - b.odometerKm : a.date < b.date ? -1 : 1));

/** The last consumption values as small bars, the newest in the brand colour. Decorative: the card reads the numbers. */
function Bars({ values }: { values: number[] }) {
  const { colors } = useTheme();
  const max = Math.max(...values);
  const min = Math.min(...values);
  const span = max - min;
  return (
    <View
      testID="fuel-card-bars"
      accessible={false}
      importantForAccessibility="no-hide-descendants"
      accessibilityElementsHidden
      style={{ flexDirection: 'row', alignItems: 'flex-end', gap: tokens.space['space-1'], height: BAR_MAX }}
    >
      {values.map((value, i) => (
        <View
          key={i}
          testID="fuel-card-bar"
          style={{
            width: 10,
            height: span === 0 ? BAR_MAX * 0.7 : BAR_MIN + ((value - min) / span) * (BAR_MAX - BAR_MIN),
            borderRadius: 4,
            backgroundColor: i === values.length - 1 ? colors.brand : colors.line,
          }}
        />
      ))}
    </View>
  );
}

/**
 * The Car screen's fuel summary over 6 months: average consumption with the change from the 6 months before and the
 * last six tanks, under the cost per km. A car using more than one fuel shows the one with the most fill-ups, named.
 * Before there is anything to measure it says what to do instead of showing a number. The whole card opens Fuel.
 */
export function FuelCard({ vin, vehicleFuel }: { vin: string; vehicleFuel: VehicleFuelType }) {
  const router = useRouter();
  const { locale } = useLocale();
  // The fuel screen opens on 6 months, so this read warms its cache.
  const stats = useFuelStats(vin, '6m');
  const data = stats.data;
  // Only asked when the 6 months are empty: older fill-ups change what the card says.
  const empty6m = data != null && (data.entryCount === 0 || !pickCardStats(data, vehicleFuel));
  const anyEntries = useFuelEntries(vin, empty6m);
  const s = en.fuelLog.card;

  const picked = data ? pickCardStats(data, vehicleFuel) : null;
  const multiFuel = fuelTypeChoice(vehicleFuel).options.length > 1;
  const cost = data?.costPerKm != null && data.currency ? s.costPeriod(formatRate(data.costPerKm, data.currency, 'km', locale)) : null;

  let body: React.ReactNode = null;
  let summary: string | undefined;
  if (stats.isPending) {
    body = <Skeleton width={160} height={36} />;
  } else if (stats.isError) {
    body = <Text color="ink-muted">{en.fuelLog.loadError}</Text>;
  } else if (data && (data.entryCount === 0 || !picked)) {
    if (anyEntries.isPending) {
      body = <Skeleton width={160} height={36} />;
    } else {
      const text = (anyEntries.data?.length ?? 0) > 0 ? s.none6m : s.first;
      body = <Text color="ink-muted">{text}</Text>;
      summary = text;
    }
  } else if (picked && picked.avgConsumption == null) {
    body = <Text color="ink-muted">{en.fuelLog.stats.needsTanks}</Text>;
    summary = en.fuelLog.stats.needsTanks;
  } else if (picked && picked.avgConsumption != null) {
    const full = formatConsumption(picked.avgConsumption, picked.fuelType, locale);
    const unit = consumptionUnit(picked.fuelType);
    const number = full.slice(0, full.length - unit.length).trim();
    const unitLabel = multiFuel ? s.withType(unit, en.fuelLog.type[picked.fuelType]) : unit;
    const delta = consumptionDelta(picked.avgConsumption, picked.previousAvgConsumption ?? null);
    const amount = delta ? new Intl.NumberFormat(locale === 'ro' ? 'ro-RO' : 'en-GB', { maximumFractionDigits: 1 }).format(delta.amount) : '';
    const deltaText = delta ? (delta.direction === 'less' ? s.less(amount) : s.more(amount)) : null;
    const bars = lastConsumptions(oldestFirst(picked.points));
    const value = multiFuel ? s.withType(full, en.fuelLog.type[picked.fuelType]) : full;
    summary = [value, deltaText].filter(Boolean).join(', ');
    body = (
      <View style={{ flexDirection: 'row', alignItems: 'flex-end', flexWrap: 'wrap', gap: tokens.space['space-4'] }}>
        <View style={{ flexShrink: 1, gap: 2 }}>
          <Text variant="display">
            {number} <Text variant="label" color="ink-muted">{unitLabel}</Text>
          </Text>
          {delta && deltaText ? (
            <View style={{ flexDirection: 'row', alignItems: 'center', gap: tokens.space['space-1'] }}>
              <View style={delta.direction === 'more' ? { transform: [{ rotate: '180deg' }] } : undefined}>
                <Icon name="down" size={14} color={delta.direction === 'less' ? 'brand' : 'warning'} />
              </View>
              <Text variant="caption" color={delta.direction === 'less' ? 'brand' : 'warning'} style={{ flexShrink: 1 }}>
                {deltaText}
              </Text>
            </View>
          ) : null}
        </View>
        {bars.length >= 2 ? (
          <View style={{ flexGrow: 1, alignItems: 'flex-end' }}>
            <Bars values={bars} />
          </View>
        ) : null}
      </View>
    );
  }

  return (
    <Pressable
      testID="fuel-card"
      accessibilityRole="button"
      accessibilityLabel={en.fuelLog.carRow}
      accessibilityValue={summary ? { text: [summary, cost].filter(Boolean).join(', ') } : undefined}
      onPress={() => router.push(`/vehicles/${vin}/fuel` as never)}
    >
      {({ pressed }) => <CardFrame pressed={pressed} title={en.fuelLog.carRow} value={cost} body={body} />}
    </Pressable>
  );
}

function CardFrame({ pressed, title, value, body }: { pressed: boolean; title: string; value: string | null; body: React.ReactNode }) {
  const { colors, scheme } = useTheme();
  return (
    <View
      style={{
        backgroundColor: pressed ? colors['surface-raised'] : colors.surface,
        borderWidth: 1,
        borderColor: colors.line,
        borderTopColor: colors['edge-light'],
        borderRadius: tokens.radius['radius-lg'],
        padding: tokens.space['space-4'],
        gap: tokens.space['space-3'],
        boxShadow: tokens.shadow[scheme]['shadow-card'],
      }}
    >
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: tokens.space['space-2'] }}>
        <Icon name="fuel" size={20} color="ink-muted" />
        <View style={{ flex: 1, flexDirection: 'row', flexWrap: 'wrap', alignItems: 'center', columnGap: tokens.space['space-2'] }}>
          <Text variant="label" style={{ flexGrow: 1 }}>{title}</Text>
          {value ? (
            <Text variant="caption" color="ink-muted">
              {value}
            </Text>
          ) : null}
        </View>
        <Icon name="chevron" size={18} color="ink-muted" />
      </View>
      {body}
    </View>
  );
}
