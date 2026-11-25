import { gradeConclusion, gradeCosts } from './gradeConclusion';

const rows = (standard: number, premium: number) => [
  { grade: 'STANDARD' as const, avgConsumption: standard, segmentCount: 9 },
  { grade: 'PREMIUM' as const, avgConsumption: premium, segmentCount: 3 },
];

describe('gradeConclusion', () => {
  it('needs both grades', () => expect(gradeConclusion(rows(6.6, 6.4).slice(0, 1), {})).toBeNull());
  it('premium uses less but costs more per km', () =>
    expect(gradeConclusion(rows(6.6, 6.4), { STANDARD: 0.41, PREMIUM: 0.44 })).toEqual({ kind: 'lessDearer', grade: 'PREMIUM', much: false }));
  it('the lower consumption that is also cheaper', () =>
    expect(gradeConclusion(rows(7.5, 6.4), { STANDARD: 0.5, PREMIUM: 0.4 })).toEqual({ kind: 'lessCheaper', grade: 'PREMIUM', much: true }));
  it('standard can be the one using less', () =>
    expect(gradeConclusion(rows(6.2, 6.6), { STANDARD: 0.4, PREMIUM: 0.5 })).toEqual({ kind: 'lessCheaper', grade: 'STANDARD', much: false }));
  it('says only fuel when prices are unknown', () => expect(gradeConclusion(rows(6.6, 6.4), {})).toEqual({ kind: 'less', grade: 'PREMIUM', much: false }));
  it('about the same fuel', () => {
    expect(gradeConclusion(rows(6.5, 6.52), {})).toEqual({ kind: 'same' });
    expect(gradeConclusion(rows(6.5, 6.52), { STANDARD: 0.4, PREMIUM: 0.45 })).toEqual({ kind: 'sameCheaper', grade: 'STANDARD' });
  });
});

describe('gradeCosts', () => {
  it('multiplies consumption by the grade average price, per fuel type', () => {
    const entries = [
      { fuelType: 'PETROL', grade: 'STANDARD' as const, unitPrice: 6, currency: 'RON' },
      { fuelType: 'PETROL', grade: 'STANDARD' as const, unitPrice: 8, currency: 'RON' },
      { fuelType: 'PETROL', grade: 'PREMIUM' as const, unitPrice: 7, currency: 'RON' },
      { fuelType: 'DIESEL', grade: 'PREMIUM' as const, unitPrice: 99, currency: 'RON' },
    ];
    const costs = gradeCosts(rows(10, 5), entries, 'PETROL');
    expect(costs.STANDARD).toBeCloseTo(0.7);
    expect(costs.PREMIUM).toBeCloseTo(0.35);
  });
  it('leaves out a grade with no priced fill-up', () => expect(gradeCosts(rows(6, 6), [], 'PETROL')).toEqual({}));
});
