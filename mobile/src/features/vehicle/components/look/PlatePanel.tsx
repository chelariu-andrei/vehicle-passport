import { Field } from '@/shared/design';
import { normalisePlate } from '@/shared/viewer';
import { useStrings } from '@/shared/i18n';

import type { PanelProps } from './types';

export function PlatePanel({ look, onChange }: PanelProps) {
  const s = useStrings();
  return (
    <Field
      label={s.look.plate}
      helper={s.look.plateHelper}
      value={look.plate}
      autoCapitalize="characters"
      autoCorrect={false}
      // No `maxLength`: the field would cut the raw paste before it is cleaned. `normalisePlate` cuts to 10.
      onChangeText={(text) => onChange({ ...look, plate: normalisePlate(text) })}
    />
  );
}
