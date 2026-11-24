import type { DeadlineItem } from '../api/useDeadlines';
import { mostUrgent } from './mostUrgent';

const item = (status: DeadlineItem['status'], daysLeft: number | null): DeadlineItem => ({
  kind: 'ITP',
  status,
  validUntil: null,
  daysLeft,
  eventId: null,
});

describe('mostUrgent', () => {
  it('expired beats expiring', () => {
    const expired = item('EXPIRED', -3);
    expect(mostUrgent([item('EXPIRING', 5), expired])).toBe(expired);
  });
  it('lowest daysLeft among expiring', () => {
    const soon = item('EXPIRING', 4);
    expect(mostUrgent([item('EXPIRING', 12), soon])).toBe(soon);
  });
  it('picks the longest-expired first', () => {
    const worst = item('EXPIRED', -9);
    expect(mostUrgent([item('EXPIRED', -3), worst])).toBe(worst);
  });
  it('is null when nothing needs attention', () => {
    expect(mostUrgent([item('VALID', 200), item('UNKNOWN', null), item('NOT_RECORDED', null)])).toBeNull();
  });
});
