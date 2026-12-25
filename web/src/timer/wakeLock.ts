import { useEffect, useRef, useState } from "react";

export interface WakeLockState {
  supported: boolean;
  held: boolean;
  acquisitions: number;
  lastError: string | null;
}

interface WakeLockSentinelLike {
  readonly released?: boolean;
  release(): Promise<void>;
  addEventListener(type: "release", listener: () => void): void;
  removeEventListener(type: "release", listener: () => void): void;
}

interface NavigatorWithWakeLock {
  wakeLock?: {
    request(type: "screen"): Promise<WakeLockSentinelLike>;
  };
}

function getWakeLockApi(): NavigatorWithWakeLock["wakeLock"] | null {
  if (typeof navigator === "undefined") return null;
  const api = (navigator as NavigatorWithWakeLock).wakeLock;
  return api && typeof api.request === "function" ? api : null;
}

function releaseSentinelSafely(
  sentinel: WakeLockSentinelLike | null,
  listener: (() => void) | null
): void {
  if (!sentinel) return;
  if (listener) {
    try {
      sentinel.removeEventListener("release", listener);
    } catch {
      // Ignore cleanup errors on stale sentinels.
    }
  }
  try {
    void sentinel.release().catch(() => undefined);
  } catch {
    // Ignore synchronous release errors.
  }
}

/**
 * Acquires Screen Wake Lock while `active` is true, re-acquires on tab visibility return,
 * releases cleanly on deactivation/unmount, and guards against async request races.
 */
export function useWakeLock(active: boolean): WakeLockState {
  const api = getWakeLockApi();
  const supported = api !== null;

  const [state, setState] = useState<WakeLockState>({
    supported,
    held: false,
    acquisitions: 0,
    lastError: null
  });

  const sentinelRef = useRef<WakeLockSentinelLike | null>(null);
  const releaseListenerRef = useRef<(() => void) | null>(null);
  const inFlightRef = useRef(false);
  const mountedRef = useRef(true);

  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
    };
  }, []);

  useEffect(() => {
    const wakeLockApi = getWakeLockApi();

    if (!wakeLockApi) {
      setState((prev) =>
        !prev.supported && !prev.held && prev.acquisitions === 0 && prev.lastError === null
          ? prev
          : { supported: false, held: false, acquisitions: 0, lastError: null }
      );
      return;
    }

    const activeApi = wakeLockApi;

    if (!active) {
      releaseSentinelSafely(sentinelRef.current, releaseListenerRef.current);
      sentinelRef.current = null;
      releaseListenerRef.current = null;
      setState((prev) => ({
        ...prev,
        supported: true,
        held: false
      }));
      return;
    }

    let cancelled = false;
    let pendingRetry = false;

    const acquire = async () => {
      if (cancelled || sentinelRef.current) return;
      if (inFlightRef.current) {
        pendingRetry = true;
        return;
      }
      inFlightRef.current = true;
      try {
        const sentinel = await activeApi.request("screen");
        if (cancelled || !mountedRef.current) {
          releaseSentinelSafely(sentinel, null);
          return;
        }

        const handleRelease = () => {
          if (sentinelRef.current === sentinel) {
            sentinelRef.current = null;
            releaseListenerRef.current = null;
          }
          if (mountedRef.current && !cancelled) {
            setState((prev) => ({ ...prev, supported: true, held: false }));
          }
        };

        sentinel.addEventListener("release", handleRelease);
        sentinelRef.current = sentinel;
        releaseListenerRef.current = handleRelease;
        setState((prev) => ({
          supported: true,
          held: true,
          acquisitions: prev.acquisitions + 1,
          lastError: null
        }));
      } catch (err) {
        if (mountedRef.current && !cancelled) {
          setState((prev) => ({
            ...prev,
            supported: true,
            held: false,
            lastError: err instanceof Error ? err.message : String(err)
          }));
        }
      } finally {
        inFlightRef.current = false;
        if (pendingRetry && !cancelled && mountedRef.current && !sentinelRef.current) {
          pendingRetry = false;
          void acquire();
        }
      }
    };

    const handleVisibilityChange = () => {
      if (typeof document !== "undefined" && document.visibilityState === "visible") {
        void acquire();
      }
    };

    if (typeof document !== "undefined") {
      document.addEventListener("visibilitychange", handleVisibilityChange);
    }
    void acquire();

    return () => {
      cancelled = true;
      pendingRetry = false;
      if (typeof document !== "undefined") {
        document.removeEventListener("visibilitychange", handleVisibilityChange);
      }
      releaseSentinelSafely(sentinelRef.current, releaseListenerRef.current);
      sentinelRef.current = null;
      releaseListenerRef.current = null;
    };
  }, [active]);

  return state;
}
