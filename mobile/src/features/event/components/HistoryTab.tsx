import { useRouter } from 'expo-router';
import { View } from 'react-native';

import { CarSwitcher, useActiveCar } from '@/features/vehicle';
import { EmptyState, ErrorState, Screen, Skeleton, tokens } from '@/shared/design';
import { useStrings } from '@/shared/i18n';

import { TimelineScreen } from './TimelineScreen';

function Header() {
  const s = useStrings();
  return (
    <View style={{ minHeight: 56, justifyContent: 'center', paddingHorizontal: tokens.space['space-4'] }}>
      <CarSwitcher fallbackTitle={s.tabs.history} />
    </View>
  );
}

/** The History tab: the active car's timeline. With no car it offers the same way in as the Car tab. */
export function HistoryTab() {
  const s = useStrings();
  const router = useRouter();
  const active = useActiveCar();

  if (active.status === 'ready') {
    // Keyed by VIN so a switch starts the new car's filters and lists from scratch.
    return <TimelineScreen key={active.car.vin} vin={active.car.vin} asTab />;
  }
  if (active.status === 'error') {
    return (
      <Screen header={<Header />}>
        <ErrorState onRetry={active.refetch} />
      </Screen>
    );
  }
  if (active.status === 'loading') {
    return (
      <Screen header={<Header />}>
        <View accessible accessibilityLabel={s.common.loading} style={{ gap: tokens.space['space-3'] }}>
          <Skeleton height={64} />
          <Skeleton height={64} />
          <Skeleton height={64} />
        </View>
      </Screen>
    );
  }
  return (
    <Screen scroll header={<Header />}>
      <EmptyState
        title={s.garage.emptyTitle}
        body={s.garage.emptyBody}
        action={{ title: s.cars.add, onPress: () => router.push('/onboarding') }}
      />
    </Screen>
  );
}
