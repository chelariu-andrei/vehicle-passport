import { View } from 'react-native';

import type { components } from '@/shared/api/generated/schema';
import { Card, Text, tokens } from '@/shared/design';
import { en } from '@/shared/i18n/en';

import type { GradeConclusion } from '../model/gradeConclusion';

type GradeComparison = components['schemas']['FuelGradeComparison'];
type Grade = GradeComparison['grade'];

export function conclusionText(c: GradeConclusion): string {
  const s = en.fuelLog.stats;
  const name = (g: Grade) => en.fuelLog.grade[g];
  switch (c.kind) {
    case 'same':
      return s.gradeSame;
    case 'sameCheaper':
      return s.gradeSameCheaper(name(c.grade).toLowerCase());
    case 'less':
      return s.gradeLess(name(c.grade), c.much);
    case 'lessCheaper':
      return s.gradeLessCheaper(name(c.grade), c.much);
    case 'lessDearer':
      return s.gradeLessDearer(name(c.grade), c.much);
  }
}

/** Standard and premium side by side (consumption, and cost per km when the prices are known), then one line saying what it means. */
export function GradeComparisonCard({
  rows,
  format,
  costs,
  formatCost,
  conclusion,
}: {
  rows: GradeComparison[];
  format(consumption: number): string;
  costs: Partial<Record<Grade, number>>;
  formatCost(costPerKm: number): string;
  conclusion: GradeConclusion | null;
}) {
  const s = en.fuelLog.stats;
  const count = (grade: Grade) => rows.find((r) => r.grade === grade)?.segmentCount ?? 0;
  return (
    <Card style={{ gap: tokens.space['space-2'] }}>
      <Text variant="title" accessibilityRole="header">
        {s.gradeTitle}
      </Text>
      {rows.map((row) => {
        const cost = costs[row.grade];
        return (
          <View key={row.grade} style={{ flexDirection: 'row', flexWrap: 'wrap', alignItems: 'baseline', columnGap: tokens.space['space-3'], rowGap: tokens.space['space-1'], minHeight: 32 }}>
            <Text style={{ flexGrow: 1, flexShrink: 1 }}>
              {s.gradeRow(en.fuelLog.grade[row.grade], s.gradeTanks(row.segmentCount))}
            </Text>
            <Text variant="label">{format(row.avgConsumption)}</Text>
            {cost !== undefined ? <Text variant="label">{formatCost(cost)}</Text> : null}
          </View>
        );
      })}
      {conclusion ? <Text color="ink-muted">{conclusionText(conclusion)}</Text> : null}
      <Text variant="caption" color="ink-muted">
        {s.gradeCaption(count('STANDARD'), count('PREMIUM'))}
      </Text>
    </Card>
  );
}
