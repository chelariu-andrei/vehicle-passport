import { useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { View } from 'react-native';

import { useErrorMessage, forgetVehicle, useRefetchOnFocus } from '@/shared/api';
import { AppBar, AsyncList, Button, Card, ConfirmSheet, Screen, Text, toast, tokens } from '@/shared/design';
import { goToGarage } from '@/shared/navigation/goToGarage';
import { useBack } from '@/shared/navigation/useBack';
import { useLocale, useStrings } from '@/shared/i18n';
import { formatDate } from '@/shared/i18n/format';

import { useApproveClaim, useClaims, useRejectClaim } from '../api/useClaims';
import type { PendingClaim } from '../api/useClaims';

type Decision = { kind: 'approve' | 'reject'; claim: PendingClaim };

export function ClaimsScreen({ vin }: { vin: string }) {
  const s = useStrings();
  const { locale } = useLocale();
  const errorMessage = useErrorMessage();
  const queryClient = useQueryClient();
  const claims = useClaims(vin);
  const approve = useApproveClaim(vin);
  const reject = useRejectClaim(vin);
  const [deciding, setDeciding] = useState<Decision | null>(null);
  useRefetchOnFocus(claims.refetch);

  const back = useBack('/');
  const busy = approve.isPending || reject.isPending;

  const confirm = () => {
    if (!deciding || busy) return;
    const { kind, claim } = deciding;
    const fail = (error: unknown) => {
      setDeciding(null);
      toast(errorMessage(error));
    };
    if (kind === 'approve') {
      approve.mutate(claim.claimId, {
        onSuccess: () => {
          setDeciding(null);
          // The car is no longer ours: leave first, then drop what is cached for it.
          goToGarage();
          forgetVehicle(queryClient, vin);
        },
        onError: fail,
      });
    } else {
      reject.mutate(claim.claimId, { onSuccess: () => setDeciding(null), onError: fail });
    }
  };

  const approving = deciding?.kind === 'approve';
  return (
    <Screen header={<AppBar onBack={back} />}>
      <Text variant="display-xl" accessibilityRole="header">
        {s.claims.title}
      </Text>
      <AsyncList
        query={claims}
        data={claims.data}
        keyExtractor={(claim) => claim.claimId}
        renderItem={({ item }) => (
          <Card style={{ gap: tokens.space['space-3'] }}>
            <Text variant="title">{s.claims.filed(formatDate(locale, item.filedAt, { day: 'numeric', month: 'short', year: 'numeric' }))}</Text>
            <View style={{ gap: tokens.space['space-2'] }}>
              <Button title={s.claims.approve} onPress={() => setDeciding({ kind: 'approve', claim: item })} />
              <Button kind="danger" title={s.claims.reject} onPress={() => setDeciding({ kind: 'reject', claim: item })} />
            </View>
          </Card>
        )}
        empty={
          <Text color="ink-muted" style={{ textAlign: 'center', paddingTop: tokens.space['space-8'] }}>
            {s.claims.empty}
          </Text>
        }
      />
      <ConfirmSheet
        visible={deciding !== null}
        title={approving ? s.claims.approveTitle : s.claims.rejectTitle}
        body={approving ? s.claims.approveBody : s.claims.rejectBody}
        confirmLabel={approving ? s.claims.approveConfirm : s.claims.rejectConfirm}
        dismissLabel={approving ? s.claims.approveLater : s.claims.rejectKeep}
        danger
        onConfirm={confirm}
        onCancel={() => setDeciding(null)}
      />
    </Screen>
  );
}
