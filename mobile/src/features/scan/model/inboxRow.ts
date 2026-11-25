import type { components } from '@/shared/api/generated/schema';
import type { Strings } from '@/shared/i18n';

export type ScanStatus = components['schemas']['ScanStatus'];
export type InboxAction = 'none' | 'review' | 'failed' | 'dismiss';

/** What the inbox shows for a job in this status (integration 3.4.2). `remove` rows leave the inbox. */
export function inboxRow(status: ScanStatus, s: Strings): { label: string; action: InboxAction; remove: boolean } {
  switch (status) {
    case 'PENDING':
    case 'PROCESSING':
      return { label: s.scans.status.reading, action: 'none', remove: false };
    case 'EXTRACTED':
      return { label: s.scans.status.ready, action: 'review', remove: false };
    case 'CONFIRMED':
      return { label: s.scans.status.confirmed, action: 'none', remove: true };
    case 'REJECTED':
      return { label: s.scans.status.rejected, action: 'none', remove: true };
    case 'FAILED':
      return { label: s.scans.status.failed, action: 'failed', remove: false };
    case 'CANCELLED':
      return { label: s.scans.status.cancelled, action: 'dismiss', remove: false };
  }
}

/** Jobs that are still being read keep being polled. */
export const isActive = (status: ScanStatus | undefined): boolean => status === 'PENDING' || status === 'PROCESSING';
