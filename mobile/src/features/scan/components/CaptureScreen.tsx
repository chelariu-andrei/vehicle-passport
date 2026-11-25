import * as ImagePicker from 'expo-image-picker';
import { useRouter } from 'expo-router';
import { useState } from 'react';
import { Image, Pressable, View } from 'react-native';

import { useActiveCar } from '@/features/vehicle';
import { useErrorMessage } from '@/shared/api';
import { ActionBar, AppBar, Button, EmptyState, ErrorState, Screen, Skeleton, Text, tokens } from '@/shared/design';
import { MAX_PHOTOS } from '@/shared/media';
import { useBack } from '@/shared/navigation/useBack';
import { useStrings } from '@/shared/i18n';

import { PhotoProblem, useUploadScans } from '../api/uploadScans';

type Photo = { uri: string; width: number; height: number };

function PhotoCapture({ vin }: { vin: string }) {
  const s = useStrings();
  const errorMessage = useErrorMessage();
  const router = useRouter();
  const back = useBack('/scans');
  const upload = useUploadScans();
  const [photos, setPhotos] = useState<Photo[]>([]);
  const [notice, setNotice] = useState<string | null>(null);
  const full = photos.length >= MAX_PHOTOS;

  const add = (picked: Photo[]) => {
    const room = MAX_PHOTOS - photos.length;
    setPhotos([...photos, ...picked.slice(0, room)]);
    setNotice(picked.length > room ? s.scans.limit : null);
  };

  const takePhoto = async () => {
    upload.reset();
    if (full) return setNotice(s.scans.limit);
    const permission = await ImagePicker.requestCameraPermissionsAsync();
    if (!permission.granted) return setNotice(s.scans.cameraDenied);
    setNotice(null);
    const result = await ImagePicker.launchCameraAsync({ mediaTypes: ['images'], quality: 1 });
    if (!result.canceled) add(result.assets);
  };

  const choosePhotos = async () => {
    upload.reset();
    if (full) return setNotice(s.scans.limit);
    setNotice(null);
    const result = await ImagePicker.launchImageLibraryAsync({
      mediaTypes: ['images'],
      allowsMultipleSelection: true,
      selectionLimit: MAX_PHOTOS - photos.length,
      orderedSelection: true,
      quality: 1,
    });
    if (!result.canceled) add(result.assets);
  };

  const send = () =>
    upload.mutate(
      { vin, assets: photos },
      {
        onSuccess: () => {
          // Land on the inbox with nothing of the capture flow left to go back to.
          if (router.canDismiss()) router.dismissAll();
          router.replace('/scans');
        },
      },
    );

  const problem = upload.error
    ? upload.error instanceof PhotoProblem
      ? s.scans.badPhoto(upload.error.index + 1)
      : errorMessage(upload.error)
    : null;
  const message = notice ?? problem;

  return (
    <Screen
      scroll
      header={<AppBar onBack={back} />}
      footer={
        photos.length > 0 ? (
          <ActionBar primary={{ title: s.scans.upload(photos.length), loading: upload.isPending, onPress: send }} />
        ) : undefined
      }
    >
      <Text variant="title-lg" accessibilityRole="header">
        {s.scans.onePhoto}
      </Text>
      <Text color="ink-muted">{s.scans.onePhotoBody}</Text>
      <View style={{ gap: tokens.space['space-2'] }}>
        <Button title={s.scans.takePhoto} onPress={() => void takePhoto()} />
        <Button kind="secondary" title={s.scans.choosePhotos} onPress={() => void choosePhotos()} />
      </View>
      {message ? (
        <Text color="danger" accessibilityRole="alert" accessibilityLiveRegion="polite">
          {message}
        </Text>
      ) : null}
      {photos.length > 0 ? (
        <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: tokens.space['space-2'] }}>
          {photos.map((photo, index) => (
            <View key={`${photo.uri}:${index}`}>
              <Image source={{ uri: photo.uri }} style={{ width: 88, height: 112, borderRadius: tokens.radius['radius-md'] }} />
              <Pressable
                accessibilityRole="button"
                accessibilityLabel={s.scans.removePhoto(index + 1)}
                disabled={upload.isPending}
                onPress={() => setPhotos(photos.filter((_, i) => i !== index))}
                style={{ position: 'absolute', top: 0, right: 0, width: 48, height: 48, alignItems: 'center', justifyContent: 'center' }}
              >
                <Text variant="title" color="on-brand" style={{ textShadowColor: '#000', textShadowRadius: 3 }}>
                  {s.scans.removeMark}
                </Text>
              </Pressable>
            </View>
          ))}
        </View>
      ) : null}
    </Screen>
  );
}

/** Capture for one car: the one given, else the active car. With no car it explains that one is needed (P19). */
export function CaptureScreen({ vin }: { vin?: string }) {
  const s = useStrings();
  const router = useRouter();
  const back = useBack('/scans');
  const active = useActiveCar();
  const target = vin ?? active.car?.vin;
  if (target) return <PhotoCapture vin={target} />;

  return (
    <Screen header={<AppBar onBack={back} />}>
      {active.status === 'error' ? (
        <ErrorState onRetry={active.refetch} />
      ) : active.status === 'loading' ? (
        <Skeleton height={96} />
      ) : (
        <EmptyState
          title={s.scans.needCarTitle}
          body={s.scans.needCarBody}
          action={{ title: s.garage.addVehicle, onPress: () => router.replace('/onboarding') }}
        />
      )}
    </Screen>
  );
}
