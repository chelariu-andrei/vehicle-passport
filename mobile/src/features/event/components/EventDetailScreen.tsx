import { useRouter } from 'expo-router';
import { useState } from 'react';
import { View } from 'react-native';

import { useErrorMessage, useRefetchOnFocus } from '@/shared/api';
import { ActionBar, AppBar, Button, ConfirmSheet, ErrorState, EvidenceBadge, Screen, Skeleton, Text, toast, tokens } from '@/shared/design';
import { useBack } from '@/shared/navigation/useBack';
import { formatNumber } from '@/shared/i18n/format';
import { useStrings, useLocale } from '@/shared/i18n';

import { AttachmentList } from './AttachmentList';
import { ComponentsView, CustomFieldsView, DetailsView, Fact } from './details';
import { useDeleteEvent } from '../api/useDeleteEvent';
import { useEventDocument } from '../api/useEventDocument';
import { useTimeline } from '../api/useTimeline';
import { eventTitle } from '../model/eventTypes';
import { useIsLocked } from '../model/lockedEvents';
import type { EventResponse } from '../model/timeline';

function Detail({ vin, event }: { vin: string; event: EventResponse }) {
  const s = useStrings();
  const { locale } = useLocale();
  const errorMessage = useErrorMessage();
  const document = useEventDocument(vin, event.id, `invoice-${event.id}`);

  return (
    <>
      <View style={{ gap: tokens.space['space-2'] }}>
        <Text variant="display" accessibilityRole="header">
          {eventTitle(event, s)}
        </Text>
        <EvidenceBadge evidence={event.evidence} />
      </View>
      <Fact label={s.event.typeLabel} value={s.event.type[event.type]} />
      <Fact label={s.event.date} value={event.date} />
      {event.odometerKm !== null ? <Fact label={s.event.odometer} value={formatNumber(locale, event.odometerKm)} /> : null}
      <Fact label={s.event.cost} value={`${formatNumber(locale, event.costAmount, { maximumFractionDigits: 2, useGrouping: false })} ${event.currency}`} />
      {event.notes ? <Fact label={s.event.notes} value={event.notes} /> : null}
      <Fact label={s.event.sourceLabel} value={s.event.source[event.source]} />
      {event.validFrom ? <Fact label={s.event.check.validFrom} value={event.validFrom} /> : null}
      {event.validUntil ? <Fact label={s.event.check.validUntil} value={event.validUntil} /> : null}
      {event.details ? <DetailsView details={event.details} /> : null}
      <ComponentsView components={event.components} />
      <CustomFieldsView fields={event.customFields} />

      <AttachmentList vin={vin} eventId={event.id} count={event.attachmentCount} />

      {event.documentPresent && event.source === 'SCAN' ? (
        <Button kind="secondary" title={s.event.viewInvoice} loading={document.isPending} onPress={() => document.mutate()} />
      ) : null}
      {document.isError ? (
        <Text color="danger" accessibilityRole="alert">
          {errorMessage(document.error)}
        </Text>
      ) : null}
    </>
  );
}

export function EventDetailScreen({ vin, eventId }: { vin: string; eventId: string }) {
  const s = useStrings();
  const errorMessage = useErrorMessage();
  const router = useRouter();
  const timeline = useTimeline(vin);
  useRefetchOnFocus(timeline.refetch);
  const event = timeline.data?.find((candidate) => candidate.id === eventId);
  const locked = useIsLocked(eventId);
  const remove = useDeleteEvent(vin, eventId);
  const [confirming, setConfirming] = useState(false);
  const back = useBack('/');

  const confirmDelete = () => {
    if (remove.isPending) return;
    remove.mutate(undefined, {
      onSuccess: () => {
        setConfirming(false);
        back();
      },
      onError: (error) => {
        setConfirming(false);
        toast(errorMessage(error));
      },
    });
  };

  return (
    <Screen
      scroll
      header={<AppBar onBack={back} title={s.event.detailTitle} />}
      footer={
        event && !locked ? (
          <ActionBar
            primary={{ title: s.event.edit, onPress: () => router.push(`/vehicles/${vin}/events/${event.id}/edit`) }}
            quiet={{ title: s.event.delete, onPress: () => setConfirming(true), danger: true }}
          />
        ) : undefined
      }
    >
      {event ? (
        <Detail vin={vin} event={event} />
      ) : timeline.data ? (
        <Text accessibilityRole="alert">{s.errors.codes['event-not-found']}</Text>
      ) : timeline.isError ? (
        <ErrorState onRetry={() => void timeline.refetch()} />
      ) : (
        <View accessible accessibilityLabel={s.common.loading} style={{ gap: tokens.space['space-2'] }}>
          <Skeleton height={32} width="70%" />
          <Skeleton height={20} width="50%" />
        </View>
      )}
      <ConfirmSheet
        visible={confirming}
        title={s.event.deleteTitle}
        body={s.event.deleteBody}
        confirmLabel={s.event.deleteConfirm}
        dismissLabel={s.event.deleteKeep}
        danger
        onConfirm={confirmDelete}
        onCancel={() => setConfirming(false)}
      />
    </Screen>
  );
}
