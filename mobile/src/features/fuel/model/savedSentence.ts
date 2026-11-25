export type SavedSentence = 'lightest' | 'heavier' | 'onAverage' | 'better';

/** One sentence for the saved sheet; the first matching rule wins, none on thin data. */
export function savedSentence(values: number[], average: number, hasAlert: boolean): SavedSentence | null {
  if (values.length < 4) return null;
  const recent = values.slice(-6);
  const newest = recent[recent.length - 1];
  const others = recent.slice(0, -1);
  if (others.every((v) => newest < v)) return 'lightest';
  if (hasAlert && others.every((v) => newest > v)) return 'heavier';
  if (Math.abs(newest - average) <= average * 0.03) return 'onAverage';
  if (newest < average) return 'better';
  return null;
}
