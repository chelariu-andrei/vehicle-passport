import { useRouter } from 'expo-router';
import { View } from 'react-native';

import { CarSwitcher, useActiveCar, useVehicles } from '@/features/vehicle';
import { useRefetchOnFocus } from '@/shared/api';
import { ActionBar, AsyncList, EmptyState, Screen, Text, tokens } from '@/shared/design';
import { useStrings } from '@/shared/i18n';

import { usePassports } from '../api/usePassports';
import type { PassportResponse } from '../model/display';
import { PassportCard } from './PassportCard';

type Item = { kind: 'heading'; id: string } | { kind: 'passport'; id: string; passport: PassportResponse };

/** The active car's passports, then those of cars no longer in the garage (still revocable). */
export function PassportsScreen() {
  const s = useStrings();
  const router = useRouter();
  const passports = usePassports();
  const vehicles = useVehicles();
  const active = useActiveCar();
  useRefetchOnFocus(passports.refetch);

  const all = passports.data ?? [];
  const owned = new Set(active.cars.map((car) => car.vin));
  const current = active.car ? all.filter((p) => p.vin === active.car.vin) : [];
  const former = all.filter((p) => !owned.has(p.vin));
  // Only the active passport of the active car is the hero; the garage list holds owned cars only.
  const heroId = current.find((p) => p.status === 'ACTIVE')?.id;
  const items: Item[] = [
    ...current.map((passport): Item => ({
      kind: 'passport',
      id: passport.id,
      passport,
    })),
    ...(former.length > 0 ? [{ kind: 'heading', id: 'former' } as Item] : []),
    ...former.map((passport): Item => ({
      kind: 'passport',
      id: passport.id,
      passport,
    })),
  ];

  return (
    <Screen
      header={
        <View
          style={{
            minHeight: 56,
            justifyContent: 'center',
            paddingHorizontal: tokens.space['space-4'],
          }}
        >
          <CarSwitcher fallbackTitle={s.tabs.passports} />
        </View>
      }
      footer={
        active.status === 'ready' ? (
          <View>
            <ActionBar
              primary={{
                title: s.vehicle.createPassport,
                onPress: () => router.push(`/vehicles/${active.car.vin}/passports/new`),
              }}
            />
            <Text
              variant="caption"
              color="ink-muted"
              style={{
                textAlign: 'center',
                paddingHorizontal: tokens.space['space-4'],
                paddingTop: tokens.space['space-2'],
              }}
            >
              {s.passport.createCaption}
            </Text>
          </View>
        ) : undefined
      }
    >
      <AsyncList
        header={
          <Text color="ink-muted" style={{ paddingBottom: tokens.space['space-3'] }}>
            {s.passport.intro}
          </Text>
        }
        query={{
          isPending: passports.isPending || active.status === 'loading',
          isError: passports.isError || active.status === 'error',
          isRefetching: passports.isRefetching,
          refetch: () => {
            void passports.refetch();
            active.refetch();
          },
        }}
        data={passports.data ? items : undefined}
        keyExtractor={(item) => item.id}
        renderItem={({ item }) =>
          item.kind === 'heading' ? (
            <Text variant="label" color="ink-muted" accessibilityRole="header">
              {s.passport.formerCars}
            </Text>
          ) : (
            <PassportCard passport={item.passport} vehicles={vehicles.data ?? []} hero={item.passport.id === heroId} />
          )
        }
        empty={<EmptyState icon="doc" title={s.passport.emptyTitle} body={s.passport.emptyBody} />}
      />
    </Screen>
  );
}
