import { savedSentence } from './savedSentence';

describe('savedSentence', () => {
  it('lightest tank of the last six', () => {
    expect(savedSentence([6.8, 6.5, 6.9, 6.4, 6.5, 6.1], 6.5, false)).toBe('lightest');
  });
  it('heavier only with an alert', () => {
    const v = [6.8, 6.5, 6.9, 6.4, 6.5, 7.4];
    expect(savedSentence(v, 6.5, true)).toBe('heavier');
    expect(savedSentence(v, 6.5, false)).toBeNull();
  });
  it('on average within 3 percent', () => {
    expect(savedSentence([6.8, 6.5, 6.9, 6.4, 6.0, 6.6], 6.5, false)).toBe('onAverage');
  });
  it('better below the average', () => {
    expect(savedSentence([7.0, 6.5, 6.9, 6.0, 6.5, 6.2], 6.5, false)).toBe('better');
  });
  it('none with fewer than 4 values', () => {
    expect(savedSentence([6.8, 6.5, 6.1], 6.5, true)).toBeNull();
  });
});
