import { useRouter } from 'expo-router';
import { View, useWindowDimensions } from 'react-native';

import { ActionBar, AppBar, Screen, Text, tokens } from '@/shared/design';
import { goToGarage } from '@/shared/navigation/goToGarage';
import { CarViewer } from '@/shared/viewer';
import type { Look } from '@/shared/viewer';
import { useStrings } from '@/shared/i18n';

const STAGE_SHARE = 0.3;

/** The last screen: the car is in the garage, and the Car tab shows it next. */
export function JourneyDone({ vin, name, look }: { vin: string; name: string; look: Look }) {
  const s = useStrings();
  const router = useRouter();
  const { height } = useWindowDimensions();
  return (
    <Screen
      scroll
      header={<AppBar />}
      footer={
        <ActionBar
          primary={{ title: s.look.seeCar, onPress: () => router.replace(`/vehicles/${vin}`) }}
          quiet={{ title: s.journey.later, onPress: goToGarage }}
        />
      }
    >
      <View style={{ height: height * STAGE_SHARE, borderRadius: tokens.radius['radius-lg'], overflow: 'hidden' }}>
        <CarViewer look={look} view="front" active />
      </View>
      <Text variant="title" accessibilityRole="header">
        {s.look.doneTitle(name)}
      </Text>
      <Text color="ink-muted">{s.look.doneBody}</Text>
    </Screen>
  );
}
