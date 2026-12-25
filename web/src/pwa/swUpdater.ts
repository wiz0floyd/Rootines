const UPDATE_CHECK_THROTTLE_MS = 60_000;

export interface ServiceWorkerAutoUpdateOptions {
  serviceWorker?: ServiceWorkerContainer;
  reload?: () => void;
  minUpdateIntervalMs?: number;
}

let reloadDeferred = false;
let pendingReloadFn: (() => void) | null = null;
let reloadTriggered = false;

function triggerReloadOnce(reloadFn: () => void): void {
  if (reloadTriggered) return;
  reloadTriggered = true;
  pendingReloadFn = null;
  reloadFn();
}

/**
 * Defers automatic Service Worker reload while a sensitive foreground flow
 * (such as an active routine timer) is open, then reloads immediately once
 * cleared if an updated Service Worker took control in the meantime.
 */
export function setSwReloadDeferred(deferred: boolean): void {
  reloadDeferred = deferred;
  if (!deferred && pendingReloadFn) {
    triggerReloadOnce(pendingReloadFn);
  }
}

export function resetSwUpdaterForTests(): void {
  reloadDeferred = false;
  pendingReloadFn = null;
  reloadTriggered = false;
}

/**
 * Keeps installed PWAs and open browser tabs fresh after new deployments:
 * - Proactively calls `registration.update()` on startup, on `visibilitychange`
 *   when returning to the app (throttled), and on `online`.
 * - Reloads once when a new Service Worker replaces an existing controller
 *   (skipping the very first install so fresh visitors never flash-reload, and
 *   deferring while an active timer is open).
 */
export function initServiceWorkerAutoUpdate(
  options: ServiceWorkerAutoUpdateOptions = {}
): () => void {
  const sw =
    "serviceWorker" in options
      ? options.serviceWorker
      : typeof navigator !== "undefined" && "serviceWorker" in navigator
        ? navigator.serviceWorker
        : undefined;

  if (!sw) {
    return () => {};
  }

  const reloadFn =
    options.reload ??
    (() => {
      if (typeof window !== "undefined") {
        window.location.reload();
      }
    });
  const minIntervalMs = options.minUpdateIntervalMs ?? UPDATE_CHECK_THROTTLE_MS;

  let hadController = Boolean(sw.controller);
  let lastUpdateCheckAt = -Infinity;

  const checkForUpdate = () => {
    const now = Date.now();
    if (now - lastUpdateCheckAt < minIntervalMs) return;
    lastUpdateCheckAt = now;
    if (typeof sw.getRegistration !== "function") return;
    void sw
      .getRegistration()
      .then((registration) => registration?.update())
      .catch(() => {
        // Ignore offline/network errors during background SW update checks.
      });
  };

  const handleControllerChange = () => {
    if (!hadController) {
      hadController = true;
      return;
    }
    if (reloadTriggered) return;
    if (reloadDeferred) {
      pendingReloadFn = reloadFn;
      return;
    }
    triggerReloadOnce(reloadFn);
  };

  const handleVisibilityChange = () => {
    if (typeof document !== "undefined" && document.visibilityState === "visible") {
      checkForUpdate();
    }
  };

  const handleOnline = () => {
    checkForUpdate();
  };

  sw.addEventListener("controllerchange", handleControllerChange);
  if (typeof document !== "undefined") {
    document.addEventListener("visibilitychange", handleVisibilityChange);
  }
  if (typeof window !== "undefined") {
    window.addEventListener("online", handleOnline);
  }

  // Trigger an initial background check so returning tabs pick up new builds immediately.
  checkForUpdate();

  return () => {
    sw.removeEventListener("controllerchange", handleControllerChange);
    if (typeof document !== "undefined") {
      document.removeEventListener("visibilitychange", handleVisibilityChange);
    }
    if (typeof window !== "undefined") {
      window.removeEventListener("online", handleOnline);
    }
  };
}
