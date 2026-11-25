import DateTimePicker, { DateTimePickerAndroid } from '@react-native-community/datetimepicker';
import { useState } from 'react';
import { Modal, Platform, Pressable } from 'react-native';

import { formatLocalDate } from '@/features/event';
import { Icon, Text, tokens, useTheme } from '@/shared/design';
import { useStrings } from '@/shared/i18n';

const CHIP_HEIGHT = 36;
const CHIP_HIT = 44;

/** A local noon, so that no time zone can move the date the picker shows. */
function localDate(iso: string): Date {
  const [year, month, day] = iso.split('-').map(Number);
  return new Date(year, month - 1, day, 12);
}

/** The fill-up date as a chip in the header ("Today ▾"). It opens the system date picker, never past `maxDate`. */
export function DateChip({ date, today, maxDate, onChange, onOpen }: { date: string; today: string; maxDate: string; onChange(date: string): void; onOpen(): void }) {
  const str = useStrings();
  const f = str.fuelLog.form;
  const { colors } = useTheme();
  const [open, setOpen] = useState(false);
  const shown = date === today ? f.today : date;
  const picked = (value: Date) => {
    const next = formatLocalDate(value);
    onChange(next > maxDate ? maxDate : next);
  };
  const press = () => {
    onOpen();
    if (Platform.OS === 'android') {
      DateTimePickerAndroid.open({
        value: localDate(date),
        mode: 'date',
        maximumDate: localDate(maxDate),
        onChange: ({ type }, value) => {
          if (type === 'set' && value) picked(value);
        },
      });
    } else {
      setOpen(true);
    }
  };
  return (
    <>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel={f.dateChip(shown)}
        onPress={press}
        hitSlop={(CHIP_HIT - CHIP_HEIGHT) / 2}
        style={{
          minHeight: CHIP_HEIGHT,
          flexDirection: 'row',
          alignItems: 'center',
          gap: tokens.space['space-1'],
          paddingHorizontal: tokens.space['space-3'],
          borderRadius: tokens.radius['radius-pill'],
          borderWidth: 1,
          borderColor: colors.line,
          backgroundColor: colors['surface-raised'],
        }}
      >
        <Text variant="label">{shown}</Text>
        <Icon name="down" size={16} color="ink-muted" />
      </Pressable>
      {Platform.OS !== 'android' ? (
        <Modal visible={open} transparent animationType="fade" onRequestClose={() => setOpen(false)}>
          <Pressable
            accessibilityLabel={str.common.dismiss}
            onPress={() => setOpen(false)}
            style={{ flex: 1, justifyContent: 'center', padding: tokens.space['space-4'], backgroundColor: colors.scrim }}
          >
            {/* Tapping the card itself must not reach the backdrop. */}
            <Pressable accessible={false} style={{ padding: tokens.space['space-2'], backgroundColor: colors['surface-raised'], borderRadius: tokens.radius['radius-md'] }}>
              <DateTimePicker
                testID="fuel-date-picker"
                value={localDate(date)}
                mode="date"
                display="inline"
                maximumDate={localDate(maxDate)}
                onChange={({ type }, value) => {
                  if (type === 'set' && value) {
                    picked(value);
                    setOpen(false);
                  }
                }}
              />
            </Pressable>
          </Pressable>
        </Modal>
      ) : null}
    </>
  );
}
