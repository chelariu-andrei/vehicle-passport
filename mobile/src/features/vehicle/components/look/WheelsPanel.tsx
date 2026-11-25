import { View } from 'react-native';

import { tokens } from '@/shared/design';
import { useStrings } from '@/shared/i18n';

import { Choice, ChoiceRow, Group } from './Choice';
import type { PanelProps } from './types';

const WHEELS = ['FIVE_SPOKE', 'MULTI_SPOKE', 'AERO'] as const;
const RIMS = ['SILVER', 'BLACK', 'BODY'] as const;

export function WheelsPanel({ look, onChange }: PanelProps) {
  const s = useStrings();
  return (
    <View style={{ gap: tokens.space['space-4'] }}>
      <Group title={s.look.topics.wheels}>
        <ChoiceRow>
          {WHEELS.map((wheels) => (
            <Choice key={wheels} label={s.look.wheels[wheels]} selected={look.wheels === wheels} onPress={() => onChange({ ...look, wheels })} />
          ))}
        </ChoiceRow>
      </Group>
      <Group title={s.look.rimColour}>
        <ChoiceRow>
          {RIMS.map((rimColor) => (
            <Choice key={rimColor} label={s.look.rims[rimColor]} selected={look.rimColor === rimColor} onPress={() => onChange({ ...look, rimColor })} />
          ))}
        </ChoiceRow>
      </Group>
    </View>
  );
}
