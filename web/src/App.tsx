import { useCallback, useEffect, useRef, useState } from "react";
import { APP_IDENTITY, type LiveRoutineSession, type Routine } from "@rootines/domain";
import { playCue, unlockAudioContext } from "./audio/chimeAudioEngine";
import { vault } from "./data/indexedDbVault";
import { RoutineStoreProvider, useRoutineStore } from "./data/routineStore";
import { DrawingSpaceScreen, SketchCanvasModal } from "./features/drawing";
import { HomeScreen } from "./features/home";
import { ParentGateModal, ParentsCornerScreen } from "./features/parents";
import { ActiveTimerScreen } from "./features/timer";
import { useTheme } from "./theme/useTheme";
import { SketchbookBackdrop } from "./components/SketchbookBackdrop";
import { setSwReloadDeferred } from "./pwa/swUpdater";
import {
  adoptRemoteLiveSession,
  startRoutineRun,
  tickActiveTimer,
  toLiveRoutineSession,
  type ActiveTimerState
} from "./timer/timerEngine";

type AppView = "home" | "timer" | "drawing" | "parents";

interface BeforeInstallPromptEvent extends Event {
  prompt(): Promise<void>;
  userChoice: Promise<{ outcome: "accepted" | "dismissed" }>;
}

const INSTALL_DISMISSED_KEY = "rootines.installDismissed";

function isRunningStandalone(): boolean {
  if (typeof window === "undefined") return false;
  const nav = window.navigator as Navigator & { standalone?: boolean };
  return (
    window.matchMedia?.("(display-mode: standalone)").matches === true ||
    nav.standalone === true
  );
}

function isIosSafariBrowser(): boolean {
  if (typeof window === "undefined" || isRunningStandalone()) return false;
  const ua = window.navigator.userAgent ?? "";
  const isIosDevice =
    /iPad|iPhone|iPod/i.test(ua) ||
    (window.navigator.platform === "MacIntel" && window.navigator.maxTouchPoints > 1);
  if (!isIosDevice) return false;
  const isOtherIosBrowser = /CriOS|FxiOS|OPiOS|EdgiOS/i.test(ua);
  return !isOtherIosBrowser && /Safari/i.test(ua);
}

function readInstallDismissed(): boolean {
  if (isRunningStandalone()) return true;
  if (typeof window === "undefined") return false;
  try {
    return window.localStorage.getItem(INSTALL_DISMISSED_KEY) === "true";
  } catch {
    return false;
  }
}

function writeInstallDismissed(): void {
  if (typeof window === "undefined") return;
  try {
    window.localStorage.setItem(INSTALL_DISMISSED_KEY, "true");
  } catch {
    // Ignore storage quota/privacy mode failures.
  }
}

function pushAppViewHistory(nextView: AppView): void {
  if (typeof window === "undefined" || !window.history?.pushState) return;
  window.history.pushState({ rootinesView: nextView }, "");
}

function replaceAppViewHistory(nextView: AppView): void {
  if (typeof window === "undefined" || !window.history?.replaceState) return;
  window.history.replaceState({ rootinesView: nextView }, "");
}

function RootinesAppContent() {
  const { themeKey, tokens, setThemeKey, toggleDark, toggleChristmas } = useTheme();
  const {
    isReady,
    householdId,
    authUser,
    children,
    customIcons,
    selectedChild,
    deviceId,
    serverClockOffsetMillis,
    serverClockCalibrated,
    parentSettings,
    publishLiveSession,
    saveCustomIcon
  } = useRoutineStore();

  const [view, setView] = useState<AppView>("home");
  const [installDismissed, setInstallDismissed] = useState<boolean>(() =>
    readInstallDismissed()
  );
  const [deferredInstallPrompt, setDeferredInstallPrompt] =
    useState<BeforeInstallPromptEvent | null>(null);
  const [isIosSafari] = useState<boolean>(() => isIosSafariBrowser());
  const [activeTimerState, setActiveTimerState] = useState<ActiveTimerState | null>(null);
  const [timerHydrated, setTimerHydrated] = useState(false);
  const [showParentGate, setShowParentGate] = useState(false);
  const [drawingInitialEditIconId, setDrawingInitialEditIconId] = useState<string | null>(
    null
  );
  const [pickerEditIconId, setPickerEditIconId] = useState<string | null>(null);

  // Capture browser install prompt and completion events.
  useEffect(() => {
    if (typeof window === "undefined") return;
    const handleBeforeInstallPrompt = (event: Event) => {
      event.preventDefault();
      setDeferredInstallPrompt(event as BeforeInstallPromptEvent);
    };
    const handleAppInstalled = () => {
      setDeferredInstallPrompt(null);
      setInstallDismissed(true);
      writeInstallDismissed();
    };
    window.addEventListener("beforeinstallprompt", handleBeforeInstallPrompt);
    window.addEventListener("appinstalled", handleAppInstalled);
    return () => {
      window.removeEventListener("beforeinstallprompt", handleBeforeInstallPrompt);
      window.removeEventListener("appinstalled", handleAppInstalled);
    };
  }, []);

  const hasActiveTimerRef = useRef(false);
  hasActiveTimerRef.current = activeTimerState !== null;

  useEffect(() => {
    setSwReloadDeferred(view === "timer");
    return () => {
      setSwReloadDeferred(false);
    };
  }, [view]);
  const requireParentGateRef = useRef(parentSettings.requireParentGate);
  requireParentGateRef.current = parentSettings.requireParentGate;
  const parentGateUnlockedRef = useRef(false);

  // Return cleanly to Home on browser Back; re-enforce Parent Gate on browser Forward to Parents Corner.
  useEffect(() => {
    if (typeof window === "undefined") return;
    replaceAppViewHistory("home");
    const handlePopState = (event: PopStateEvent) => {
      const targetView = (event.state as { rootinesView?: AppView } | null)?.rootinesView;
      if (targetView === "parents") {
        if (requireParentGateRef.current && !parentGateUnlockedRef.current) {
          replaceAppViewHistory("home");
          setView("home");
          setShowParentGate(true);
          return;
        }
        setView("parents");
        return;
      }
      parentGateUnlockedRef.current = false;
      if (targetView === "drawing") {
        setView("drawing");
        return;
      }
      if (targetView === "timer" && hasActiveTimerRef.current) {
        setView("timer");
        return;
      }
      setDrawingInitialEditIconId(null);
      setView("home");
    };
    window.addEventListener("popstate", handlePopState);
    return () => {
      window.removeEventListener("popstate", handlePopState);
    };
  }, []);

  // Unlock Web Audio on the user's first pointer gesture anywhere in the app (mobile Safari/Chrome).
  useEffect(() => {
    if (typeof window === "undefined") return;
    const handleFirstGesture = () => {
      void unlockAudioContext();
    };
    window.addEventListener("pointerdown", handleFirstGesture, { once: true, passive: true });
    return () => {
      window.removeEventListener("pointerdown", handleFirstGesture);
    };
  }, []);

  // Restore an interrupted foreground timer (or Celebration screen) from IndexedDB on reopen,
  // expiring abandoned sessions older than 18 hours and suppressing stale overtime chimes.
  useEffect(() => {
    if (!isReady || timerHydrated) return;
    let cancelled = false;
    const MAX_TIMER_AGE_MS = 18 * 60 * 60 * 1000;
    void (async () => {
      try {
        const saved = await vault.loadActiveTimerState<ActiveTimerState>();
        if (cancelled) return;
        if (saved && saved.routineSnapshot?.segments?.length > 0) {
          const now = Date.now();
          const ageMs =
            saved.routineStartEpochMillis > 0 ? now - saved.routineStartEpochMillis : 0;
          if (ageMs > MAX_TIMER_AGE_MS) {
            await vault.saveActiveTimerState(null);
            return;
          }
          let reconciled =
            saved.status === "running" ? tickActiveTimer(saved, now) : saved;
          const activeSeg = reconciled.routineSnapshot.segments[reconciled.currentSegmentIndex];
          if (
            activeSeg &&
            reconciled.overtimeMillisInSegment > 0 &&
            reconciled.overtimeCuePlayedForSegmentId !== activeSeg.segmentId
          ) {
            reconciled = {
              ...reconciled,
              overtimeCuePlayedForSegmentId: activeSeg.segmentId
            };
          }
          setActiveTimerState(reconciled);
          pushAppViewHistory("timer");
          setView("timer");
        }
      } catch {
        // Ignore corrupt saved timer payload and start cleanly on Home.
      } finally {
        if (!cancelled) {
          setTimerHydrated(true);
        }
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [isReady, timerHydrated]);

  const handleDismissInstall = useCallback(() => {
    setInstallDismissed(true);
    writeInstallDismissed();
  }, []);

  const handlePromptInstall = useCallback(async () => {
    if (!deferredInstallPrompt) return;
    await deferredInstallPrompt.prompt();
    const result = await deferredInstallPrompt.userChoice;
    setDeferredInstallPrompt(null);
    if (result.outcome === "accepted") {
      setInstallDismissed(true);
      writeInstallDismissed();
    }
  }, [deferredInstallPrompt]);

  const handleTimerStateChange = useCallback(
    (next: ActiveTimerState, persistToVault: boolean = true) => {
      setActiveTimerState(next);
      if (persistToVault) {
        void vault.saveActiveTimerState(next);
      }
    },
    []
  );

  const handleStartRoutine = useCallback(
    (routine: Routine, overrideTargetEpochMillis?: number | null) => {
      // Unlock Web Audio inside the user gesture for iOS Safari / mobile autoplay rules.
      void unlockAudioContext();
      const now = Date.now();
      const targetChild =
        routine.assignedChildIds.length > 0 &&
        (!selectedChild || !routine.assignedChildIds.includes(selectedChild.id))
          ? (children.find((c) => c.id === routine.assignedChildIds[0]) ??
              selectedChild ??
              children[0] ??
              null)
          : (selectedChild ?? children[0] ?? null);
      const childId = targetChild?.id ?? routine.assignedChildIds[0] ?? "child_primary";
      const childName = targetChild?.name ?? "Kiddo";
      const next = startRoutineRun({
        routine,
        childId,
        childName,
        deviceId,
        updatedByName: authUser?.displayName ?? "Parent",
        nowEpochMillis: now,
        serverClockOffsetMillis,
        overrideTargetEpochMillis
      });
      setActiveTimerState(next);
      void vault.saveActiveTimerState(next);
      void publishLiveSession(toLiveRoutineSession(next, now, serverClockCalibrated));
      const firstSeg = next.routineSnapshot.segments[next.currentSegmentIndex];
      if (firstSeg) {
        void playCue(firstSeg.soundCue, {
          isChristmas: tokens.isChristmas,
          enabled: parentSettings.chimesEnabled
        });
      }
      pushAppViewHistory("timer");
      setView("timer");
    },
    [
      authUser?.displayName,
      children,
      deviceId,
      parentSettings.chimesEnabled,
      publishLiveSession,
      selectedChild,
      serverClockCalibrated,
      serverClockOffsetMillis,
      tokens.isChristmas
    ]
  );

  const handleResumeLiveSession = useCallback(
    (session: LiveRoutineSession) => {
      void unlockAudioContext();
      const adopted = adoptRemoteLiveSession(
        null,
        session,
        serverClockOffsetMillis,
        Date.now(),
        deviceId
      );
      setActiveTimerState(adopted);
      void vault.saveActiveTimerState(adopted);
      pushAppViewHistory("timer");
      setView("timer");
    },
    [deviceId, serverClockOffsetMillis]
  );

  const handleMinimizeTimerToHome = useCallback(() => {
    setView("home");
    replaceAppViewHistory("home");
  }, []);

  const handleExitTimerToHome = useCallback(() => {
    parentGateUnlockedRef.current = false;
    setActiveTimerState(null);
    void vault.saveActiveTimerState(null);
    setView("home");
    replaceAppViewHistory("home");
  }, []);

  const handleOpenParentsCorner = useCallback(() => {
    if (parentSettings.requireParentGate) {
      setShowParentGate(true);
    } else {
      parentGateUnlockedRef.current = true;
      pushAppViewHistory("parents");
      setView("parents");
    }
  }, [parentSettings.requireParentGate]);

  const handleParentGatePassed = useCallback(() => {
    parentGateUnlockedRef.current = true;
    setShowParentGate(false);
    pushAppViewHistory("parents");
    setView("parents");
  }, []);

  const handleOpenDrawingSpace = useCallback(() => {
    setDrawingInitialEditIconId(null);
    pushAppViewHistory("drawing");
    setView("drawing");
  }, []);

  const handleEditCustomIconFromPicker = useCallback((iconId: string) => {
    setPickerEditIconId(iconId);
  }, []);

  const handleClearInitialEdit = useCallback(() => {
    setDrawingInitialEditIconId(null);
  }, []);

  const pickerEditingIcon =
    pickerEditIconId !== null
      ? (customIcons.find((icon) => icon.id === pickerEditIconId) ?? null)
      : null;

  const isHome = view === "home";

  return (
    <>
      <SketchbookBackdrop isChristmas={tokens.isChristmas} />
      <div className="app-shell">
      <a className="skip-link" href="#main-content">
        Skip to main content
      </a>

      <header className="app-header">
        <div className="app-title-row">
          {isHome ? (
            <h1 className="app-title">{APP_IDENTITY.appName}</h1>
          ) : (
            <span className="app-title">{APP_IDENTITY.appName}</span>
          )}
          <div className="action-row">
            <span className="status-pill">
              <span aria-hidden="true">✓</span>
              <span>{tokens.label}</span>
            </span>
            <button
              type="button"
              className="choice-pill"
              aria-pressed={tokens.isDark}
              aria-label={tokens.isDark ? "Daylight mode" : "Bedtime mode"}
              onClick={toggleDark}
            >
              <span aria-hidden="true">{tokens.isDark ? "☀️" : "🌙"}</span>
              <span>{tokens.isDark ? "Daylight" : "Bedtime"}</span>
            </button>
          </div>
        </div>
        {isHome && <p className="app-tagline">{APP_IDENTITY.tagline}</p>}
      </header>

      <main id="main-content" className="app-main">
        {!isReady ? (
          <section className="story-card" aria-label="Loading Rootines">
            <p className="card-copy" role="status" aria-live="polite">
              Opening your storybook routines…
            </p>
          </section>
        ) : view === "timer" && activeTimerState ? (
          <ActiveTimerScreen
            timerState={activeTimerState}
            isChristmas={tokens.isChristmas}
            onStateChange={handleTimerStateChange}
            onExitToHome={handleExitTimerToHome}
            onMinimizeToHome={handleMinimizeTimerToHome}
          />
        ) : view === "drawing" ? (
          <DrawingSpaceScreen
            onBack={() => {
              setDrawingInitialEditIconId(null);
              setView("home");
              replaceAppViewHistory("home");
            }}
            initialEditIconId={drawingInitialEditIconId}
            onClearInitialEdit={handleClearInitialEdit}
          />
        ) : view === "parents" ? (
          <ParentsCornerScreen
            themeKey={themeKey}
            isDark={tokens.isDark}
            isChristmas={tokens.isChristmas}
            onSelectTheme={setThemeKey}
            onToggleDark={toggleDark}
            onToggleChristmas={toggleChristmas}
            onBack={() => {
              parentGateUnlockedRef.current = false;
              setView("home");
              replaceAppViewHistory("home");
            }}
          />
        ) : (
          <HomeScreen
            isChristmas={tokens.isChristmas}
            showInstallCard={!installDismissed}
            canPromptInstall={deferredInstallPrompt !== null}
            isIosSafari={isIosSafari}
            onPromptInstall={() => void handlePromptInstall()}
            onDismissInstall={handleDismissInstall}
            onStartRoutine={handleStartRoutine}
            onResumeLiveSession={handleResumeLiveSession}
            onOpenDrawingSpace={handleOpenDrawingSpace}
            onOpenParentsCorner={handleOpenParentsCorner}
            onEditCustomIconFromPicker={handleEditCustomIconFromPicker}
          />
        )}
      </main>

      <ParentGateModal
        isOpen={showParentGate}
        onClose={() => setShowParentGate(false)}
        onPassed={handleParentGatePassed}
      />

      <SketchCanvasModal
        key={pickerEditIconId ?? "closed-picker"}
        isOpen={pickerEditingIcon !== null}
        editingIcon={pickerEditingIcon}
        householdId={householdId}
        userId={authUser?.id ?? "local_user"}
        onClose={() => setPickerEditIconId(null)}
        onSave={async (icon) => {
          await saveCustomIcon(icon);
          setPickerEditIconId(null);
        }}
      />
      </div>
    </>
  );
}

export function App() {
  return (
    <RoutineStoreProvider>
      <RootinesAppContent />
    </RoutineStoreProvider>
  );
}
