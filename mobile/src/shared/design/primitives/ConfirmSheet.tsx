import type { ReactNode } from 'react';
import { Modal, Pressable, View } from 'react-native';

import { useStrings } from '../../i18n';
import { useTheme } from '../theme';
import { tokens } from '../tokens.generated';
import { Button } from './Button';
import { Text } from './Text';

type Props = {
  visible: boolean;
  title: string;
  body: string;
  /** Extra content between the body and the buttons. */
  children?: ReactNode;
  confirmLabel: string;
  /** What declining reads as, in the caller's words (never a generic label). */
  dismissLabel: string;
  danger?: boolean;
  onConfirm: () => void;
  /** The quiet button. */
  onCancel: () => void;
  /** Tapping outside or the system Back. Defaults to `onCancel`; a caller whose quiet button destroys something sets it to merely close. */
  onClose?: () => void;
  /** iOS reports here once the sheet has fully gone; a caller that goes somewhere next waits for it. */
  onDismiss?: () => void;
};

export function ConfirmSheet({ visible, title, body, children, confirmLabel, dismissLabel, danger = false, onConfirm, onCancel, onClose = onCancel, onDismiss }: Props) {
  const s = useStrings();
  const { colors, scheme } = useTheme();
  return (
    <Modal visible={visible} transparent animationType="fade" onRequestClose={onClose} onDismiss={onDismiss}>
      <View style={{ flex: 1, justifyContent: 'flex-end', backgroundColor: colors.scrim }}>
        <Pressable accessibilityLabel={s.common.dismiss} style={{ flex: 1 }} onPress={onClose} />
        <View
          accessibilityViewIsModal
          style={{
            backgroundColor: colors.surface,
            borderTopLeftRadius: tokens.radius['radius-lg'],
            borderTopRightRadius: tokens.radius['radius-lg'],
            padding: tokens.space['space-5'],
            gap: tokens.space['space-4'],
            boxShadow: tokens.shadow[scheme]['shadow-card'],
          }}
        >
          <Text variant="title-lg" accessibilityRole="header">
            {title}
          </Text>
          <Text variant="body-lg" color="ink-muted">
            {body}
          </Text>
          {children}
          <Button kind={danger ? 'danger' : 'primary'} title={confirmLabel} onPress={onConfirm} />
          <Button kind="quiet" title={dismissLabel} onPress={onCancel} />
        </View>
      </View>
    </Modal>
  );
}
