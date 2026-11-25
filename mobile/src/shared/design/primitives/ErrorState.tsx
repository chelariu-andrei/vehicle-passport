import { View } from 'react-native';

import { useStrings } from '../../i18n';
import { tokens } from '../tokens.generated';
import { Button } from './Button';
import { Icon } from './Icon';
import { Text } from './Text';

type Props = { title?: string; body?: string; onRetry?: () => void };

export function ErrorState({ title, body, onRetry }: Props) {
  const s = useStrings();
  return (
    <View
      accessibilityRole="alert"
      style={{ alignItems: 'center', gap: tokens.space['space-3'], paddingTop: tokens.space['space-12'] }}
    >
      <Icon name="alert" size={48} color="danger" />
      <Text variant="title-lg" style={{ textAlign: 'center' }}>
        {title ?? s.common.errorTitle}
      </Text>
      <Text variant="body-lg" color="ink-muted" style={{ textAlign: 'center' }}>
        {body ?? s.common.errorBody}
      </Text>
      {onRetry ? <Button kind="secondary" title={s.common.retry} onPress={onRetry} /> : null}
    </View>
  );
}
