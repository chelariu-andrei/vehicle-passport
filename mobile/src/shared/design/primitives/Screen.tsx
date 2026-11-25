import type { ReactNode } from 'react';
import { KeyboardAvoidingView, Platform, ScrollView, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { tokens } from '../tokens.generated';
import { Ground } from './Ground';

type Props = {
  children: ReactNode;
  scroll?: boolean;
  /** The child is a list that scrolls itself and pads its own content: no padding here, so it runs edge to edge. */
  bare?: boolean;
  header?: ReactNode;
  footer?: ReactNode;
};

export function Screen({ children, scroll = false, bare = false, header, footer }: Props) {
  const insets = useSafeAreaInsets();
  const padding = { padding: tokens.space['space-4'], gap: tokens.space['space-4'] };
  const scrollPadding = { ...padding, paddingBottom: tokens.space['space-6'] };
  return (
    <Ground>
      <KeyboardAvoidingView style={{ flex: 1 }} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
        <View style={{ flex: 1, paddingTop: insets.top }}>
          {header}
          {scroll ? (
            <ScrollView testID="screen-scroll" style={{ flex: 1 }} contentContainerStyle={scrollPadding} keyboardShouldPersistTaps="handled" keyboardDismissMode="on-drag">
              {children}
            </ScrollView>
          ) : (
            <View style={bare ? { flex: 1 } : [{ flex: 1 }, padding]}>{children}</View>
          )}
        </View>
        {footer ? <View style={{ paddingBottom: Math.max(insets.bottom, tokens.space['space-4']) }}>{footer}</View> : null}
      </KeyboardAvoidingView>
    </Ground>
  );
}
