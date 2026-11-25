import { useIsFocused } from 'expo-router';
import { useState } from 'react';

import { useErrorMessage } from '@/shared/api';
import { ActionBar, AppBar, ErrorState, Screen, Skeleton, Text } from '@/shared/design';
import { useBack } from '@/shared/navigation/useBack';
import { lookOf } from '@/shared/viewer';
import type { Look } from '@/shared/viewer';
import { useStrings } from '@/shared/i18n';

import { useSaveLook } from '../../api/useSaveLook';
import { useVehicle } from '../../api/useVehicles';
import type { VehicleResponse } from '../../api/useVehicles';
import { LookEditor } from './LookEditor';

function Editor({ car }: { car: VehicleResponse }) {
  const s = useStrings();
  const errorMessage = useErrorMessage();
  const back = useBack('/');
  const focused = useIsFocused();
  const save = useSaveLook(car.vin);
  const [look, setLook] = useState<Look>(() => lookOf(car));
  return (
    <Screen
      scroll
      header={<AppBar onBack={back} title={s.look.title} />}
      footer={<ActionBar primary={{ title: s.look.save, loading: save.isPending, onPress: () => save.mutate(look, { onSuccess: back }) }} />}
    >
      <LookEditor look={look} onChange={setLook} active={focused} />
      {save.isError ? (
        <Text color="danger" accessibilityRole="alert">
          {errorMessage(save.error)}
        </Text>
      ) : null}
    </Screen>
  );
}

/** Changing the look of a car that is already in the garage. */
export function LookScreen({ vin }: { vin: string }) {
  const s = useStrings();
  const back = useBack('/');
  const vehicle = useVehicle(vin);
  if (vehicle.data) return <Editor key={vehicle.data.vin} car={vehicle.data} />;
  return (
    <Screen header={<AppBar onBack={back} title={s.look.title} />}>
      {vehicle.isError ? <ErrorState onRetry={() => void vehicle.refetch()} /> : <Skeleton height={160} />}
    </Screen>
  );
}
