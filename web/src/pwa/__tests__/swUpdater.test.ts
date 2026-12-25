import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  initServiceWorkerAutoUpdate,
  resetSwUpdaterForTests,
  setSwReloadDeferred
} from "../swUpdater";

interface MockServiceWorkerContainer {
  controller: object | null;
  getRegistration: ReturnType<typeof vi.fn>;
  addEventListener: ReturnType<typeof vi.fn>;
  removeEventListener: ReturnType<typeof vi.fn>;
  dispatchControllerChange: () => void;
}

function createMockSwContainer(initialController: object | null): {
  container: MockServiceWorkerContainer;
  updateMock: ReturnType<typeof vi.fn>;
} {
  const listeners = new Map<string, Set<() => void>>();
  const updateMock = vi.fn().mockResolvedValue(undefined);
  const container: MockServiceWorkerContainer = {
    controller: initialController,
    getRegistration: vi.fn().mockResolvedValue({ update: updateMock }),
    addEventListener: vi.fn((type: string, cb: () => void) => {
      if (!listeners.has(type)) listeners.set(type, new Set());
      listeners.get(type)!.add(cb);
    }),
    removeEventListener: vi.fn((type: string, cb: () => void) => {
      listeners.get(type)?.delete(cb);
    }),
    dispatchControllerChange() {
      for (const cb of listeners.get("controllerchange") ?? []) {
        cb();
      }
    }
  };
  return { container, updateMock };
}

describe("swUpdater — automatic PWA Service Worker refresh", () => {
  beforeEach(() => {
    resetSwUpdaterForTests();
    vi.useFakeTimers();
    vi.setSystemTime(new Date("2026-12-25T18:00:00.000Z"));
  });

  afterEach(() => {
    resetSwUpdaterForTests();
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  it("does not reload on first-ever Service Worker install when there was no prior controller", () => {
    const { container } = createMockSwContainer(null);
    const reload = vi.fn();
    const cleanup = initServiceWorkerAutoUpdate({
      serviceWorker: container as unknown as ServiceWorkerContainer,
      reload
    });

    container.controller = { scriptURL: "/sw.js" };
    container.dispatchControllerChange();

    expect(reload).not.toHaveBeenCalled();
    cleanup();
  });

  it("reloads exactly once when a new Service Worker replaces an existing controller", () => {
    const { container } = createMockSwContainer({ scriptURL: "/sw.js" });
    const reload = vi.fn();
    const cleanup = initServiceWorkerAutoUpdate({
      serviceWorker: container as unknown as ServiceWorkerContainer,
      reload
    });

    container.dispatchControllerChange();
    container.dispatchControllerChange();

    expect(reload).toHaveBeenCalledTimes(1);
    cleanup();
  });

  it("defers reload while an active timer is running and reloads once deferred mode ends", () => {
    const { container } = createMockSwContainer({ scriptURL: "/sw.js" });
    const reload = vi.fn();
    const cleanup = initServiceWorkerAutoUpdate({
      serviceWorker: container as unknown as ServiceWorkerContainer,
      reload
    });

    setSwReloadDeferred(true);
    container.dispatchControllerChange();
    expect(reload).not.toHaveBeenCalled();

    setSwReloadDeferred(false);
    expect(reload).toHaveBeenCalledTimes(1);

    // Calling setSwReloadDeferred(false) again never triggers a second reload
    setSwReloadDeferred(false);
    expect(reload).toHaveBeenCalledTimes(1);
    cleanup();
  });

  it("checks registration.update() on startup, throttled visibilitychange, and online events", async () => {
    const { container, updateMock } = createMockSwContainer({ scriptURL: "/sw.js" });
    const reload = vi.fn();
    const cleanup = initServiceWorkerAutoUpdate({
      serviceWorker: container as unknown as ServiceWorkerContainer,
      reload
    });

    // Startup update check
    await vi.advanceTimersByTimeAsync(0);
    expect(updateMock).toHaveBeenCalledTimes(1);

    // Immediate visibilitychange within 60s throttle window is skipped
    Object.defineProperty(document, "visibilityState", {
      value: "visible",
      configurable: true
    });
    document.dispatchEvent(new Event("visibilitychange"));
    await vi.advanceTimersByTimeAsync(0);
    expect(updateMock).toHaveBeenCalledTimes(1);

    // After 61s, visibilitychange triggers update check
    vi.advanceTimersByTime(61_000);
    document.dispatchEvent(new Event("visibilitychange"));
    await vi.advanceTimersByTimeAsync(0);
    expect(updateMock).toHaveBeenCalledTimes(2);

    // Coming back online triggers update check after throttle window
    vi.advanceTimersByTime(61_000);
    window.dispatchEvent(new Event("online"));
    await vi.advanceTimersByTimeAsync(0);
    expect(updateMock).toHaveBeenCalledTimes(3);

    cleanup();
  });

  it("degrades gracefully when serviceWorker is unavailable or update() rejects offline", async () => {
    const noSwCleanup = initServiceWorkerAutoUpdate({
      serviceWorker: undefined,
      reload: vi.fn()
    });
    expect(() => noSwCleanup()).not.toThrow();

    const { container, updateMock } = createMockSwContainer({ scriptURL: "/sw.js" });
    updateMock.mockRejectedValueOnce(new Error("Offline"));
    const cleanup = initServiceWorkerAutoUpdate({
      serviceWorker: container as unknown as ServiceWorkerContainer,
      reload: vi.fn()
    });

    await expect(vi.advanceTimersByTimeAsync(0)).resolves.not.toThrow();
    cleanup();
  });
});
