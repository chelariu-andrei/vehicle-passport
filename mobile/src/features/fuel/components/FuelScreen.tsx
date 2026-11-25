import { useRouter } from 'expo-router';
import { useMemo, useState } from 'react';
import { FlatList, Pressable, View } from 'react-native';

import { formatLocalDate } from '@/features/event';
import { useVehicle } from '@/features/vehicle';
import { useRefetchOnFocus } from '@/shared/api';
import { ActionBar, AppBar, Card, EmptyState, ErrorState, FilterChip, Icon, Screen, Skeleton, Text, tokens } from '@/shared/design';
import { useLocale } from '@/shared/i18n';
import { en } from '@/shared/i18n/en';

import { useFuelEntries, type FuelEntry } from '../api/useFuelEntries';
import { useFuelStats, type FuelPeriod, type FuelStats } from '../api/useFuelStats';
import { consumptionSeries, monthlyBars } from '../model/chartData';
import { consumptionDelta, oldestFirst, priceChange } from '../model/fuelCard';
import { consumptionUnit, formatConsumption, formatRate, unitOf } from '../model/fuelDisplay';
import type { FuelEntryType } from '../model/fuelForm';
import { gradeConclusion, gradeCosts } from '../model/gradeConclusion';
import { AlertCard } from './AlertCard';
import { BarChart } from './charts/BarChart';
import { LineChart } from './charts/LineChart';
import { FuelRow } from './FuelRow';
import { GradeComparisonCard } from './GradeComparisonCard';
import { PeriodControl } from './PeriodControl';
import { StatTile } from './StatTile';

const s = en.fuelLog.stats;
const tag = (locale: string) => (locale === 'ro' ? 'ro-RO' : 'en-GB');
const decimal = (value: number, digits: number, locale: string) =>
  new Intl.NumberFormat(tag(locale), { minimumFractionDigits: digits, maximumFractionDigits: digits }).format(value);
const monthName = (isoDate: string, locale: string, style: 'short' | 'long') =>
  new Intl.DateTimeFormat(tag(locale), { month: style, timeZone: 'UTC' }).format(new Date(`${isoDate.slice(0, 7)}-01T00:00:00Z`));

/** The consumption card, the three tiles, the monthly bars and the grade table for one fuel type of the period's statistics. */
function Summary({
  stats,
  fuelType,
  multiType,
  entries,
  currency,
  period,
  locale,
  onOpenEntry,
}: {
  stats: FuelStats;
  fuelType: FuelEntryType | null;
  multiType: boolean;
  entries: FuelEntry[];
  currency: string;
  period: FuelPeriod;
  locale: string;
  onOpenEntry(entryId: string): void;
}) {
  const today = useMemo(() => formatLocalDate(new Date()), []);
  const current = stats.byFuelType.find((t) => t.fuelType === fuelType) ?? stats.byFuelType[0];
  const type: FuelEntryType = current?.fuelType ?? 'PETROL';
  const unit = unitOf(type);
  const consumption = (v: number | null | undefined) => formatConsumption(v ?? null, type, locale);
  const alert = current?.alert ?? null;

  // The model functions assume oldest first; the API does not promise an order.
  const points = oldestFirst(current?.points ?? []);
  const series = consumptionSeries(points, alert?.entryId ?? null);
  const bars = monthlyBars(stats.monthly, period, today);
  const avg = current?.avgConsumption ?? null;
  const avgText = avg === null ? null : formatConsumption(avg, type, locale);
  const number = avgText === null ? '' : avgText.slice(0, avgText.length - consumptionUnit(type).length).trim();
  const unitLabel = multiType ? `${consumptionUnit(type)} · ${en.fuelLog.type[type]}` : consumptionUnit(type);
  const previous = period === 'all' ? null : s.previousPeriod[period];
  const delta = previous === null ? null : consumptionDelta(avg, current?.previousAvgConsumption ?? null);
  const deltaText = delta && previous ? (delta.direction === 'less' ? s.deltaLess : s.deltaMore)(decimal(delta.amount, 1, locale), previous) : null;

  const latestPrice = points.length > 0 ? points[points.length - 1].unitPrice : null;
  const change = priceChange(points);
  const sinceMonth = points.length > 0 ? monthName(points[0].date, locale, 'short') : '';
  const priceCaption =
    change !== null && Math.abs(change) >= 0.005
      ? (change > 0 ? s.priceUp : s.priceDown)(decimal(Math.abs(change), 2, locale), sinceMonth)
      : `${currency}/${unit}`;

  const spent = stats.monthEstimate.spentSoFar;
  const projected = stats.monthEstimate.projected ?? null;
  const monthValue = spent > 0 || projected !== null ? decimal(spent, 0, locale) : '–';
  const monthCaption = projected !== null ? s.monthProjected(decimal(projected, 0, locale)) : currency;
  const partialBar = bars.find((b) => b.partial);

  const grades = current?.gradeComparison ?? [];
  const costs = gradeCosts(grades, entries, type);

  return (
    <>
      {alert ? (
        <AlertCard
          deltaPct={alert.deltaPct}
          latest={consumption(alert.latest)}
          baseline={consumption(alert.baseline)}
          onPress={() => onOpenEntry(alert.entryId)}
        />
      ) : null}

      <Card style={{ gap: tokens.space['space-2'] }}>
        <Text variant="label" color="ink-muted">
          {s.consumption}
        </Text>
        {stats.entryCount === 0 ? (
          <Text color="ink-muted">{s.nonePeriod}</Text>
        ) : avg === null ? (
          <Text color="ink-muted">{s.needsTanks}</Text>
        ) : (
          <>
            <Text variant="display" accessibilityLabel={`${avgText}${multiType ? `, ${en.fuelLog.type[type]}` : ''}`}>
              {number} <Text variant="label" color="ink-muted">{unitLabel}</Text>
            </Text>
            {deltaText ? (
              <View style={{ flexDirection: 'row', alignItems: 'center', gap: tokens.space['space-1'] }}>
                <View style={delta?.direction === 'more' ? { transform: [{ rotate: '180deg' }] } : undefined}>
                  <Icon name="down" size={14} color={delta?.direction === 'less' ? 'brand' : 'warning'} />
                </View>
                <Text variant="caption" color={delta?.direction === 'less' ? 'brand' : 'warning'} style={{ flexShrink: 1 }}>
                  {deltaText}
                </Text>
              </View>
            ) : null}
          </>
        )}
        {series.length < 2 ? (
          avg !== null ? <Text variant="caption" color="ink-muted">{s.needsTanks}</Text> : null
        ) : (
          <View testID="consumption-chart">
            <LineChart
              series={series}
              average={avg === null ? undefined : { value: avg, label: s.average(decimal(avg, 1, locale)) }}
              format={(v) => decimal(v, 1, locale)}
              ariaSummary={s.chartSummary(s.chartConsumption, s.summary(consumption(avg), consumption(current?.lastConsumption)))}
              onPointPress={(i) => {
                const id = series[i]?.id;
                if (id) onOpenEntry(id);
              }}
            />
            <Text variant="caption" color="ink-muted">
              {s.chartHint}
            </Text>
          </View>
        )}
      </Card>

      <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: tokens.space['space-2'] }}>
        <StatTile
          value={stats.costPerKm == null ? '–' : decimal(stats.costPerKm, 2, locale)}
          label={s.costPerKm}
          caption={stats.costPerKm == null ? s.needsEntries : currency}
        />
        <StatTile value={monthValue} label={s.thisMonth} caption={monthCaption} />
        <StatTile
          value={latestPrice === null ? '–' : decimal(latestPrice, 2, locale)}
          label={unit === 'kWh' ? s.priceKwh : s.priceLitre}
          caption={latestPrice === null ? undefined : priceCaption}
        />
      </View>

      {bars.length > 0 ? (
        <Card style={{ gap: tokens.space['space-3'] }}>
          <View style={{ flexDirection: 'row', flexWrap: 'wrap', alignItems: 'baseline', justifyContent: 'space-between', columnGap: tokens.space['space-2'] }}>
            <Text variant="title" accessibilityRole="header">
              {s.chartMonthly}
            </Text>
            <Text variant="caption" color="ink-muted">
              {currency}
            </Text>
          </View>
          <View testID="monthly-chart">
            <BarChart bars={bars} ariaSummary={s.monthlySummary(`${decimal(bars[bars.length - 1].value, 0, locale)} ${currency}`)} />
          </View>
          {partialBar ? (
            <Text variant="caption" color="ink-muted">
              {s.monthSoFar(monthName(today, locale, 'long'), decimal(partialBar.value, 0, locale))}
            </Text>
          ) : null}
        </Card>
      ) : null}

      {grades.length > 0 ? (
        <GradeComparisonCard
          rows={grades}
          format={(v) => consumption(v)}
          costs={costs}
          formatCost={(v) => formatRate(v, currency, 'km', locale)}
          conclusion={gradeConclusion(grades, costs)}
        />
      ) : null}
    </>
  );
}

/** The fuel statistics and history of one car. */
export function FuelScreen({ vin }: { vin: string }) {
  const router = useRouter();
  const { locale } = useLocale();
  const [period, setPeriod] = useState<FuelPeriod>('6m');
  const [fuelType, setFuelType] = useState<FuelEntryType | null>(null);
  const vehicle = useVehicle(vin).data;
  const stats = useFuelStats(vin, period);
  const entries = useFuelEntries(vin);
  useRefetchOnFocus(stats.refetch);
  useRefetchOnFocus(entries.refetch);

  const add = () => router.push(`/vehicles/${vin}/fuel/new` as never);
  const openEntry = (entryId: string) => router.push(`/vehicles/${vin}/fuel/${entryId}` as never);
  const fuelName = vehicle ? (en.fuelLog.type as Record<string, string | undefined>)[vehicle.fuel] : undefined;
  const header = (
    <AppBar
      onBack={() => router.back()}
      title={en.fuelLog.title}
      subtitle={vehicle ? [`${vehicle.make} ${vehicle.model}`, fuelName].filter(Boolean).join(' · ') : undefined}
    />
  );
  const footer = <ActionBar primary={{ title: en.fuelLog.addFuel, onPress: add }} />;

  if (stats.isError && !stats.data) {
    return (
      <Screen header={header}>
        <ErrorState
          title={en.fuelLog.loadError}
          onRetry={() => {
            void stats.refetch();
            if (entries.isError) void entries.refetch();
          }}
        />
      </Screen>
    );
  }
  if (stats.isPending || entries.isPending) {
    return (
      <Screen header={header}>
        <View accessible accessibilityLabel={en.common.loading} style={{ gap: tokens.space['space-3'] }}>
          <Skeleton height={44} />
          <Skeleton height={200} />
          <Skeleton height={96} />
          <Skeleton height={160} />
        </View>
      </Screen>
    );
  }
  const list = entries.data ?? [];
  if (list.length === 0 && stats.data.entryCount === 0) {
    return (
      <Screen header={header} footer={footer}>
        <EmptyState icon="fuel" title={en.fuelLog.empty.title} body={en.fuelLog.empty.body} />
      </Screen>
    );
  }

  const types = stats.data.byFuelType;
  const shownType = types.find((t) => t.fuelType === fuelType)?.fuelType ?? types[0]?.fuelType ?? null;
  const currency = stats.data.currency ?? list[0]?.currency ?? 'RON';

  const top = (
    <View style={{ gap: tokens.space['space-4'], paddingBottom: tokens.space['space-4'] }}>
      <PeriodControl value={period} onChange={setPeriod} />
      {types.length > 1 ? (
        <View accessibilityLabel={s.fuelTypes} style={{ flexDirection: 'row', flexWrap: 'wrap', gap: tokens.space['space-2'] }}>
          {types.map((t) => (
            <FilterChip key={t.fuelType} label={en.fuelLog.type[t.fuelType]} active={t.fuelType === shownType} onPress={() => setFuelType(t.fuelType)} />
          ))}
        </View>
      ) : null}
      <Summary
        stats={stats.data}
        fuelType={shownType}
        multiType={types.length > 1}
        entries={list}
        currency={currency}
        period={period}
        locale={locale}
        onOpenEntry={openEntry}
      />
      <View style={{ flexDirection: 'row', flexWrap: 'wrap', alignItems: 'baseline', justifyContent: 'space-between', columnGap: tokens.space['space-2'] }}>
        <Text variant="title" accessibilityRole="header">
          {s.history}
        </Text>
        <Text variant="caption" color="ink-muted">
          {s.historyCount(stats.data.entryCount, s.historyPeriod[period])}
        </Text>
      </View>
    </View>
  );

  const loadMore = () => {
    if (entries.hasNextPage && !entries.isFetchingNextPage && !entries.isError) void entries.fetchNextPage();
  };
  const footerRow = entries.isFetchingNextPage ? (
    <View accessible accessibilityLabel={s.loadingMore} style={{ paddingVertical: tokens.space['space-3'] }}>
      <Skeleton height={56} />
    </View>
  ) : entries.isError && list.length > 0 ? (
    <View
      testID="fuel-load-more-failed"
      accessibilityRole="alert"
      style={{ flexDirection: 'row', flexWrap: 'wrap', alignItems: 'center', gap: tokens.space['space-2'], paddingVertical: tokens.space['space-3'] }}
    >
      <Icon name="alert" size={16} color="danger" />
      <Text color="ink-muted" style={{ flex: 1 }}>
        {s.loadMoreFailed}
      </Text>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel={en.common.retry}
        onPress={() => void (entries.hasNextPage ? entries.fetchNextPage() : entries.refetch())}
        hitSlop={8}
        style={{ minHeight: 44, justifyContent: 'center' }}
      >
        <Text variant="label" color="brand">
          {en.common.retry}
        </Text>
      </Pressable>
    </View>
  ) : entries.hasNextPage ? (
    <Text variant="caption" color="ink-muted" style={{ textAlign: 'center', paddingVertical: tokens.space['space-3'] }}>
      {s.olderLoad}
    </Text>
  ) : undefined;

  return (
    <Screen header={header} footer={footer}>
      <FlatList
        testID="fuel-list"
        data={list}
        keyExtractor={(entry) => entry.id}
        renderItem={({ item }) => <FuelRow entry={item} locale={locale} onPress={() => openEntry(item.id)} />}
        ListHeaderComponent={top}
        ListEmptyComponent={
          entries.isError ? <ErrorState title={en.fuelLog.loadError} onRetry={() => void entries.refetch()} /> : <Text color="ink-muted">{s.historyEmpty}</Text>
        }
        ListFooterComponent={footerRow}
        onEndReached={loadMore}
        onEndReachedThreshold={0.5}
        contentContainerStyle={{ paddingBottom: tokens.space['space-6'] }}
      />
    </Screen>
  );
}
