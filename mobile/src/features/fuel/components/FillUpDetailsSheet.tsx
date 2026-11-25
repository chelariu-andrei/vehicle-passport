import { KeyboardAvoidingView, Modal, Platform, Pressable, ScrollView, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { Button, Field, FilterChip, Switch, Text, tokens, useTheme } from '@/shared/design';
import { useStrings } from '@/shared/i18n';

import type { ChargeType, FuelFormState, FuelGrade } from '../model/fuelForm';

const GRADES: FuelGrade[] = ['STANDARD', 'PREMIUM'];
const CHARGES: ChargeType[] = ['HOME', 'AC_PUBLIC', 'DC_FAST'];

type Details = Pick<FuelFormState, 'station' | 'grade' | 'chargeType' | 'note' | 'currency' | 'missedPrevious'>;

function ChipGroup<T extends string>({ label, options, value, labelOf, onChange }: {
  label: string;
  options: T[];
  value: T | null;
  labelOf(option: T): string;
  onChange(next: T | null): void;
}) {
  return (
    <View style={{ gap: tokens.space['space-2'] }}>
      <Text variant="label">{label}</Text>
      <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: tokens.space['space-2'] }}>
        {options.map((option) => (
          <FilterChip key={option} label={labelOf(option)} active={option === value} onPress={() => onChange(option === value ? null : option)} />
        ))}
      </View>
    </View>
  );
}

/** The optional details of a fill-up, in a bottom sheet: station, grade or charging, note, currency, a missed fill-up. */
export function FillUpDetailsSheet({ visible, details, isElectric, currencyError, onChange, onClose }: {
  visible: boolean;
  details: Details;
  isElectric: boolean;
  currencyError?: string;
  onChange(patch: Partial<Details>): void;
  onClose(): void;
}) {
  const str = useStrings();
  const f = str.fuelLog.form;
  const { colors, scheme } = useTheme();
  const insets = useSafeAreaInsets();
  return (
    <Modal visible={visible} transparent animationType="fade" onRequestClose={onClose}>
      <KeyboardAvoidingView style={{ flex: 1 }} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
        <View style={{ flex: 1, justifyContent: 'flex-end', backgroundColor: colors.scrim }}>
          <Pressable accessibilityLabel={str.common.dismiss} style={{ flex: 1 }} onPress={onClose} />
          <View
            accessibilityViewIsModal
            style={{
              maxHeight: '90%',
              backgroundColor: colors.surface,
              borderTopLeftRadius: tokens.radius['radius-lg'],
              borderTopRightRadius: tokens.radius['radius-lg'],
              paddingTop: tokens.space['space-5'],
              paddingBottom: Math.max(insets.bottom, tokens.space['space-4']),
              gap: tokens.space['space-3'],
              boxShadow: tokens.shadow[scheme]['shadow-card'],
            }}
          >
            <Text variant="title-lg" accessibilityRole="header" style={{ paddingHorizontal: tokens.space['space-5'] }}>
              {f.details}
            </Text>
            <ScrollView
              keyboardShouldPersistTaps="handled"
              contentContainerStyle={{ paddingHorizontal: tokens.space['space-5'], paddingBottom: tokens.space['space-6'], gap: tokens.space['space-4'] }}
            >
              <Field label={f.station} value={details.station} onChangeText={(station) => onChange({ station })} maxLength={60} />
              {isElectric ? (
                <ChipGroup
                  label={str.fuelLog.charge.label}
                  options={CHARGES}
                  value={details.chargeType}
                  labelOf={(c) => str.fuelLog.charge[c]}
                  onChange={(chargeType) => onChange({ chargeType })}
                />
              ) : (
                <ChipGroup
                  label={str.fuelLog.grade.label}
                  options={GRADES}
                  value={details.grade}
                  labelOf={(g) => str.fuelLog.grade[g]}
                  onChange={(grade) => onChange({ grade })}
                />
              )}
              <Field label={f.note} value={details.note} onChangeText={(note) => onChange({ note })} multiline maxLength={200} />
              <Field
                label={f.currency}
                value={details.currency}
                onChangeText={(value) => onChange({ currency: value.toUpperCase() })}
                autoCapitalize="characters"
                maxLength={3}
                error={currencyError}
              />
              <View>
                <Switch label={f.missed} value={details.missedPrevious} onValueChange={(missedPrevious) => onChange({ missedPrevious })} />
                <Text variant="caption" color="ink-muted">
                  {f.missedHelp}
                </Text>
              </View>
            </ScrollView>
            <View style={{ paddingHorizontal: tokens.space['space-5'] }}>
              <Button fill title={f.detailsDone} onPress={onClose} />
            </View>
          </View>
        </View>
      </KeyboardAvoidingView>
    </Modal>
  );
}
