
import type { DetailsOf } from './types';
import { Fact } from './Fact';
import { useStrings } from '@/shared/i18n';

export function RovinietaDetailsView({ details }: { details: DetailsOf<'ROVINIETA'> }) {
  const s = useStrings();
  return <Fact label={s.event.check.duration} value={s.event.durationOption[details.duration]} />;
}
