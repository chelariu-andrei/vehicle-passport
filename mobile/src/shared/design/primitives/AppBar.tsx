import type { ReactNode } from 'react';
import { Pressable, View } from 'react-native';

import { useStrings } from '@/shared/i18n';

import { tokens } from '../tokens.generated';
import { Icon } from './Icon';
import { Text } from './Text';

type Props = { onBack?: () => void; title?: string; /** A smaller line under the title, such as the car. */ subtitle?: string; right?: ReactNode };

const TARGET = 44;

/** The top bar. The back chevron appears only when there is somewhere to go back to. */
export function AppBar({ onBack, title, subtitle, right }: Props) {
  const s = useStrings();
  return (
    <View
      style={{
        minHeight: 56,
        flexDirection: 'row',
        alignItems: 'center',
        paddingHorizontal: tokens.space['space-2'],
        gap: tokens.space['space-2'],
      }}
    >
      <View style={{ width: TARGET, height: TARGET }}>
        {onBack ? (
          <Pressable
            accessibilityRole="button"
            accessibilityLabel={s.common.back}
            onPress={onBack}
            hitSlop={4}
            style={{ width: TARGET, height: TARGET, alignItems: 'center', justifyContent: 'center' }}
          >
            <Icon name="back" />
          </Pressable>
        ) : null}
      </View>
      <View style={{ flex: 1, alignItems: 'center' }}>
        {title ? (
          <Text variant="title" numberOfLines={1} accessibilityRole="header">
            {title}
          </Text>
        ) : null}
        {subtitle ? (
          <Text variant="caption" color="ink-muted" style={{ textAlign: 'center' }}>
            {subtitle}
          </Text>
        ) : null}
      </View>
      <View style={{ minWidth: TARGET, minHeight: TARGET, alignItems: 'center', justifyContent: 'center' }}>{right}</View>
    </View>
  );
}
