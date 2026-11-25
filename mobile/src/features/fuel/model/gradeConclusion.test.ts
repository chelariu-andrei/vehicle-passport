import { gradeConclusion } from './gradeConclusion';

const rows = (standard: number, premium: number) => [
  { grade: 'STANDARD' as const, avgConsumption: standard, segmentCount: 9 },
  { grade: 'PREMIUM' as const, avgConsumption: premium, segmentCount: 3 },
];

describe('gradeConclusion', () => {
  it('needs both grades', () => expect(gradeConclusion(rows(6.6, 6.4).slice(0, 1))).toBeNull());
  it('premium uses a little less', () => expect(gradeConclusion(rows(6.6, 6.4))).toEqual({ kind: 'less', grade: 'PREMIUM', much: false }));
  it('a large gap is not "a little"', () => expect(gradeConclusion(rows(7.5, 6.4))).toEqual({ kind: 'less', grade: 'PREMIUM', much: true }));
  it('standard can be the one using less', () => expect(gradeConclusion(rows(6.2, 6.6))).toEqual({ kind: 'less', grade: 'STANDARD', much: false }));
  it('about the same fuel', () => expect(gradeConclusion(rows(6.5, 6.52))).toEqual({ kind: 'same' }));
});
