import { useRouter } from 'expo-router';
import { useMemo, useState } from 'react';
import { Pressable, RefreshControl, SectionList, View } from 'react-native';

import { CarSwitcher } from '@/features/vehicle';
import { isApiError } from '@/shared/api';
import { ActionBar, AppBar, EmptyState, ErrorState, Icon, Screen, Skeleton, Text, tokens, useTheme } from '@/shared/design';
import { useStrings } from '@/shared/i18n';

import { useTimelinePages } from '../api/useTimelinePages';
import { useTimelineSummary } from '../api/useTimelineSummary';
import { groupByYear } from '../model/display';
import type { EventResponse } from '../model/timeline';
import { activeCount, EMPTY_FILTERS, pickYear, type TimelineFilters } from '../model/timelineFilters';
import { FilterBar } from './FilterBar';
import { SummaryCard } from './SummaryCard';
import { TimelineRail } from './TimelineRail';
import { YearChips } from './YearChips';

type Section = { title: string; data: EventResponse[] };

/**
 * Every event of a car on a rail, newest first and grouped by year, with year chips, Type/Component/Period filters and a summary
 * of whatever the filters leave. Filters live for as long as the screen does. Pages load as the list nears its end.
 *
 * `asTab` is the History tab: the car switcher with the record count as its header, no Back, and "Add Record" pinned below.
 */
export function TimelineScreen({ vin, carName, asTab = false }: { vin: string; carName?: string; asTab?: boolean }) {
  const router = useRouter();
  const { colors } = useTheme();
  const s = useStrings();
  const [filters, setFilters] = useState<TimelineFilters>(EMPTY_FILTERS);
  const pages = useTimelinePages(vin, filters);
  const summary = useTimelineSummary(vin, filters);
  // The header counts every record, whatever the filters; with none set this is the same query as `summary`.
  const total = useTimelineSummary(vin, EMPTY_FILTERS, asTab);
  const count = total.data?.eventCount;
  const [refreshing, setRefreshing] = useState(false);

  const sections = useMemo<Section[]>(
    () => groupByYear(pages.data ?? []).map(({ year, events }) => ({ title: String(year), data: events })),
    [pages.data],
  );

  const refresh = async () => {
    setRefreshing(true);
    try {
      await Promise.all([pages.refetch(), summary.refetch(), ...(asTab ? [total.refetch()] : [])]);
    } finally {
      setRefreshing(false);
    }
  };

  /** Loads the next page. Not while anything loads: fetchNextPage cancels a running refetch. */
  const nextPage = async () => {
    if (!pages.hasNextPage || pages.isFetching) return;
    const result = await pages.fetchNextPage();
    // A cursor the server refuses (the history changed under it) restarts from page one.
    if (isApiError(result.error, 'invalid-cursor')) void pages.refetch();
  };

  /**
   * Scrolling near the end. After a failure it does nothing: the list re-fires onEndReached whenever its content changes size (the
   * footer swapping to the error row does that), which would retry a failing page in a loop. The footer's retry is the way on.
   */
  const onEndReached = () => {
    if (pages.isError) return;
    void nextPage();
  };

  /** The footer's retry: the failed page when there is one, else the whole list (a refresh that failed). */
  const retry = () => {
    if (pages.isFetching) return;
    void (pages.hasNextPage ? nextPage() : pages.refetch());
  };

  const filtered = activeCount(filters) > 0;
  let empty: React.ReactElement;
  if (pages.isPending) {
    empty = (
      <View accessible accessibilityLabel={s.common.loading} style={{ gap: tokens.space['space-3'] }}>
        <Skeleton height={64} />
        <Skeleton height={64} />
        <Skeleton height={64} />
      </View>
    );
  } else if (pages.isError) {
    empty = <ErrorState onRetry={() => void pages.refetch()} />;
  } else if (filtered) {
    empty = (
      <EmptyState
        icon="filter"
        title={s.timeline.noMatchTitle}
        body={s.timeline.noMatchBody}
        action={{ title: s.timeline.clearFilters, onPress: () => setFilters(EMPTY_FILTERS) }}
      />
    );
  } else {
    empty = <EmptyState icon="wrench" title={s.vehicle.noHistoryTitle} body={s.vehicle.noHistoryBody} />;
  }

  const header = (
    <View style={{ gap: tokens.space['space-3'], paddingBottom: tokens.space['space-4'] }}>
      <YearChips years={summary.data?.years ?? []} active={filters.year} onPick={(year) => setFilters((f) => pickYear(f, year))} />
      <FilterBar filters={filters} onChange={setFilters} />
      <SummaryCard summary={summary} />
    </View>
  );

  const screenHeader = asTab ? (
    <View style={{ minHeight: 56, justifyContent: 'center', paddingHorizontal: tokens.space['space-4'] }}>
      <CarSwitcher fallbackTitle={s.tabs.history} subtitle={count === undefined ? s.tabs.history : s.timeline.tabSubtitle(count)} />
    </View>
  ) : (
    <AppBar onBack={() => router.back()} title={carName ? s.timeline.title(carName) : s.vehicle.timelineTitle} />
  );
  const footer = asTab ? (
    <ActionBar primary={{ title: s.vehicle.addEvent, onPress: () => router.push(`/vehicles/${vin}/events/new`) }} />
  ) : undefined;

  return (
    <Screen header={screenHeader} footer={footer}>
      <SectionList
        testID="timeline-list"
        sections={sections}
        keyExtractor={(event) => event.id}
        stickySectionHeadersEnabled={false}
        ListHeaderComponent={header}
        ListEmptyComponent={empty}
        renderSectionHeader={({ section }) => (
          <View testID="timeline-year" style={{ paddingTop: tokens.space['space-4'], paddingBottom: tokens.space['space-1'] }}>
            <Text variant="title" color="ink-muted" accessibilityRole="header">
              {section.title}
            </Text>
          </View>
        )}
        renderItem={({ item, index, section }) => <TimelineRail vin={vin} event={item} first={index === 0} last={index === section.data.length - 1} />}
        onEndReached={onEndReached}
        onEndReachedThreshold={0.5}
        ListFooterComponent={
          pages.isFetchingNextPage ? (
            <View accessible accessibilityLabel={s.timeline.loadingMore} style={{ paddingVertical: tokens.space['space-3'] }}>
              <Skeleton height={64} />
            </View>
          ) : pages.isError && pages.data ? (
            // A later page (or a refresh) failed while rows are on screen: say so where the list stops, with a retry.
            <View
              testID="timeline-load-more-failed"
              accessibilityRole="alert"
              style={{ flexDirection: 'row', alignItems: 'center', gap: tokens.space['space-2'], paddingVertical: tokens.space['space-3'] }}
            >
              <Icon name="alert" size={16} color="danger" />
              <Text color="ink-muted" style={{ flex: 1 }}>
                {s.timeline.loadMoreFailed}
              </Text>
              <Pressable
                accessibilityRole="button"
                accessibilityLabel={s.common.retry}
                onPress={retry}
                hitSlop={8}
                style={{ minHeight: 44, flexDirection: 'row', alignItems: 'center', gap: tokens.space['space-1'] }}
              >
                <Icon name="rotate" size={16} color="brand" />
                <Text variant="label" color="brand">
                  {s.common.retry}
                </Text>
              </Pressable>
            </View>
          ) : undefined
        }
        refreshControl={<RefreshControl refreshing={refreshing} onRefresh={() => void refresh()} tintColor={colors.brand} />}
        contentContainerStyle={{ paddingBottom: tokens.space['space-8'] }}
      />
    </Screen>
  );
}
