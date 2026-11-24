import { View } from 'react-native';

import { tokens } from '../tokens.generated';
import { Button } from './Button';

type Props = {
  primary: { title: string; onPress: () => void; loading?: boolean; disabled?: boolean };
  quiet?: { title: string; onPress: () => void; danger?: boolean; disabled?: boolean };
};

/** The bar pinned to the bottom of a screen: one primary action and at most one quiet action. */
export function ActionBar({ primary, quiet }: Props) {
  return (
    <View
      style={{
        paddingHorizontal: tokens.space['space-4'],
        paddingTop: tokens.space['space-3'],
        gap: tokens.space['space-1'],
      }}
    >
      <Button
        fill
        title={primary.title}
        onPress={primary.onPress}
        loading={primary.loading}
        disabled={primary.disabled}
      />
      {quiet ? (
        <Button fill kind="quiet" title={quiet.title} onPress={quiet.onPress} danger={quiet.danger} disabled={quiet.disabled} />
      ) : null}
    </View>
  );
}
