import type { DeadlineItem } from '../api/useDeadlines';

const lowest = (items: DeadlineItem[]) =>
  items.reduce<DeadlineItem | null>(
    (best, i) => (best === null || (i.daysLeft ?? 0) < (best.daysLeft ?? 0) ? i : best),
    null,
  );

/** The deadline to put first: the most overdue, else the soonest expiring, else none. */
export function mostUrgent(items: DeadlineItem[]): DeadlineItem | null {
  return lowest(items.filter((i) => i.status === 'EXPIRED')) ?? lowest(items.filter((i) => i.status === 'EXPIRING'));
}
