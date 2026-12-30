import type { BrowserPushSubscriptionKeys } from "./pushReminders";

/** Notifications this device has opted in to. */
export interface DevicePushPrefs {
  startReminders: boolean;
  /** "Follow Other Devices": the start alert, then silent step updates. */
  routineStartAlerts: boolean;
  /** Also works without an account, so the switch itself is kept on the device. */
  showCurrentStep: boolean;
  stepOvertime: boolean;
}

export type DevicePushKind = keyof DevicePushPrefs;

export const DEVICE_PUSH_OFF: DevicePushPrefs = {
  startReminders: false,
  routineStartAlerts: false,
  showCurrentStep: false,
  stepOvertime: false
};

export interface DevicePushDeps {
  subscribe(): Promise<{
    keys: BrowserPushSubscriptionKeys | null;
    permission: NotificationPermission;
    error?: string;
  }>;
  unsubscribe(): Promise<void>;
  save(keys: BrowserPushSubscriptionKeys, prefs: DevicePushPrefs): Promise<void>;
  update(prefs: DevicePushPrefs): Promise<void>;
  remove(): Promise<void>;
}

export function isAnyDevicePushOn(prefs: DevicePushPrefs): boolean {
  return Object.values(prefs).some(Boolean);
}

/**
 * Flips one notification switch for this device. The browser subscription is created by
 * the first switch turned on and removed with the last one turned off (AC-RSA2).
 * `isSubscribed` can be false with a switch on: Show Current Step may predate sign-in.
 */
export async function applyDevicePushToggle(
  current: DevicePushPrefs,
  kind: DevicePushKind,
  deps: DevicePushDeps,
  isSubscribed: boolean = isAnyDevicePushOn(current)
): Promise<{ prefs: DevicePushPrefs; error?: string }> {
  const next: DevicePushPrefs = { ...current, [kind]: !current[kind] };

  if (!isAnyDevicePushOn(next)) {
    await deps.unsubscribe();
    await deps.remove();
    return { prefs: next };
  }
  if (isSubscribed) {
    await deps.update(next);
    return { prefs: next };
  }

  const result = await deps.subscribe();
  if (!result.keys) {
    return {
      prefs: current,
      error: result.error ?? "Could not turn on notifications on this device."
    };
  }
  await deps.save(result.keys, next);
  return { prefs: next };
}
