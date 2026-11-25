import { View } from 'react-native';

import { Card, Text, tokens } from '@/shared/design';

/**
 * One number of the summary: the value, what it is, and a line under it (the unit, a projection or a change).
 * With no value it shows `–` and says why in `caption`, never `0`. Text wraps at any font size.
 */
export function StatTile({ value, label, caption }: { value: string; label: string; caption?: string }) {
  return (
    <View testID={`stat-${label}`} accessible accessibilityLabel={caption ? `${label}: ${value}, ${caption}` : `${label}: ${value}`} style={{ flexBasis: 100, flexGrow: 1, flexShrink: 1 }}>
      <Card style={{ gap: tokens.space['space-1'], padding: tokens.space['space-3'], borderRadius: tokens.radius['radius-md'], flexGrow: 1 }}>
        <Text variant="caption" color="ink-muted">
          {label}
        </Text>
        <Text variant="title-lg">{value}</Text>
        {caption ? (
          <Text variant="caption" color="ink-muted">
            {caption}
          </Text>
        ) : null}
      </Card>
    </View>
  );
}
