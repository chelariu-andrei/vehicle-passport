import { View } from 'react-native';

import type { components } from '@/shared/api/generated/schema';
import { Card, Text, tokens } from '@/shared/design';
import { useStrings, type Strings } from '@/shared/i18n';

import type { GradeConclusion } from '../model/gradeConclusion';

type GradeComparison = components['schemas']['FuelGradeComparison'];
type Grade = GradeComparison['grade'];

export function conclusionText(c: GradeConclusion, str: Strings): string {
  const s = str.fuelLog.stats;
  return c.kind === 'same' ? s.gradeSame : s.gradeLess(str.fuelLog.grade[c.grade], c.much);
}

/** Standard and premium side by side (consumption and tanks), then one line saying what it means. */
export function GradeComparisonCard({
  rows,
  format,
  conclusion,
}: {
  rows: GradeComparison[];
  format(consumption: number): string;
  conclusion: GradeConclusion | null;
}) {
  const str = useStrings();
  const s = str.fuelLog.stats;
  const count = (grade: Grade) => rows.find((r) => r.grade === grade)?.segmentCount ?? 0;
  return (
    <Card style={{ gap: tokens.space['space-2'] }}>
      <Text variant="title" accessibilityRole="header">
        {s.gradeTitle}
      </Text>
      {rows.map((row) => (
          <View key={row.grade} style={{ flexDirection: 'row', flexWrap: 'wrap', alignItems: 'baseline', columnGap: tokens.space['space-3'], rowGap: tokens.space['space-1'], minHeight: 32 }}>
            <Text style={{ flexGrow: 1, flexShrink: 1 }}>
              {s.gradeRow(str.fuelLog.grade[row.grade], s.gradeTanks(row.segmentCount))}
            </Text>
            <Text variant="label">{format(row.avgConsumption)}</Text>
          </View>
      ))}
      {conclusion ? <Text color="ink-muted">{conclusionText(conclusion, str)}</Text> : null}
      <Text variant="caption" color="ink-muted">
        {s.gradeCaption(count('STANDARD'), count('PREMIUM'))}
      </Text>
    </Card>
  );
}
