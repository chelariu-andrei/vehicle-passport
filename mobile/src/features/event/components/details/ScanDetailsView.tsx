import { View } from 'react-native';

import { Text, tokens } from '@/shared/design';
import { useStrings } from '@/shared/i18n';

import type { DetailsOf } from './types';
import { Fact } from './Fact';

/** What a scanned invoice read: service name, parts and labor. Old ITP events may carry it too. */
export function ScanDetailsView({ details }: { details: DetailsOf<'SCAN'> }) {
  const s = useStrings();
  const parts = details.parts ?? [];
  return (
    <>
      {details.serviceName ? <Fact label={s.event.serviceName} value={details.serviceName} /> : null}
      {parts.length > 0 ? (
        <View style={{ gap: tokens.space['space-1'] }}>
          <Text variant="label" color="ink-muted">
            {s.event.parts}
          </Text>
          {parts.map((part, index) => (
            <Text key={`${part.name}-${index}`} variant="body-lg">
              {s.event.part(part.name, part.qty, part.price)}
            </Text>
          ))}
        </View>
      ) : null}
      {details.labor != null ? <Fact label={s.event.labor} value={String(details.labor)} /> : null}
    </>
  );
}
