import type { BrowserPushSubscriptionKeys } from "./pushReminders";

/** Notifications this device has opted in to. */
export interface DevicePushPrefs {
  startReminders: boolean;
  routineStartAlerts: boolean;
}

export type DevicePushKind = keyof DevicePushPrefs;

export const DEVICE_PUSH_OFF: DevicePushPrefs = {
  startReminders: false,
  routineStartAlerts: false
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
  return prefs.startReminders || prefs.routineStartAlerts;
}

/**
 * Flips one notification switch for this device. The browser subscription is created by
 * the first switch turned on and removed with the last one turned off (AC-RSA2).
 */
export async function applyDevicePushToggle(
  current: DevicePushPrefs,
  kind: DevicePushKind,
  deps: DevicePushDeps
): Promise<{ prefs: DevicePushPrefs; error?: string }> {
  const next: DevicePushPrefs = { ...current, [kind]: !current[kind] };

  if (!isAnyDevicePushOn(next)) {
    await deps.unsubscribe();
    await deps.remove();
    return { prefs: next };
  }
  if (isAnyDevicePushOn(current)) {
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
