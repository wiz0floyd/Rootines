export type PushReminderDeviceState =
  | "enabled"
  | "ready-off"
  | "local-only"
  | "ios-browser"
  | "blocked"
  | "unsupported";

export interface PushReminderStateInput {
  isSignedIn: boolean;
  hasHousehold: boolean;
  isIosSafariBrowser: boolean;
  isPushSupported: boolean;
  vapidPublicKey: string;
  notificationPermission: NotificationPermission;
  isSubscribed: boolean;
}

export interface BrowserPushSubscriptionKeys {
  endpoint: string;
  p256dh: string;
  auth: string;
}

export function getConfiguredVapidPublicKey(): string {
  const raw = (import.meta as ImportMeta & { env?: Record<string, string | undefined> }).env
    ?.VITE_VAPID_PUBLIC_KEY;
  return typeof raw === "string" ? raw.trim() : "";
}

export function isWebPushSupported(): boolean {
  if (typeof window === "undefined" || typeof navigator === "undefined") return false;
  return (
    "serviceWorker" in navigator &&
    "PushManager" in window &&
    "Notification" in window
  );
}

export function getNotificationPermissionSafe(): NotificationPermission {
  if (typeof window === "undefined" || !("Notification" in window)) {
    return "denied";
  }
  return Notification.permission;
}

export function detectDeviceTimezone(): string {
  try {
    const tz = Intl.DateTimeFormat().resolvedOptions().timeZone;
    return tz && tz.trim().length > 0 ? tz.trim() : "UTC";
  } catch {
    return "UTC";
  }
}

export function detectDeviceLabel(): string {
  if (typeof navigator === "undefined") return "This Device";
  const ua = navigator.userAgent ?? "";
  if (/iPhone/i.test(ua)) return "iPhone";
  if (/iPad/i.test(ua)) return "iPad";
  if (/Android/i.test(ua)) return "Android";
  if (/Mac/i.test(ua)) return "Mac";
  if (/Windows/i.test(ua)) return "Windows";
  return "Web Browser";
}

export function detectPushReminderState(
  input: PushReminderStateInput
): PushReminderDeviceState {
  if (!input.isSignedIn || !input.hasHousehold) {
    return "local-only";
  }
  if (input.isIosSafariBrowser) {
    return "ios-browser";
  }
  if (!input.isPushSupported || input.vapidPublicKey.trim().length === 0) {
    return "unsupported";
  }
  if (input.notificationPermission === "denied") {
    return "blocked";
  }
  if (input.notificationPermission === "granted" && input.isSubscribed) {
    return "enabled";
  }
  return "ready-off";
}

export function urlBase64ToUint8Array(base64String: string): Uint8Array<ArrayBuffer> {
  const padding = "=".repeat((4 - (base64String.length % 4)) % 4);
  const base64 = (base64String + padding).replace(/-/g, "+").replace(/_/g, "/");
  const raw = atob(base64);
  const buffer = new ArrayBuffer(raw.length);
  const output = new Uint8Array(buffer);
  for (let i = 0; i < raw.length; i++) {
    output[i] = raw.charCodeAt(i);
  }
  return output;
}

export function extractStartRoutineParam(search: string): string | null {
  if (!search) return null;
  const params = new URLSearchParams(search);
  const raw = params.get("startRoutine")?.trim() ?? "";
  return raw.length > 0 ? raw : null;
}

export function extractOpenTimerParam(search: string): string | null {
  const raw = new URLSearchParams(search).get("openTimer")?.trim() ?? "";
  return raw.length > 0 ? raw : null;
}

/** Decides how a tapped routine start alert reaches the live timer (AC-RSA7). */
export function resolveOpenTimerAction(
  childId: string,
  activeTimerChildId: string | null,
  liveSessions: Readonly<Record<string, { status: string }>>
): "show" | "resume" | "wait" {
  if (childId === activeTimerChildId) return "show";
  const session = liveSessions[childId];
  return session && session.status !== "finished" ? "resume" : "wait";
}

function arrayBufferToBase64Url(buffer: ArrayBuffer | null): string {
  if (!buffer) return "";
  const bytes = new Uint8Array(buffer);
  let binary = "";
  for (let i = 0; i < bytes.byteLength; i++) {
    binary += String.fromCharCode(bytes[i]!);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

function extractSubscriptionKeys(sub: PushSubscription): BrowserPushSubscriptionKeys | null {
  const json = typeof sub.toJSON === "function" ? sub.toJSON() : null;
  const p256dh = json?.keys?.p256dh ?? arrayBufferToBase64Url(sub.getKey?.("p256dh") ?? null);
  const auth = json?.keys?.auth ?? arrayBufferToBase64Url(sub.getKey?.("auth") ?? null);
  if (!sub.endpoint || !p256dh || !auth) return null;
  return { endpoint: sub.endpoint, p256dh, auth };
}

export async function getExistingBrowserPushSubscription(): Promise<BrowserPushSubscriptionKeys | null> {
  if (!isWebPushSupported()) return null;
  try {
    const registration = await navigator.serviceWorker.ready;
    const sub = await registration.pushManager.getSubscription();
    return sub ? extractSubscriptionKeys(sub) : null;
  } catch {
    return null;
  }
}

export async function subscribeBrowserPush(
  vapidPublicKey: string
): Promise<{ keys: BrowserPushSubscriptionKeys | null; permission: NotificationPermission; error?: string }> {
  if (!isWebPushSupported()) {
    return {
      keys: null,
      permission: "denied",
      error: "This browser does not support background Web Push notifications."
    };
  }
  if (!vapidPublicKey.trim()) {
    return {
      keys: null,
      permission: getNotificationPermissionSafe(),
      error: "Push notifications are not configured for this deployment yet."
    };
  }

  let permission = Notification.permission;
  if (permission === "default") {
    permission = await Notification.requestPermission();
  }
  if (permission !== "granted") {
    return {
      keys: null,
      permission,
      error:
        permission === "denied"
          ? "Notifications are blocked in your browser settings."
          : "Notification permission was not granted."
    };
  }

  const registration = await navigator.serviceWorker.ready;
  let subscription = await registration.pushManager.getSubscription();
  if (!subscription) {
    subscription = await registration.pushManager.subscribe({
      userVisibleOnly: true,
      applicationServerKey: urlBase64ToUint8Array(vapidPublicKey)
    });
  }

  const keys = extractSubscriptionKeys(subscription);
  if (!keys) {
    return {
      keys: null,
      permission,
      error: "Could not read push subscription keys from this browser."
    };
  }
  return { keys, permission };
}

export async function unsubscribeBrowserPush(): Promise<void> {
  if (!isWebPushSupported()) return;
  try {
    const registration = await navigator.serviceWorker.ready;
    const subscription = await registration.pushManager.getSubscription();
    if (subscription) {
      await subscription.unsubscribe();
    }
  } catch {
    // Ignore unsubscribe errors when SW is unavailable
  }
}
