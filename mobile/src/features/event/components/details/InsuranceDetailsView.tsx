
import type { DetailsOf } from './types';
import { Fact } from './Fact';
import { useStrings } from '@/shared/i18n';

export function InsuranceDetailsView({ details }: { details: DetailsOf<'INSURANCE'> }) {
  const s = useStrings();
  return (
    <>
      <Fact label={s.event.check.coverage} value={s.event.coverageValue[details.coverage]} />
      <Fact label={s.event.check.insurer} value={details.insurer} />
      {details.policyNumber ? <Fact label={s.event.check.policyNumber} value={details.policyNumber} /> : null}
    </>
  );
}
