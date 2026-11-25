
import type { DetailsOf } from './types';
import { Fact } from './Fact';
import { useStrings } from '@/shared/i18n';

export function SafetyEquipmentDetailsView({ details }: { details: DetailsOf<'SAFETY_EQUIPMENT'> }) {
  const s = useStrings();
  return <Fact label={s.event.check.item} value={s.event.safetyItem[details.item]} />;
}
