import { View } from 'react-native';

import { latestOdometer, useTimeline } from '@/features/event';
import { Skeleton, Text, tokens } from '@/shared/design';
import { useStrings } from '@/shared/i18n';
import { useFormat } from '@/shared/i18n/format';

import type { VehicleResponse } from '../api/useVehicles';

/** Year, fuel and engine on the left; the latest odometer on the right. Both wrap rather than cut at large text sizes. */
export function CarFacts({ car }: { car: VehicleResponse }) {
  const s = useStrings();
  const format = useFormat();
  const timeline = useTimeline(car.vin);
  const odometer = timeline.data ? latestOdometer(timeline.data) : undefined;
  const facts = [String(car.year), s.fuel[car.fuel], ...(car.engine ? [car.engine] : [])].join(' · ');

  return (
    <View
      testID="car-facts"
      style={{ flexDirection: 'row', flexWrap: 'wrap', justifyContent: 'space-between', alignItems: 'center', gap: tokens.space['space-3'] }}
    >
      <Text color="ink-muted" style={{ flexShrink: 1 }}>
        {facts}
      </Text>
      {timeline.isPending ? (
        <Skeleton width={120} height={24} />
      ) : odometer ? (
        <Text variant="title">{s.garage.odometer(format.number(odometer.km))}</Text>
      ) : (
        <Text color="ink-muted">{timeline.isError ? s.garage.odometerUnavailable : s.garage.noEntries}</Text>
      )}
    </View>
  );
}
