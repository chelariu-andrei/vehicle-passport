import { useIsFocused } from 'expo-router';
import { useState } from 'react';
import { View } from 'react-native';

import { Button, Screen, Text } from '@/shared/design';
import { useStrings } from '@/shared/i18n';
import { BODY_TYPES, CarViewer, NEUTRAL_LOOK } from '@/shared/viewer';
import type { Look } from '@/shared/viewer';

const FINISHES: readonly Look['finish'][] = ['GLOSS', 'METALLIC', 'SATIN', 'MATTE'];

/** Dev screen for the device gate: cycles the seven body types and the four finishes and reports the frame rate. */
export default function ViewerDevScreen() {
  const focused = useIsFocused();
  const s = useStrings();
  const [look, setLook] = useState<Look>({ ...NEUTRAL_LOOK, bodyType: BODY_TYPES[0] });
  const [fps, setFps] = useState<number | null>(null);

  const next = <T,>(list: readonly T[], current: T | null) => list[(list.indexOf(current as T) + 1) % list.length];

  return (
    <Screen scroll>
      <Text variant="title">{s.viewer.devTitle}</Text>
      <View style={{ height: 440 }}>
        <CarViewer look={look} active={focused} onFps={setFps} />
      </View>
      <Text>{s.viewer.fps(fps)}</Text>
      <Text>{s.viewer.current(look.bodyType ? s.look.body[look.bodyType] : '', s.look.finish[look.finish])}</Text>
      <Button kind="secondary" title={s.viewer.nextBody} onPress={() => setLook({ ...look, bodyType: next(BODY_TYPES, look.bodyType) })} />
      <Button kind="secondary" title={s.viewer.nextFinish} onPress={() => setLook({ ...look, finish: next(FINISHES, look.finish) })} />
    </Screen>
  );
}
