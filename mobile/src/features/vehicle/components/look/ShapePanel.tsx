import { View } from 'react-native';

import { BODY_TYPES, CarSilhouette } from '@/shared/viewer';
import { useStrings } from '@/shared/i18n';

import { Choice, ChoiceRow } from './Choice';
import type { PanelProps } from './types';

export function ShapePanel({ look, onChange }: PanelProps) {
  const s = useStrings();
  return (
    <ChoiceRow>
      {BODY_TYPES.map((bodyType) => (
        <Choice key={bodyType} label={s.look.body[bodyType]} selected={look.bodyType === bodyType} onPress={() => onChange({ ...look, bodyType })}>
          <View pointerEvents="none">
            <CarSilhouette look={{ ...look, bodyType }} width={56} />
          </View>
        </Choice>
      ))}
    </ChoiceRow>
  );
}
