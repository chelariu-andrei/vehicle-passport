import type { DetailsInput } from '../../model/eventForm';

import { Chip, ChipGroup } from './Chip';
import { useStrings } from '@/shared/i18n';

const ITEMS = ['FIRE_EXTINGUISHER', 'FIRST_AID_KIT'] as const;

/** Which piece of safety equipment the entry is about. */
export function SafetyEquipmentDetailsFields({
  value,
  onChange,
  error,
}: {
  value: DetailsInput;
  onChange(next: DetailsInput): void;
  error?: string;
}) {
  const s = useStrings();
  return (
    <ChipGroup label={s.event.safetyItemLabel} role="radiogroup" error={error}>
      {ITEMS.map((item) => (
        <Chip key={item} role="radio" label={s.event.safetyItem[item]} selected={value.item === item} onPress={() => onChange({ ...value, item })} />
      ))}
    </ChipGroup>
  );
}
