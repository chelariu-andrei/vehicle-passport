import { formatCurrency, formatDate, formatMonth, formatNumber, localeTag, roCount } from '../format';

describe('format', () => {
  it('maps the language to a locale tag', () => {
    expect(localeTag('ro')).toBe('ro-RO');
    expect(localeTag('en')).toBe('en-GB');
  });

  it('formats numbers with the language separators', () => {
    expect(formatNumber('ro', 12345.5, { minimumFractionDigits: 2 })).toBe('12.345,50');
    expect(formatNumber('en', 12345.5, { minimumFractionDigits: 2 })).toBe('12,345.50');
  });

  it('names months in the language', () => {
    expect(formatMonth('ro', 3, 'short')).toBe('mar.');
    expect(formatMonth('en', 3, 'short')).toBe('Mar');
  });

  it('writes a date-only string the same in every time zone', () => {
    const opts = { day: 'numeric', month: 'long', year: 'numeric' } as const;
    expect(formatDate('ro', '2026-03-10', opts)).toBe('10 martie 2026');
    expect(formatDate('en', '2026-03-10', opts)).toBe('10 March 2026');
  });

  it('shows the currency code', () => {
    for (const locale of ['ro', 'en'] as const) {
      const text = formatCurrency(locale, 250, 'RON');
      expect(text).toContain('RON');
      expect(text).toContain('250');
    }
  });

  it('counts in Romanian with "de" only outside 1-19 modulo 100', () => {
    const counts = [0, 1, 2, 19, 20, 100, 101, 119, 120].map((n) => roCount(n, 'alimentare', 'alimentări', 'de alimentări'));
    expect(counts).toEqual([
      '0 alimentări',
      '1 alimentare',
      '2 alimentări',
      '19 alimentări',
      '20 de alimentări',
      '100 de alimentări',
      '101 alimentări',
      '119 alimentări',
      '120 de alimentări',
    ]);
  });
});

describe('formatDate with a time', () => {
  it('names the month in the language', () => {
    const opts = { dateStyle: 'medium', timeStyle: 'short', timeZone: 'UTC' } as const;
    expect(formatDate('ro', '2026-11-25T14:30:00Z', opts)).toContain('nov.');
    expect(formatDate('en', '2026-11-25T14:30:00Z', opts)).toContain('Nov');
  });
});
