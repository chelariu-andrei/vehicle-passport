import { InboxScreen } from '@/features/scan';

/* The Scans tab is hidden while scanning is paused, and a hidden tab cannot be opened at all, so the inbox keeps its
   `/scans` link here. Nothing in the app links to it. */
export default InboxScreen;
