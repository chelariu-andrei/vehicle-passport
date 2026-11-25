import { Controller } from 'react-hook-form';
import type { Control, FieldErrors } from 'react-hook-form';

import { Field, Text } from '@/shared/design';
import { useStrings } from '@/shared/i18n';

import { FuelPicker } from '../FuelPicker';
import type { JourneyFormInput } from './form';

type Props = {
  control: Control<JourneyFormInput>;
  errors: FieldErrors<JourneyFormInput>;
  /** The make was suggested from the VIN. */
  suggested: boolean;
  onEdit: () => void;
};

/** Step 2: make (suggested), model, year, engine and fuel. */
export function StepDetails({ control, errors, suggested, onEdit }: Props) {
  const s = useStrings();
  const maxYear = new Date().getFullYear() + 1;
  const required = (name: 'make' | 'model' | 'fuel') => (errors[name] ? s.vehicleForm.required : undefined);
  return (
    <>
      <Text variant="display-xl" accessibilityRole="header">
        {s.journey.detailsTitle}
      </Text>
      <Controller
        control={control}
        name="make"
        render={({ field }) => (
          <Field
            label={s.vehicleForm.make}
            value={field.value}
            onChangeText={(text) => {
              onEdit();
              field.onChange(text);
            }}
            onBlur={field.onBlur}
            maxLength={100}
            helper={suggested ? s.journey.makeHelper : undefined}
            error={required('make')}
          />
        )}
      />
      <Controller
        control={control}
        name="model"
        render={({ field }) => (
          <Field
            label={s.vehicleForm.model}
            value={field.value}
            onChangeText={(text) => {
              onEdit();
              field.onChange(text);
            }}
            onBlur={field.onBlur}
            maxLength={100}
            error={required('model')}
          />
        )}
      />
      <Controller
        control={control}
        name="year"
        render={({ field }) => (
          <Field
            label={s.vehicleForm.year}
            value={String(field.value ?? '')}
            onChangeText={(text) => {
              onEdit();
              field.onChange(text);
            }}
            onBlur={field.onBlur}
            keyboardType="number-pad"
            maxLength={4}
            error={errors.year ? s.vehicleForm.invalidYear(maxYear) : undefined}
          />
        )}
      />
      <Controller
        control={control}
        name="engine"
        render={({ field }) => (
          <Field
            label={s.vehicleForm.engine}
            value={field.value ?? ''}
            onChangeText={(text) => {
              onEdit();
              field.onChange(text);
            }}
            onBlur={field.onBlur}
            maxLength={100}
          />
        )}
      />
      <Controller
        control={control}
        name="fuel"
        render={({ field }) => (
          <FuelPicker
            value={field.value ?? null}
            onChange={(fuel) => {
              onEdit();
              field.onChange(fuel);
            }}
            error={required('fuel')}
          />
        )}
      />
    </>
  );
}
