import { useEffect, useMemo, useRef, useState } from 'react';
import { router } from 'expo-router';
import { AccessibilityInfo, Keyboard, Platform, Pressable, useWindowDimensions, View } from 'react-native';

import { formatLocalDate, maxEventDate } from '@/features/event';
import { useVehicle } from '@/features/vehicle';
import { useErrorMessage, isApiError, useIsOnline } from '@/shared/api';
import type { components } from '@/shared/api/generated/schema';
import { ActionBar, AppBar, ConfirmSheet, ErrorState, FilterChip, Icon, Screen, Skeleton, Text, toast, tokens, useTheme } from '@/shared/design';
import { useLocale, useStrings } from '@/shared/i18n';
import { useBack } from '@/shared/navigation/useBack';

import { useAddFuelEntry } from '../api/useAddFuelEntry';
import { useDeleteFuelEntry } from '../api/useDeleteFuelEntry';
import { useFuelEntries, type FuelEntry } from '../api/useFuelEntries';
import { useFuelStats } from '../api/useFuelStats';
import { useUpdateFuelEntry } from '../api/useUpdateFuelEntry';
import type { StatsPoint } from '../model/chartData';
import { oldestFirst } from '../model/fuelCard';
import { formOfEntry, fuelTypeChoice, initialForm } from '../model/fuelDefaults';
import { formatConsumption, formatKm } from '../model/fuelDisplay';
import { amountText, computedAmount, editAmount, editOdometer, nextAmount, shownAmount, toFuelEntryRequest, typeOnPad, validateFuelForm } from '../model/fuelForm';
import type { AmountField, FuelFormState, PadKey } from '../model/fuelForm';
import { suggestOdometer } from '../model/odometerSuggestion';
import { DateChip } from './DateChip';
import { FillUpDetailsSheet } from './FillUpDetailsSheet';
import { NumberPad } from './NumberPad';
import { OdometerRow } from './OdometerRow';
import { ReceiptCard } from './ReceiptCard';
import { SavedSheet } from './SavedSheet';
import { TankGauge } from './TankGauge';

type VehicleFuel = components['schemas']['FuelType'];
type FuelEntryResponse = components['schemas']['FuelEntryResponse'];

/** Windows shorter than this get the compact receipt and 44 pt keys (spec 4.12). */
const COMPACT_HEIGHT = 700;

/** A query that has an answer, or has given up for now (failed, or paused offline). */
const settled = (q: { isPending: boolean; fetchStatus: string }) => !q.isPending || q.fetchStatus !== 'fetching';

/** The rows under the gauge: the odometer and the optional details, in one card. */
function RowsCard({ children }: { children: React.ReactNode }) {
  const { colors } = useTheme();
  return (
    <View style={{ backgroundColor: colors.surface, borderWidth: 1, borderColor: colors.line, borderRadius: tokens.radius['radius-lg'], overflow: 'hidden' }}>
      {children}
    </View>
  );
}

/** The optional details. A problem in them (the currency) shows here too, so a disabled Save always has a visible reason. */
function DetailsRow({ problem, onPress }: { problem?: string; onPress(): void }) {
  const str = useStrings();
  const f = str.fuelLog.form;
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={f.details}
      accessibilityHint={problem ?? f.optional}
      onPress={onPress}
      style={{
        minHeight: 60,
        flexDirection: 'row',
        flexWrap: 'wrap',
        alignItems: 'center',
        columnGap: tokens.space['space-3'],
        paddingHorizontal: tokens.space['space-4'],
        paddingVertical: tokens.space['space-2'],
      }}
    >
      <Icon name="plus" size={22} color="ink-muted" />
      <View style={{ flexGrow: 1, flexShrink: 1, flexBasis: 140 }}>
        <Text variant="label">{f.details}</Text>
        {problem ? (
          <Text variant="caption" color="danger">
            {problem}
          </Text>
        ) : null}
      </View>
      {problem ? null : (
        <Text variant="body" color="ink-muted">
          {f.optional}
        </Text>
      )}
      <Icon name="chevron" size={18} color="ink-muted" />
    </Pressable>
  );
}

type FormProps = {
  vin: string;
  vehicleFuel: VehicleFuel;
  carLine: string | undefined;
  initial: FuelFormState;
  original: FuelEntry | null;
  /** The last known reading (stats, includes records); null when editing, where it would count the edited entry. */
  lastKm: number | null;
  /** The car's fill-ups with a reading, oldest first, for the odometer suggestion. */
  points: StatsPoint[];
  /** Loaded fill-ups, newest first, for the shortcut chips. */
  recent: FuelEntryResponse[];
  today: string;
};

function Form({ vin, vehicleFuel, carLine, initial, original, lastKm, points, recent, today }: FormProps) {
  const str = useStrings();
  const f = str.fuelLog.form;
  const errorMessage = useErrorMessage();
  const { locale } = useLocale();
  const online = useIsOnline();
  const { height } = useWindowDimensions();
  const compact = height < COMPACT_HEIGHT;
  const back = useBack(`/vehicles/${vin}/fuel` as never);
  const add = useAddFuelEntry(vin);
  const update = useUpdateFuelEntry(vin, original?.id ?? '');
  const remove = useDeleteFuelEntry(vin, original?.id ?? '');
  const save = original ? update : add;
  const maxDate = useMemo(() => maxEventDate(new Date()), []);

  const [state, setState] = useState(initial);
  // A new fill-up opens typing what was paid; an edit opens ready to save.
  const [pad, setPad] = useState<AmountField | null>(original ? null : 'total');
  const [odometerOpen, setOdometerOpen] = useState(false);
  const [odometerBlurred, setOdometerBlurred] = useState(false);
  /** The suggestion the user tapped, so a date that no longer supports it can take it back. */
  const [acceptedSuggestion, setAcceptedSuggestion] = useState<number | null>(null);
  const [detailsOpen, setDetailsOpen] = useState(false);
  /** The amount a shortcut chip just filled: the first pad key on it replaces it. */
  const [fresh, setFresh] = useState<AmountField | null>(null);
  const [askingLarge, setAskingLarge] = useState(false);
  const [confirmedLarge, setConfirmedLarge] = useState<string | null>(null);
  const [deleting, setDeleting] = useState(false);
  const [savedEntry, setSavedEntry] = useState<{ entry: FuelEntryResponse; kmSince: number | null } | null>(null);
  const sending = useRef(false);

  const isElectric = state.fuelType === 'ELECTRIC';
  const check = validateFuelForm(state, { lastKm, isElectric });
  const valid = Object.keys(check.errors).length === 0;
  const choice = fuelTypeChoice(vehicleFuel);
  const computed = computedAmount(state);
  const suggestion = original ? null : suggestOdometer({ lastOdometerKm: lastKm, points, date: state.date });
  const last = recent.find((e) => e.fuelType === state.fuelType) ?? null;
  const next = pad ? nextAmount(state, pad) : null;

  // Editing clears a settled server error. A request in flight is never reset: that would detach its callbacks.
  const change = (edit: (s: FuelFormState) => FuelFormState) => {
    if (save.isError) save.reset();
    setState(edit);
  };
  const set = <K extends keyof FuelFormState>(key: K) => (value: FuelFormState[K]) => change((s) => ({ ...s, [key]: value }));
  const amountLabel = (field: AmountField) =>
    field === 'total' ? f.youPaid : field === 'quantity' ? (isElectric ? f.kwh : f.litres) : isElectric ? f.pricePerKwh : f.pricePerLitre;

  /** The pad, the odometer field and the sheets take turns: opening one closes the pad and the odometer field. */
  const elsewhere = () => {
    setPad(null);
    setOdometerOpen(false);
  };
  const pickAmount = (field: AmountField) => {
    Keyboard.dismiss();
    setOdometerOpen(false);
    setPad(field);
  };
  /** Amounts reach screen readers as they change (Android reads the live regions on the receipt by itself). */
  const announce = (before: FuelFormState, after: FuelFormState, field: AmountField) => {
    if (Platform.OS !== 'ios') return;
    const value = after[field];
    AccessibilityInfo.announceForAccessibility(f.announce(amountLabel(field), value === '' ? '0' : value));
    const worked = computedAmount(after);
    if (worked && worked !== field && after[worked] !== '' && shownAmount(after, worked) !== shownAmount(before, worked)) {
      AccessibilityInfo.announceForAccessibility(f.announceWorkedOut(amountLabel(worked), shownAmount(after, worked)));
    }
  };
  const apply = (after: FuelFormState, field: AmountField) => {
    announce(state, after, field);
    change(() => after);
  };
  const pressKey = (key: PadKey) => {
    if (!pad) return;
    apply(typeOnPad(state, pad, key, fresh === pad), pad);
    setFresh(null);
  };
  const nextLabel = next === null ? f.padDone : next === 'quantity' ? (isElectric ? f.next.kwh : f.next.litres) : next === 'unitPrice' ? f.next.price : f.next.total;
  /** A shortcut chip: the remembered amount goes in, and the next key on it starts over. */
  const fill = (field: AmountField, n: number) => {
    apply(editAmount(state, field, amountText(n, field)), field);
    setFresh(field);
  };

  const acceptReading = (km: number) => {
    elsewhere();
    setAcceptedSuggestion(km);
    change((s) => ({ ...s, odometerKm: String(km), odometerAccepted: true }));
  };
  const typeReading = (raw: string) => {
    setAcceptedSuggestion(null);
    change((s) => editOdometer(s, raw));
  };
  // A backdated fill-up loses the suggestion (spec 4.10); one already accepted goes with it, so a real reading is typed.
  const changeDate = (date: string) => {
    const still = original ? null : suggestOdometer({ lastOdometerKm: lastKm, points, date });
    const drop = acceptedSuggestion !== null && still?.km !== acceptedSuggestion;
    if (drop) setAcceptedSuggestion(null);
    change((s) => (drop ? { ...s, date, odometerKm: '', odometerAccepted: false } : { ...s, date }));
  };
  const switchFuel = () => {
    const at = state.fuelType === null ? -1 : choice.options.indexOf(state.fuelType);
    set('fuelType')(choice.options[(at + 1) % choice.options.length]);
  };

  /** The one place a successful save lands. */
  const onSaved = (saved: FuelEntryResponse, previousKm: number | null) => {
    if (original) {
      const consumption = saved.consumption ?? null;
      toast(consumption === null ? f.saved : f.savedWithConsumption(formatConsumption(consumption, saved.fuelType, locale)));
      back();
      return;
    }
    // An add lands on the saved sheet; Done goes back to where the flow started.
    const km = previousKm === null ? null : saved.odometerKm - previousKm;
    setSavedEntry({ entry: saved, kmSince: km !== null && km > 0 ? km : null });
  };
  const send = () => {
    if (sending.current) return;
    sending.current = true;
    // The reading of the fill-up before this one, read now: the refetch after the save moves the stats on.
    const previousKm = points.length > 0 ? points[points.length - 1].odometerKm : null;
    save.mutate(toFuelEntryRequest(state), {
      onSuccess: (saved) => onSaved(saved, previousKm),
      onError: () => {
        sending.current = false;
      },
    });
  };
  const submit = () => {
    if (!valid || !online) return;
    if (check.confirmLargeQuantity && confirmedLarge !== state.quantity) return setAskingLarge(true);
    send();
  };
  const confirmLarge = () => {
    setConfirmedLarge(state.quantity);
    setAskingLarge(false);
    send();
  };
  const confirmDelete = () => {
    setDeleting(false);
    if (remove.isPending) return;
    remove.mutate(undefined, {
      onSuccess: () => {
        toast(f.deleted);
        back();
      },
      onError: (error) => toast(errorMessage(error)),
    });
  };

  const odometerRefused = isApiError(save.error, 'odometer-inconsistent');
  const saveProblem = !save.isError || odometerRefused
    ? null
    : isApiError(save.error, 'invalid-fuel-entry')
      ? f.invalidEntry
      : isApiError(save.error, 'fuel-entry-not-found')
        ? f.notFound
        : errorMessage(save.error);
  const odometerCode = odometerBlurred ? check.errors.odometerKm : undefined;
  const odometerError = odometerRefused ? f.odometerInconsistent : odometerCode === 'required' ? f.required : odometerCode === 'invalid' ? f.invalid : undefined;
  const currencyCode = check.errors.currency;
  const currencyProblem = currencyCode === 'required' ? f.required : currencyCode === 'invalid' ? f.invalid : undefined;
  const unitShort = isElectric ? 'kWh' : 'L';

  return (
    <Screen
      scroll
      header={
        <AppBar
          onBack={back}
          title={original ? str.fuelLog.edit : str.fuelLog.addFuel}
          subtitle={carLine}
          right={<DateChip date={state.date} today={today} maxDate={maxDate} onOpen={elsewhere} onChange={changeDate} />}
        />
      }
      footer={
        pad ? (
          <NumberPad onKey={pressKey} onNext={() => setPad(next)} nextLabel={nextLabel} compact={compact} />
        ) : (
          <ActionBar
            primary={{ title: f.save, onPress: submit, loading: save.isPending, disabled: !valid || !online }}
            quiet={original ? { title: f.delete, danger: true, onPress: () => setDeleting(true), disabled: !online || remove.isPending } : undefined}
          />
        )
      }
    >
      <ReceiptCard
        shown={{ total: shownAmount(state, 'total'), quantity: shownAmount(state, 'quantity'), unitPrice: shownAmount(state, 'unitPrice') }}
        computed={computed}
        active={pad}
        currency={state.currency}
        isElectric={isElectric}
        fuelName={state.fuelType ? str.fuelLog.type[state.fuelType] : null}
        onSwitchFuel={choice.options.length > 1 ? switchFuel : undefined}
        onPick={pickAmount}
        compact={compact}
      />
      {pad ? (
        <>
          <Text color="ink-muted">{f.anyTwo}</Text>
          {last ? (
            <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: tokens.space['space-2'] }}>
              <FilterChip label={f.sameAsLast(last.total.toFixed(2))} active={false} onPress={() => fill('total', last.total)} />
              <FilterChip label={f.lastPrice(last.unitPrice.toFixed(2), unitShort)} active={false} onPress={() => fill('unitPrice', last.unitPrice)} />
            </View>
          ) : null}
        </>
      ) : null}
      <TankGauge
        full={state.fullTank}
        onChange={(full) => {
          elsewhere();
          set('fullTank')(full);
        }}
      />
      <RowsCard>
        <OdometerRow
          value={state.odometerKm}
          accepted={state.odometerAccepted}
          suggestion={suggestion}
          editing={odometerOpen}
          onEdit={() => {
            setPad(null);
            setOdometerOpen(true);
          }}
          onChangeText={typeReading}
          onBlur={() => setOdometerBlurred(true)}
          onAccept={acceptReading}
          error={odometerError}
          helper={check.hints.odometer && lastKm !== null ? f.belowLast(formatKm(lastKm)) : undefined}
        />
        <Divider />
        <DetailsRow
          problem={currencyProblem ? f.detailsProblem(f.currency, currencyProblem) : undefined}
          onPress={() => {
            elsewhere();
            setDetailsOpen(true);
          }}
        />
      </RowsCard>

      {saveProblem ? (
        <Text color="danger" accessibilityRole="alert">
          {saveProblem}
        </Text>
      ) : null}

      <FillUpDetailsSheet
        visible={detailsOpen}
        details={state}
        isElectric={isElectric}
        currencyError={currencyProblem}
        onChange={(patch) => change((s) => ({ ...s, ...patch }))}
        onClose={() => setDetailsOpen(false)}
      />
      {savedEntry ? (
        <SavedSheet
          vin={vin}
          saved={savedEntry.entry}
          kmSince={savedEntry.kmSince}
          today={today}
          onDone={back}
          onHistory={() => router.dismissTo(`/vehicles/${vin}/fuel` as never)}
        />
      ) : null}
      <ConfirmSheet
        visible={askingLarge}
        title={f.largeTitle}
        body={f.largeBody(`${state.quantity} ${unitShort}`)}
        confirmLabel={f.largeConfirm}
        dismissLabel={f.largeBack}
        onConfirm={confirmLarge}
        onCancel={() => setAskingLarge(false)}
      />
      <ConfirmSheet
        visible={deleting}
        title={f.deleteTitle}
        body={f.deleteBody}
        confirmLabel={f.deleteConfirm}
        dismissLabel={f.deleteKeep}
        danger
        onConfirm={confirmDelete}
        onCancel={() => setDeleting(false)}
      />
    </Screen>
  );
}

function Divider() {
  const { colors } = useTheme();
  return <View style={{ height: 1, backgroundColor: colors.line, marginLeft: tokens.space['space-4'] + 22 + tokens.space['space-3'] }} />;
}

type Props = {
  vin: string;
  /** Edits this fill-up; without, adds one. */
  entryId?: string;
  /** The car's fuel; undefined while the car loads. */
  vehicleFuel: VehicleFuel | undefined;
  vehicleFailed: boolean;
  onRetryVehicle(): void;
};

/**
 * Adds a fill-up, or with `entryId` edits one. A new one starts with the last entry's currency and station and offers an
 * odometer reading from the car's history; an edited one is found in the loaded history (there is no single-entry read),
 * paging on until it turns up.
 */
export function FuelFormScreen({ vin, entryId, vehicleFuel, vehicleFailed, onRetryVehicle }: Props) {
  const str = useStrings();
  const f = str.fuelLog.form;
  const back = useBack(`/vehicles/${vin}/fuel` as never);
  const vehicle = useVehicle(vin).data;
  const stats = useFuelStats(vin, 'all');
  const entries = useFuelEntries(vin);
  const today = useMemo(() => formatLocalDate(new Date()), []);
  const original = entryId === undefined ? undefined : entries.data?.find((e) => e.id === entryId);
  const searching = entryId !== undefined && original === undefined && entries.hasNextPage && !entries.isFetchingNextPage;
  const { fetchNextPage } = entries;
  useEffect(() => {
    if (searching) void fetchNextPage();
  }, [searching, fetchNextPage]);
  const carLine = vehicle ? [`${vehicle.make} ${vehicle.model}`, vehicle.plate].filter(Boolean).join(' · ') : undefined;
  // Every fuel's fill-ups: the km between them belong to the car, not to one fuel.
  const points = useMemo(() => oldestFirst((stats.data?.byFuelType ?? []).flatMap((t) => t.points)), [stats.data]);

  let body: React.ReactElement;
  if (vehicleFuel !== undefined && entryId === undefined && settled(stats) && settled(entries)) {
    const recent = entries.data ?? [];
    const initial = initialForm({ vehicleFuel, lastEntry: recent[0] ?? null, today });
    const lastKm = stats.data?.lastOdometerKm ?? null;
    return <Form vin={vin} vehicleFuel={vehicleFuel} carLine={carLine} initial={initial} original={null} lastKm={lastKm} points={points} recent={recent} today={today} />;
  }
  if (vehicleFuel !== undefined && original) {
    // The last known km counts this very entry, so it says nothing about the edited reading.
    return <Form vin={vin} vehicleFuel={vehicleFuel} carLine={carLine} initial={formOfEntry(original)} original={original} lastKm={null} points={[]} recent={[]} today={today} />;
  }
  if (vehicleFuel === undefined && vehicleFailed) {
    body = <ErrorState onRetry={onRetryVehicle} />;
  } else if (entryId !== undefined && entries.data && !entries.hasNextPage) {
    body = <Text accessibilityRole="alert">{f.notFound}</Text>;
  } else if (entries.isError && !entries.data) {
    body = <ErrorState title={str.fuelLog.loadError} onRetry={() => void entries.refetch()} />;
  } else {
    body = (
      <View accessible accessibilityLabel={str.common.loading} style={{ gap: tokens.space['space-4'] }}>
        {[0, 1, 2, 3].map((i) => <Skeleton key={i} height={48} />)}
      </View>
    );
  }
  return <Screen header={<AppBar onBack={back} title={entryId === undefined ? str.fuelLog.addFuel : str.fuelLog.edit} />}>{body}</Screen>;
}
