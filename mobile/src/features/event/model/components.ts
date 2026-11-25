import type { components } from '@/shared/api/generated/schema';
import type { IconName } from '@/shared/design';
import type { Strings } from '@/shared/i18n';

export type Component = components['schemas']['Component'];

/** Display order of the component chips. */
export const COMPONENTS: readonly Component[] = [
  'ENGINE',
  'TRANSMISSION',
  'BRAKES',
  'SUSPENSION',
  'STEERING',
  'TIRES_WHEELS',
  'ELECTRICAL',
  'CLIMATE',
  'BODY',
  'EXHAUST',
  'INTERIOR',
  'FLUIDS',
  'OTHER',
];

/** A missing component fails to compile. */
export const COMPONENT_CONFIG: Record<Component, { icon: IconName; label: (s: Strings) => string }> = {
  ENGINE: { icon: 'wrench', label: (s) => s.event.component.ENGINE },
  TRANSMISSION: { icon: 'rotate', label: (s) => s.event.component.TRANSMISSION },
  BRAKES: { icon: 'alert', label: (s) => s.event.component.BRAKES },
  SUSPENSION: { icon: 'down', label: (s) => s.event.component.SUSPENSION },
  STEERING: { icon: 'wheel', label: (s) => s.event.component.STEERING },
  TIRES_WHEELS: { icon: 'wheel', label: (s) => s.event.component.TIRES_WHEELS },
  ELECTRICAL: { icon: 'scan', label: (s) => s.event.component.ELECTRICAL },
  CLIMATE: { icon: 'sparkle', label: (s) => s.event.component.CLIMATE },
  BODY: { icon: 'car', label: (s) => s.event.component.BODY },
  EXHAUST: { icon: 'road', label: (s) => s.event.component.EXHAUST },
  INTERIOR: { icon: 'user', label: (s) => s.event.component.INTERIOR },
  FLUIDS: { icon: 'paint', label: (s) => s.event.component.FLUIDS },
  OTHER: { icon: 'more', label: (s) => s.event.component.OTHER },
};
