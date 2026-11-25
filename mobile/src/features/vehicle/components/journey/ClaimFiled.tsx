import { Text } from '@/shared/design';
import { useStrings } from '@/shared/i18n';

/** The body of the claim-filed screen; the screen supplies the bar with "Done". */
export function ClaimFiled() {
  const s = useStrings();
  return (
    <>
      <Text variant="display-xl" accessibilityRole="header">
        {s.vehicleForm.filedTitle}
      </Text>
      <Text variant="body-lg">{s.vehicleForm.filedBody}</Text>
    </>
  );
}
