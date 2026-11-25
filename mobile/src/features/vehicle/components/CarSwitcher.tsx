import { useState } from 'react';
import { Pressable, View } from 'react-native';

import { useRefetchOnFocus } from '@/shared/api';
import { Icon, Skeleton, Text, tokens } from '@/shared/design';
import { useStrings } from '@/shared/i18n';

import { useActiveCar } from '../api/useActiveCar';
import { CarListSheet, plateOrVin } from './CarListSheet';

/**
 * The title of the Car, History and Passports tabs: the active car's name with its plate (or VIN) under it, or
 * `subtitle` in its place (History's record count). With two or more cars it is a button that opens the car list; with
 * one it is plain text; with none it reads `fallbackTitle`.
 */
export function CarSwitcher({ fallbackTitle, subtitle }: { fallbackTitle: string; subtitle?: string }) {
  const s = useStrings();
  const { status, car, cars, refetch } = useActiveCar();
  // All three tabs carry this title, so each reloads the garage on focus: a car that left the account is dropped everywhere.
  useRefetchOnFocus(refetch);
  const [open, setOpen] = useState(false);

  if (status === 'loading') {
    return (
      <View accessible accessibilityLabel={s.common.loading} style={{ gap: tokens.space['space-2'] }}>
        <Skeleton width={180} height={24} />
        <Skeleton width={120} height={14} />
      </View>
    );
  }
  if (!car) {
    return (
      <Text variant="title-lg" accessibilityRole="header">
        {fallbackTitle}
      </Text>
    );
  }

  const name = `${car.make} ${car.model}`;
  const under = plateOrVin(car);
  const title = (
    <View style={{ gap: tokens.space['space-1'] }}>
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: tokens.space['space-1'] }}>
        <Text variant="title-lg" accessibilityRole="header" numberOfLines={1} style={{ flexShrink: 1 }}>
          {name}
        </Text>
        {cars.length >= 2 ? <Icon name="down" size={20} /> : null}
      </View>
      {subtitle === undefined ? (
        <Text variant="vin-sm" color="ink-muted">
          {under}
        </Text>
      ) : (
        <Text variant="caption" color="ink-muted">
          {subtitle}
        </Text>
      )}
    </View>
  );

  if (cars.length < 2) return title;
  return (
    <>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel={`${name}, ${under}${subtitle === undefined ? '' : `, ${subtitle}`}. ${s.cars.switch}`}
        onPress={() => setOpen(true)}
        style={{ minHeight: 48, justifyContent: 'center' }}
      >
        {title}
      </Pressable>
      <CarListSheet visible={open} onClose={() => setOpen(false)} />
    </>
  );
}
