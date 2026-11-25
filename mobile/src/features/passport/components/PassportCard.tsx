import { useRouter } from 'expo-router';
import { Pressable, View } from 'react-native';

import type { VehicleResponse } from '@/features/vehicle';
import { Card, Icon, Text, tokens, useTheme } from '@/shared/design';
import { useLocale, useStrings } from '@/shared/i18n';

import { formatDate, passportHeader } from '../model/display';
import type { PassportResponse } from '../model/display';

/** One passport in the list. The status is a word, never colour alone, and the label is "Frozen snapshot". */
export function PassportCard({
  passport,
  vehicles,
  hero = false,
}: {
  passport: PassportResponse;
  vehicles: VehicleResponse[];
  hero?: boolean;
}) {
  const s = useStrings();
  const { locale } = useLocale();
  const router = useRouter();
  const { colors, scheme } = useTheme();
  const header = passportHeader(passport, vehicles);
  const tone = hero ? 'on-brand-deep' : 'ink-muted';
  const status = s.passport.status[passport.status];
  const expiry = passport.expiresAt ? s.passport.expires(formatDate(passport.expiresAt, locale)) : s.passport.noExpiry;

  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={`${header}, ${passport.vin}, ${status}`}
      onPress={() => router.push(`/passports/${passport.id}`)}
    >
      <Card
        style={[
          { gap: tokens.space['space-2'] },
          hero && {
            backgroundColor: colors['brand-deep'],
            borderRadius: tokens.radius['radius-xl'],
            boxShadow: tokens.shadow[scheme]['shadow-lift'],
          },
        ]}
      >
        <View
          style={{
            flexDirection: 'row',
            alignItems: 'center',
            gap: tokens.space['space-2'],
          }}
        >
          <Icon name="doc" size={16} color={tone} />
          <Text variant="caption" color={tone} style={{ flex: 1 }}>
            {s.passport.frozen}
          </Text>
        </View>
        <Text variant="title-lg" color={hero ? 'on-brand-deep' : undefined}>
          {header}
        </Text>
        {header !== passport.vin ? (
          <Text variant="vin-sm" color={tone}>
            {passport.vin}
          </Text>
        ) : null}
        <View style={{ flexDirection: 'row', justifyContent: 'space-between' }}>
          {hero ? (
            <View
              style={{
                backgroundColor: colors.brand,
                borderRadius: tokens.radius['radius-sm'],
                paddingHorizontal: tokens.space['space-2'],
                paddingVertical: tokens.space['space-1'],
              }}
            >
              <Text variant="caption" color="on-brand">
                {status}
              </Text>
            </View>
          ) : (
            <Text variant="label">{status}</Text>
          )}
          <Text color={tone}>{expiry}</Text>
        </View>
      </Card>
    </Pressable>
  );
}
