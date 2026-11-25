import { useRouter } from 'expo-router';
import { useState } from 'react';
import { Pressable, View } from 'react-native';

import { useErrorMessage } from '@/shared/api';
import { ActionBar, AppBar, Card, Icon, Screen, Text, tokens, useTheme } from '@/shared/design';
import { useBack } from '@/shared/navigation/useBack';
import { useStrings } from '@/shared/i18n';

import { useCreatePassport } from '../api/useCreatePassport';
import { expiryFrom } from '../model/display';
import type { ExpiryChoice } from '../model/display';

export function CreatePassportScreen({ vin }: { vin: string }) {
  const str = useStrings();
  const choices: { choice: ExpiryChoice; label: string }[] = [
    { choice: 7, label: str.passport.expiry[7] },
    { choice: 30, label: str.passport.expiry[30] },
    { choice: 90, label: str.passport.expiry[90] },
    { choice: null, label: str.passport.expiry.none },
  ];
  const errorMessage = useErrorMessage();
  const router = useRouter();
  const { colors } = useTheme();
  const create = useCreatePassport(vin);
  const [choice, setChoice] = useState<ExpiryChoice>(30);

  const close = useBack('/passports');
  const submit = () => {
    if (create.isPending) return;
    create.mutate(expiryFrom(choice, new Date()), { onSuccess: (passport) => router.replace(`/passports/${passport.id}`) });
  };

  return (
    <Screen
      scroll
      header={<AppBar onBack={close} />}
      footer={<ActionBar primary={{ title: str.passport.createSubmit, loading: create.isPending, onPress: submit }} />}
    >
      <Text variant="display-xl" accessibilityRole="header">
        {str.passport.createTitle}
      </Text>
      <Card style={{ gap: tokens.space['space-2'] }}>
        <Text variant="title" accessibilityRole="header">
          {str.passport.freezeTitle}
        </Text>
        <Text variant="body-lg" color="ink-muted">
          {str.passport.freezeBody}
        </Text>
      </Card>

      <View accessibilityRole="radiogroup" accessibilityLabel={str.passport.expiryLabel} style={{ gap: tokens.space['space-2'] }}>
        <Text variant="label">{str.passport.expiryLabel}</Text>
        <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: tokens.space['space-2'] }}>
          {choices.map((option) => {
            const selected = option.choice === choice;
            return (
              <Pressable
                key={option.label}
                accessibilityRole="radio"
                accessibilityLabel={option.label}
                accessibilityState={{ selected }}
                onPress={() => setChoice(option.choice)}
                style={{
                  minHeight: 48,
                  minWidth: 48,
                  paddingHorizontal: tokens.space['space-4'],
                  flexDirection: 'row',
                  alignItems: 'center',
                  justifyContent: 'center',
                  gap: tokens.space['space-1'],
                  borderRadius: tokens.radius['radius-pill'],
                  borderWidth: selected ? 2 : 1,
                  borderColor: selected ? colors.brand : colors['line-strong'],
                  backgroundColor: selected ? colors['surface-raised'] : 'transparent',
                }}
              >
                {selected ? <Icon name="check" size={16} color="brand" /> : null}
                <Text variant="label">{option.label}</Text>
              </Pressable>
            );
          })}
        </View>
      </View>

      {create.isError ? (
        <Text color="danger" accessibilityRole="alert">
          {errorMessage(create.error)}
        </Text>
      ) : null}
    </Screen>
  );
}
