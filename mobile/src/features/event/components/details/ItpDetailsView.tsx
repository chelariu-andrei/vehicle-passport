
import type { DetailsOf } from './types';
import { Fact } from './Fact';
import { useStrings } from '@/shared/i18n';

export function ItpDetailsView({ details }: { details: DetailsOf<'ITP'> }) {
  const s = useStrings();
  return (
    <>
      {details.station ? <Fact label={s.event.check.station} value={details.station} /> : null}
      {details.result ? <Fact label={s.event.check.result} value={s.event.itpResultValue[details.result]} /> : null}
    </>
  );
}
