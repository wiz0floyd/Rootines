import { act, renderHook, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { useWakeLock } from "../wakeLock";

interface MockSentinel {
  released: boolean;
  release: ReturnType<typeof vi.fn>;
  addEventListener: ReturnType<typeof vi.fn>;
  removeEventListener: ReturnType<typeof vi.fn>;
  triggerRelease: () => void;
}

function createMockSentinel(): MockSentinel {
  const listeners = new Set<() => void>();
  const sentinel: MockSentinel = {
    released: false,
    release: vi.fn().mockImplementation(async () => {
      if (!sentinel.released) {
        sentinel.released = true;
        listeners.forEach((fn) => fn());
      }
    }),
    addEventListener: vi.fn((event: string, cb: () => void) => {
      if (event === "release") listeners.add(cb);
    }),
    removeEventListener: vi.fn((event: string, cb: () => void) => {
      if (event === "release") listeners.delete(cb);
    }),
    triggerRelease() {
      sentinel.released = true;
      listeners.forEach((fn) => fn());
    }
  };
  return sentinel;
}

describe("useWakeLock", () => {
  const originalWakeLock = (navigator as { wakeLock?: unknown }).wakeLock;
  const originalVisibilityState = Object.getOwnPropertyDescriptor(document, "visibilityState");

  const setVisibility = (state: "visible" | "hidden") => {
    Object.defineProperty(document, "visibilityState", {
      configurable: true,
      get: () => state
    });
    document.dispatchEvent(new Event("visibilitychange"));
  };

  beforeEach(() => {
    Object.defineProperty(document, "visibilityState", {
      configurable: true,
      get: () => "visible"
    });
  });

  afterEach(() => {
    if (originalWakeLock === undefined) {
      delete (navigator as { wakeLock?: unknown }).wakeLock;
    } else {
      Object.defineProperty(navigator, "wakeLock", {
        configurable: true,
        writable: true,
        value: originalWakeLock
      });
    }
    if (originalVisibilityState) {
      Object.defineProperty(document, "visibilityState", originalVisibilityState);
    }
    vi.restoreAllMocks();
  });

  it("reports unsupported cleanly when navigator.wakeLock is absent", () => {
    delete (navigator as { wakeLock?: unknown }).wakeLock;

    const { result } = renderHook(({ active }) => useWakeLock(active), {
      initialProps: { active: true }
    });

    expect(result.current).toEqual({
      supported: false,
      held: false,
      acquisitions: 0,
      lastError: null
    });
  });

  it("acquires when active, tracks release events, and releases cleanly on deactivate and unmount", async () => {
    const sentinels: MockSentinel[] = [];
    const requestSpy = vi.fn().mockImplementation(async () => {
      const s = createMockSentinel();
      sentinels.push(s);
      return s;
    });
    Object.defineProperty(navigator, "wakeLock", {
      configurable: true,
      writable: true,
      value: { request: requestSpy }
    });

    const { result, rerender, unmount } = renderHook(({ active }) => useWakeLock(active), {
      initialProps: { active: false }
    });

    expect(result.current.supported).toBe(true);
    expect(result.current.held).toBe(false);
    expect(requestSpy).not.toHaveBeenCalled();

    rerender({ active: true });
    await waitFor(() => {
      expect(result.current.held).toBe(true);
      expect(result.current.acquisitions).toBe(1);
    });
    expect(requestSpy).toHaveBeenCalledWith("screen");

    // Browser releases sentinel (e.g., tab switch or battery saver)
    act(() => {
      sentinels[0]!.triggerRelease();
    });
    expect(result.current.held).toBe(false);

    // Re-acquires on visibilitychange back to visible
    act(() => {
      setVisibility("hidden");
      setVisibility("visible");
    });
    await waitFor(() => {
      expect(result.current.held).toBe(true);
      expect(result.current.acquisitions).toBe(2);
    });

    // Releases cleanly when deactivated
    rerender({ active: false });
    await waitFor(() => {
      expect(result.current.held).toBe(false);
    });
    expect(sentinels[1]!.release).toHaveBeenCalledTimes(1);

    // Re-activate and ensure unmount releases
    rerender({ active: true });
    await waitFor(() => {
      expect(result.current.acquisitions).toBe(3);
    });
    unmount();
    expect(sentinels[2]!.release).toHaveBeenCalledTimes(1);
  });

  it("releases sentinel immediately if deactivated before pending request() resolves", async () => {
    let resolveRequest!: (s: MockSentinel) => void;
    const requestSpy = vi.fn(
      () =>
        new Promise<MockSentinel>((resolve) => {
          resolveRequest = resolve;
        })
    );
    Object.defineProperty(navigator, "wakeLock", {
      configurable: true,
      writable: true,
      value: { request: requestSpy }
    });

    const { result, rerender } = renderHook(({ active }) => useWakeLock(active), {
      initialProps: { active: true }
    });

    expect(requestSpy).toHaveBeenCalledTimes(1);
    rerender({ active: false });

    const lateSentinel = createMockSentinel();
    await act(async () => {
      resolveRequest(lateSentinel);
      await Promise.resolve();
    });

    expect(lateSentinel.release).toHaveBeenCalledTimes(1);
    expect(result.current.held).toBe(false);
    expect(result.current.acquisitions).toBe(0);
  });

  it("captures request errors without throwing", async () => {
    const requestSpy = vi.fn().mockRejectedValue(new Error("Wake Lock denied"));
    Object.defineProperty(navigator, "wakeLock", {
      configurable: true,
      writable: true,
      value: { request: requestSpy }
    });

    const { result } = renderHook(() => useWakeLock(true));

    await waitFor(() => {
      expect(result.current.lastError).toContain("Wake Lock denied");
    });
    expect(result.current.supported).toBe(true);
    expect(result.current.held).toBe(false);
    expect(result.current.acquisitions).toBe(0);
  });
});
