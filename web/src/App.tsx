import { useCallback, useEffect, useRef, useState } from "react";
import {
  APP_IDENTITY,
  RoutineReminderCalculator,
  USE_DEFAULT_REMINDER_MINUTES,
  effectivePlannedSeconds,
  type ChildProfile,
  type LiveRoutineSession,
  type Routine
} from "@rootines/domain";
import { installAudioUnlockListeners, playCue, unlockAudioContext } from "./audio/chimeAudioEngine";
import { vault } from "./data/indexedDbVault";
import { RoutineStoreProvider, useRoutineStore } from "./data/routineStore";
import { DrawingSpaceScreen, SketchCanvasModal } from "./features/drawing";
import { HomeScreen } from "./features/home";
import { findActiveSession } from "./features/home/HomeScreen";
import { RoutinePreviewScreen } from "./features/preview/RoutinePreviewScreen";
import { ParentGateModal, ParentsCornerScreen } from "./features/parents";
import { ActiveTimerScreen } from "./features/timer";
import { useTheme } from "./theme/useTheme";
import { ModalSheet } from "./components/ModalSheet";
import { NotificationSettings } from "./components/NotificationSettings";
import { SketchbookBackdrop } from "./components/SketchbookBackdrop";
import { useCrayonTapFeedback } from "./components/crayonTapFeedback";
import { isAnyDevicePushOn } from "./pwa/devicePushPreferences";
import { setSwReloadDeferred } from "./pwa/swUpdater";
import { readTickLevel, writeTickLevel } from "./media/mediaPlayerPreferences";
import { isMediaPlayerSupported } from "./media/mediaStepPlayer";
import { useMediaStepPlayer, type MediaCommand } from "./media/useMediaStepPlayer";
import {
  detectPushReminderState,
  extractOpenTimerParam,
  extractStartRoutineParam,
  getConfiguredVapidPublicKey,
  getNotificationPermissionSafe,
  isWebPushSupported,
  resolveOpenTimerAction
} from "./pwa/pushReminders";
import {
  buildCurrentStepNotification,
  canShowLocalNotifications,
  clearCurrentStep,
  showCurrentStep
} from "./pwa/runningRoutineNotification";
import {
  adoptRemoteLiveSession,
  startRoutineRun,
  tickActiveTimer,
  toLiveRoutineSession,
  type ActiveTimerState
} from "./timer/timerEngine";
import { leaveViewEntry, showViewEntry } from "./navigation/viewHistory";

/** The child a routine runs for: the selected one, unless the routine is assigned elsewhere. */
function resolveRoutineChild(
  routine: Routine,
  children: ChildProfile[],
  selectedChild: ChildProfile | null | undefined
): ChildProfile | null {
  if (
    routine.assignedChildIds.length > 0 &&
    (!selectedChild || !routine.assignedChildIds.includes(selectedChild.id))
  ) {
    return (
      children.find((c) => c.id === routine.assignedChildIds[0]) ??
      selectedChild ??
      children[0] ??
      null
    );
  }
  return selectedChild ?? children[0] ?? null;
}

type AppView = "home" | "timer" | "drawing" | "parents" | "preview";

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

function replaceAppViewHistory(nextView: AppView): void {
  if (typeof window === "undefined" || !window.history?.replaceState) return;
  window.history.replaceState({ rootinesView: nextView }, "");
}

function RootinesAppContent() {
  const { themeKey, tokens, setThemeKey, toggleDark, toggleChristmas } = useTheme();
  useCrayonTapFeedback();
  const {
    isReady,
    householdId,
    household,
    authUser,
    children,
    routines,
    customIcons,
    selectedChild,
    deviceId,
    serverClockOffsetMillis,
    serverClockCalibrated,
    parentSettings,
    syncStatus,
    updateParentSettings,
    syncNow,
    publishLiveSession,
    saveCustomIcon,
    liveSessions,
    pushPrefs,
    pushBusy,
    pushError,
    toggleDevicePush,
    currentStepMode,
    setCurrentStepMode,
    sendTestPushReminder
  } = useRoutineStore();

  const [view, setView] = useState<AppView>("home");
  const viewRef = useRef(view);
  viewRef.current = view;
  const [showQuickNotifications, setShowQuickNotifications] = useState(false);
  const [pushTestStatus, setPushTestStatus] = useState<string | null>(null);
  const [showQuickSyncBackup, setShowQuickSyncBackup] = useState(false);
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

  const [pendingOpenTimerChildId, setPendingOpenTimerChildId] = useState<string | null>(null);
  const syncNowRef = useRef(syncNow);
  syncNowRef.current = syncNow;

  const hasActiveTimerRef = useRef(false);
  hasActiveTimerRef.current = activeTimerState !== null;

  useEffect(() => {
    setSwReloadDeferred(view === "timer" || view === "preview");
    return () => {
      setSwReloadDeferred(false);
    };
  }, [view]);
  const requireParentGateRef = useRef(parentSettings.requireParentGate);
  requireParentGateRef.current = parentSettings.requireParentGate;
  const parentGateUnlockedRef = useRef(false);
  const [previewRoutineId, setPreviewRoutineId] = useState<string | null>(null);
  const previewRoutineIdRef = useRef(previewRoutineId);
  previewRoutineIdRef.current = previewRoutineId;

  // Return cleanly to Home on browser Back; re-enforce Parent Gate on browser Forward to Parents Corner.
  useEffect(() => {
    if (typeof window === "undefined") return;
    // A reload keeps its entry, so only label an unlabelled one (never turn a view entry into Home).
    if (!window.history.state?.rootinesView) replaceAppViewHistory("home");
    const handlePopState = (event: PopStateEvent) => {
      const targetView = (event.state as { rootinesView?: AppView } | null)?.rootinesView;
      if (targetView === "parents") {
        if (requireParentGateRef.current && !parentGateUnlockedRef.current) {
          leaveViewEntry();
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
      if (targetView === "preview" && previewRoutineIdRef.current) {
        setView("preview");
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

  // Unlock Web Audio on iOS Safari / Home Screen PWA valid user gestures (touchend/click/keydown)
  // and automatically recover if iOS puts AudioContext into the "interrupted" state after backgrounding.
  useEffect(() => {
    if (typeof window === "undefined") return;
    return installAudioUnlockListeners(window);
  }, []);

  // Restore an interrupted foreground timer (or Celebration screen) from IndexedDB on reopen,
  // expiring abandoned sessions older than 18 hours and suppressing stale overtime chimes.
  useEffect(() => {
    if (!isReady || timerHydrated) return;
    let cancelled = false;
    let restored = false;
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
          restored = true;
          setActiveTimerState(reconciled);
          showViewEntry("timer");
          setView("timer");
        }
      } catch {
        // Ignore corrupt saved timer payload and start cleanly on Home.
      } finally {
        if (!cancelled) {
          // Reloaded on a view that is not restored: step back to the Home entry.
          if (!restored && viewRef.current === "home") leaveViewEntry();
          setTimerHydrated(true);
        }
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [isReady, timerHydrated]);

  // Show the current step when Rootines is left mid-routine, and clear it on return (AC-RRN2..4)
  const leaveStateRef = useRef({ activeTimerState, pushPrefs, serverClockOffsetMillis });
  leaveStateRef.current = { activeTimerState, pushPrefs, serverClockOffsetMillis };
  const activeChildId = activeTimerState?.childId ?? null;
  useEffect(() => {
    if (!activeChildId) return;
    const clearIfVisible = () => {
      if (document.visibilityState === "visible") clearCurrentStep(activeChildId);
    };
    const handleVisibilityChange = () => {
      if (document.visibilityState !== "hidden") {
        clearIfVisible();
        return;
      }
      const latest = leaveStateRef.current;
      if (!latest.pushPrefs.showCurrentStep) return;
      const now = Date.now();
      const notification = buildCurrentStepNotification(latest.activeTimerState, now);
      if (notification) showCurrentStep(notification, now + latest.serverClockOffsetMillis);
    };
    clearIfVisible();
    document.addEventListener("visibilitychange", handleVisibilityChange);
    return () => document.removeEventListener("visibilitychange", handleVisibilityChange);
  }, [activeChildId]);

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

  const [mediaSupported] = useState(isMediaPlayerSupported);
  const mediaPlayerOn = mediaSupported && currentStepMode === "media";
  const [tickLevel, setTickLevel] = useState(readTickLevel);
  const [mediaCommand, setMediaCommand] = useState<{ action: MediaCommand } | null>(null);
  const clearMediaCommand = useCallback(() => setMediaCommand(null), []);
  // The timer screen acts on the tile, so that a finished run is recorded as usual
  useMediaStepPlayer(
    mediaPlayerOn ? activeTimerState : null,
    { chimes: parentSettings.chimesEnabled, isChristmas: tokens.isChristmas, tickLevel },
    (action) => {
      setMediaCommand({ action });
      if (viewRef.current !== "timer") {
        showViewEntry("timer");
        setView("timer");
      }
    }
  );

  const handleStartRoutine = useCallback(
    (routine: Routine, overrideTargetEpochMillis?: number | null) => {
      // Unlock Web Audio inside the user gesture for iOS Safari / mobile autoplay rules.
      void unlockAudioContext();
      const now = Date.now();
      const targetChild = resolveRoutineChild(routine, children, selectedChild);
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
          enabled: parentSettings.chimesEnabled && !mediaPlayerOn
        });
      }
      showViewEntry("timer");
      setView("timer");
    },
    [
      authUser?.displayName,
      children,
      deviceId,
      mediaPlayerOn,
      parentSettings.chimesEnabled,
      publishLiveSession,
      selectedChild,
      serverClockCalibrated,
      serverClockOffsetMillis,
      tokens.isChristmas
    ]
  );

  const handlePreviewRoutine = useCallback((routine: Routine) => {
    setPreviewRoutineId(routine.id);
    showViewEntry("preview");
    setView("preview");
  }, []);

  const handleLeavePreview = useCallback(() => {
    setView("home");
    leaveViewEntry();
  }, []);

  const previewRoutine = routines.find((r) => r.id === previewRoutineId) ?? null;
  const previewChild = previewRoutine
    ? resolveRoutineChild(previewRoutine, children, selectedChild)
    : null;

  // A routine deleted on another device while it is previewed returns to Home.
  useEffect(() => {
    if (view === "preview" && !previewRoutine) handleLeavePreview();
  }, [view, previewRoutine, handleLeavePreview]);

  const handleStartRoutineRef = useRef(handleStartRoutine);
  handleStartRoutineRef.current = handleStartRoutine;
  const routinesRef = useRef(routines);
  routinesRef.current = routines;
  const consumedDeepLinkRef = useRef(false);

  // Consume ?startRoutine=<id> deep-link from push notification click (AC-SSR6)
  useEffect(() => {
    if (!isReady || consumedDeepLinkRef.current || typeof window === "undefined") return;
    const routineId = extractStartRoutineParam(window.location.search);
    if (!routineId) return;
    consumedDeepLinkRef.current = true;

    try {
      const url = new URL(window.location.href);
      url.searchParams.delete("startRoutine");
      window.history.replaceState(window.history.state, "", `${url.pathname}${url.search}${url.hash}`);
    } catch {
      // Ignore history restrictions in sandboxed contexts
    }

    const match = routinesRef.current.find((r) => r.id === routineId);
    if (match) {
      handleStartRoutineRef.current(match);
    }
  }, [isReady, routines]);

  // Listen for Service Worker notificationclick postMessage when app is already open (AC-SSR6)
  useEffect(() => {
    if (typeof navigator === "undefined" || !("serviceWorker" in navigator)) return;
    const onMessage = (event: MessageEvent) => {
      const data = event.data as {
        type?: unknown;
        routineId?: unknown;
        childId?: unknown;
      } | null;
      if (data?.type === "ROOTINES_OPEN_TIMER" && typeof data.childId === "string") {
        setPendingOpenTimerChildId(data.childId);
        return;
      }
      if (data?.type !== "ROOTINES_START_ROUTINE" || typeof data.routineId !== "string") return;
      const match = routinesRef.current.find((r) => r.id === data.routineId);
      if (match) {
        handleStartRoutineRef.current(match);
      }
    };
    navigator.serviceWorker.addEventListener("message", onMessage);
    return () => {
      navigator.serviceWorker.removeEventListener("message", onMessage);
    };
  }, []);

  const handleResumeLiveSession = useCallback(
    (session: LiveRoutineSession) => {
      void unlockAudioContext();
      const adopted = adoptRemoteLiveSession(
        null,
        session,
        serverClockOffsetMillis,
        Date.now()
      );
      setActiveTimerState(adopted);
      void vault.saveActiveTimerState(adopted);
      showViewEntry("timer");
      setView("timer");
    },
    [serverClockOffsetMillis]
  );

  // Consume ?openTimer=<childId> from a tapped routine start alert (AC-RSA7)
  useEffect(() => {
    if (!isReady) return;
    const childId = extractOpenTimerParam(window.location.search);
    if (!childId) return;
    try {
      const url = new URL(window.location.href);
      url.searchParams.delete("openTimer");
      window.history.replaceState(window.history.state, "", `${url.pathname}${url.search}${url.hash}`);
    } catch {
      // Ignore history restrictions in sandboxed contexts
    }
    setPendingOpenTimerChildId(childId);
  }, [isReady]);

  // Refresh once, then give up after 15s so the timer never pops up much later
  useEffect(() => {
    if (!pendingOpenTimerChildId) return;
    void syncNowRef.current().catch(() => undefined);
    const timeout = window.setTimeout(() => setPendingOpenTimerChildId(null), 15_000);
    return () => window.clearTimeout(timeout);
  }, [pendingOpenTimerChildId]);

  useEffect(() => {
    if (!pendingOpenTimerChildId || !timerHydrated) return;
    const action = resolveOpenTimerAction(
      pendingOpenTimerChildId,
      activeTimerState?.childId ?? null,
      liveSessions
    );
    if (action === "wait") return;
    setPendingOpenTimerChildId(null);
    if (action === "resume") {
      handleResumeLiveSession(liveSessions[pendingOpenTimerChildId]!);
    } else if (view !== "timer") {
      showViewEntry("timer");
      setView("timer");
    }
  }, [
    activeTimerState?.childId,
    handleResumeLiveSession,
    liveSessions,
    pendingOpenTimerChildId,
    timerHydrated,
    view
  ]);

  const handleMinimizeTimerToHome = useCallback(() => {
    setView("home");
    leaveViewEntry();
  }, []);

  const handleExitTimerToHome = useCallback(() => {
    parentGateUnlockedRef.current = false;
    setActiveTimerState(null);
    void vault.saveActiveTimerState(null);
    setView("home");
    leaveViewEntry();
  }, []);

  // Remember that the cloud has this run (AC-P1SYNC8)
  useEffect(() => {
    if (!activeTimerState || activeTimerState.cloudAcknowledged) return;
    const live = liveSessions[activeTimerState.childId];
    if (live?.runId === activeTimerState.runId && live.serverUpdatedAtMillis) {
      handleTimerStateChange({ ...activeTimerState, cloudAcknowledged: true });
    }
  }, [activeTimerState, handleTimerStateChange, liveSessions]);

  // Close a run another device cleared or replaced. Checked only after a completed sync, so that
  // offline starts and sign-out (which also empties liveSessions) never close a timer.
  const checkedSyncRef = useRef<number | null>(null);
  useEffect(() => {
    const syncedAt = syncStatus.lastSyncedAtMillis;
    if (!timerHydrated || !syncedAt || checkedSyncRef.current === syncedAt) return;
    checkedSyncRef.current = syncedAt;
    if (!activeTimerState?.cloudAcknowledged || activeTimerState.status === "finished") return;
    const live = liveSessions[activeTimerState.childId];
    // A different server-confirmed run for this child means ours was ended elsewhere
    if (live && (live.runId === activeTimerState.runId || !live.serverUpdatedAtMillis)) return;
    setActiveTimerState(null);
    void vault.saveActiveTimerState(null);
    if (view === "timer") {
      setView("home");
      leaveViewEntry();
    }
  }, [activeTimerState, liveSessions, syncStatus.lastSyncedAtMillis, timerHydrated, view]);

  const handleOpenParentsCorner = useCallback(() => {
    if (parentSettings.requireParentGate) {
      setShowParentGate(true);
    } else {
      parentGateUnlockedRef.current = true;
      showViewEntry("parents");
      setView("parents");
    }
  }, [parentSettings.requireParentGate]);

  const handleParentGatePassed = useCallback(() => {
    parentGateUnlockedRef.current = true;
    setShowParentGate(false);
    showViewEntry("parents");
    setView("parents");
  }, []);

  const handleOpenDrawingSpace = useCallback(() => {
    setDrawingInitialEditIconId(null);
    showViewEntry("drawing");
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
  const isCloudMode = authUser !== null;
  const syncToneClass = !isCloudMode
    ? "sketch-icon-button--sky"
    : syncStatus.state === "synced"
      ? "sketch-icon-button--mint"
      : syncStatus.state === "syncing"
        ? "sketch-icon-button--sky"
        : syncStatus.state === "offline"
          ? "sketch-icon-button--tangerine"
          : "sketch-icon-button--coral";
  const syncButtonLabel = !isCloudMode
    ? "Sync and backup"
    : syncStatus.state === "synced"
      ? "Sync and backup — Synced"
      : syncStatus.state === "syncing"
        ? "Sync and backup — Syncing"
        : syncStatus.state === "offline"
          ? "Sync and backup — Waiting for connection"
          : "Sync and backup — Needs attention";

  return (
    <>
      <SketchbookBackdrop isChristmas={tokens.isChristmas} />
      <div className="app-shell">
      <a className="skip-link" href="#main-content">
        Skip to main content
      </a>

      {isHome && (
        <header className="app-header">
          <div className="app-title-row">
            <div className="app-brand">
              <span className="app-brand-badge" aria-hidden="true">
                <svg viewBox="0 0 24 24" width="20" height="20" fill="currentColor">
                  <path d="M12 2L6.5 10h2.4L5 16h5.5v4.5a1.5 1.5 0 0 0 3 0V16H19l-3.9-6h2.4L12 2z" />
                </svg>
              </span>
              <h1 className="app-title">{APP_IDENTITY.appName}</h1>
            </div>
            <div className="app-header-actions">
              <button
                type="button"
                className="sketch-icon-button sketch-icon-button--christmas"
                data-testid="toggle-christmas-theme-button"
                aria-pressed={tokens.isChristmas}
                aria-label="Christmas mode"
                onClick={toggleChristmas}
              >
                <svg
                  viewBox="0 0 24 24"
                  width="21"
                  height="21"
                  fill="none"
                  stroke="currentColor"
                  strokeWidth="2.1"
                  strokeLinecap="round"
                  aria-hidden="true"
                >
                  <path d="M12 3v18M3 12h18M5.6 5.6l12.8 12.8M18.4 5.6L5.6 18.4" />
                  <path d="M9.5 5.5L12 8l2.5-2.5M9.5 18.5L12 16l2.5 2.5M5.5 9.5L8 12l-2.5 2.5M18.5 9.5L16 12l2.5 2.5" />
                </svg>
              </button>
              <button
                type="button"
                className="sketch-icon-button sketch-icon-button--dark"
                data-testid="toggle-theme-button"
                aria-pressed={tokens.isDark}
                aria-label="Bedtime Dark mode"
                onClick={toggleDark}
              >
                {tokens.isDark ? (
                  <svg
                    viewBox="0 0 24 24"
                    width="21"
                    height="21"
                    fill="none"
                    stroke="currentColor"
                    strokeWidth="2.1"
                    strokeLinecap="round"
                    aria-hidden="true"
                  >
                    <circle cx="12" cy="12" r="4.5" fill="currentColor" />
                    <path d="M12 2.5v2.2M12 19.3v2.2M4.9 4.9l1.6 1.6M17.5 17.5l1.6 1.6M2.5 12h2.2M19.3 12h2.2M4.9 19.1l1.6-1.6M17.5 6.5l1.6-1.6" />
                  </svg>
                ) : (
                  <svg
                    viewBox="0 0 24 24"
                    width="21"
                    height="21"
                    fill="currentColor"
                    aria-hidden="true"
                  >
                    <path d="M19.5 14.8A7.8 7.8 0 0 1 9.2 4.5a.8.8 0 0 0-1-1A9.2 9.2 0 1 0 20.5 15.8a.8.8 0 0 0-1-1z" />
                  </svg>
                )}
              </button>
              <button
                type="button"
                className={`sketch-icon-button ${parentSettings.chimesEnabled ? "sketch-icon-button--lavender" : ""}`}
                data-testid="notification-settings-button"
                aria-label={
                  parentSettings.chimesEnabled
                    ? "Notification settings"
                    : "Notification settings (muted)"
                }
                onClick={() => setShowQuickNotifications(true)}
              >
                {parentSettings.chimesEnabled ? (
                  <svg
                    viewBox="0 0 24 24"
                    width="21"
                    height="21"
                    fill="none"
                    stroke="currentColor"
                    strokeWidth="2.1"
                    strokeLinecap="round"
                    strokeLinejoin="round"
                    aria-hidden="true"
                  >
                    <path d="M18 8a6 6 0 0 0-12 0c0 7-3 9-3 9h18s-3-2-3-9" />
                    <path d="M13.73 21a2 2 0 0 1-3.46 0" />
                  </svg>
                ) : (
                  <svg
                    viewBox="0 0 24 24"
                    width="21"
                    height="21"
                    fill="none"
                    stroke="currentColor"
                    strokeWidth="2.1"
                    strokeLinecap="round"
                    strokeLinejoin="round"
                    aria-hidden="true"
                  >
                    <path d="M13.73 21a2 2 0 0 1-3.46 0" />
                    <path d="M18.63 13A17.89 17.89 0 0 1 18 8" />
                    <path d="M6.26 6.26A5.86 5.86 0 0 0 6 8c0 7-3 9-3 9h14" />
                    <path d="M18 8a6 6 0 0 0-9.33-5" />
                    <path d="M2 2l20 20" />
                  </svg>
                )}
              </button>
              <button
                type="button"
                className={`sketch-icon-button ${syncToneClass}`}
                data-testid="sync-backup-button"
                aria-label={syncButtonLabel}
                onClick={() => setShowQuickSyncBackup(true)}
              >
                {isCloudMode ? (
                  <svg
                    viewBox="0 0 24 24"
                    width="21"
                    height="21"
                    fill="none"
                    stroke="currentColor"
                    strokeWidth="2.1"
                    strokeLinecap="round"
                    strokeLinejoin="round"
                    aria-hidden="true"
                  >
                    <path d="M18 10h-1.26A8 8 0 1 0 9 20h9a5 5 0 0 0 0-10z" />
                    {syncStatus.state === "synced" && <path d="M9.5 14.5l2 2 4-4" />}
                    {syncStatus.state === "error" && <path d="M12 11v3M12 17h.01" />}
                  </svg>
                ) : (
                  <svg
                    viewBox="0 0 24 24"
                    width="21"
                    height="21"
                    fill="none"
                    stroke="currentColor"
                    strokeWidth="2.1"
                    strokeLinecap="round"
                    strokeLinejoin="round"
                    aria-hidden="true"
                  >
                    <path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4" />
                    <polyline points="7 10 12 15 17 10" />
                    <line x1="12" y1="15" x2="12" y2="3" />
                  </svg>
                )}
              </button>
            </div>
          </div>
        </header>
      )}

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
            onSwitchChildSession={handleResumeLiveSession}
            mediaPlayerOn={mediaPlayerOn}
            mediaCommand={mediaCommand}
            onMediaCommandHandled={clearMediaCommand}
          />
        ) : view === "preview" && previewRoutine ? (
          <RoutinePreviewScreen
            routine={previewRoutine}
            childName={previewChild?.name ?? "Kiddo"}
            customIcons={customIcons}
            onBack={handleLeavePreview}
            onStart={(target) => {
              // Started elsewhere while previewing: join that run instead of restarting it.
              const running = findActiveSession(previewRoutine, liveSessions, previewChild?.id);
              if (running) handleResumeLiveSession(running);
              else handleStartRoutine(previewRoutine, target);
            }}
          />
        ) : view === "drawing" ? (
          <DrawingSpaceScreen
            onBack={() => {
              setDrawingInitialEditIconId(null);
              setView("home");
              leaveViewEntry();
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
              leaveViewEntry();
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
            onPreviewRoutine={handlePreviewRoutine}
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

      <ModalSheet
        isOpen={showQuickNotifications}
        onClose={() => {
          setShowQuickNotifications(false);
          setPushTestStatus(null);
        }}
        title="Notification & Chime Settings"
        testId="quick-notification-settings-sheet"
        footer={
          <button
            type="button"
            className="primary-button"
            onClick={() => {
              setShowQuickNotifications(false);
              setPushTestStatus(null);
            }}
          >
            Done
          </button>
        }
      >
        <NotificationSettings
          chimesEnabled={parentSettings.chimesEnabled}
          onToggleChimes={() =>
            void updateParentSettings({ chimesEnabled: !parentSettings.chimesEnabled })
          }
          pushState={detectPushReminderState({
            isSignedIn: authUser !== null,
            hasHousehold: household !== null,
            isIosSafariBrowser: isIosSafari,
            isPushSupported: isWebPushSupported(),
            vapidPublicKey: getConfiguredVapidPublicKey(),
            notificationPermission: getNotificationPermissionSafe(),
            isSubscribed: isAnyDevicePushOn(pushPrefs)
          })}
          localStep={
            !canShowLocalNotifications()
              ? "unavailable"
              : getNotificationPermissionSafe() === "denied"
                ? "blocked"
                : "available"
          }
          prefs={pushPrefs}
          busy={pushBusy}
          testStatus={pushTestStatus}
          error={pushError}
          onToggle={(kind) => {
            if (pushBusy) return;
            setPushTestStatus(null);
            void toggleDevicePush(kind);
          }}
          stepMode={currentStepMode}
          mediaSupported={mediaSupported}
          tickLevel={tickLevel}
          onTickLevel={(level) => {
            writeTickLevel(level);
            setTickLevel(level);
          }}
          onStepMode={(mode) => {
            if (pushBusy) return;
            setPushTestStatus(null);
            void setCurrentStepMode(mode);
          }}
          onSendTest={() => {
            setPushTestStatus(null);
            void sendTestPushReminder().then((res) => {
              if (res.sent) {
                setPushTestStatus("Test notification sent! Check your device.");
              }
            });
          }}
          leadMinutes={parentSettings.defaultReminderLeadMinutes}
          onLeadChange={(minutes) =>
            void updateParentSettings({ defaultReminderLeadMinutes: minutes })
          }
          scheduled={routines
            .filter((r) => r.targetTimeEnabled && r.startReminderEnabled)
            .map((r) => {
              const totalMin = Math.ceil(
                r.segments.reduce((sum, s) => sum + effectivePlannedSeconds(s), 0) / 60
              );
              const lead =
                r.startReminderMinutesBefore === USE_DEFAULT_REMINDER_MINUTES
                  ? parentSettings.defaultReminderLeadMinutes
                  : r.startReminderMinutesBefore;
              const fireMin =
                (((r.targetHour * 60 + r.targetMinute - totalMin - lead) % 1440) + 1440) % 1440;
              return {
                id: r.id,
                title: r.title,
                clock: RoutineReminderCalculator.formatClockTime(
                  Math.floor(fireMin / 60),
                  fireMin % 60
                )
              };
            })}
          onOpenFamilySync={() => {
            setShowQuickNotifications(false);
            handleOpenParentsCorner();
          }}
        />
      </ModalSheet>

      <ModalSheet
        isOpen={showQuickSyncBackup}
        onClose={() => setShowQuickSyncBackup(false)}
        title="Family Sync & Backups"
        testId="quick-sync-backup-sheet"
        footer={
          <div className="action-row">
            <button
              type="button"
              className="secondary-button"
              onClick={() => {
                setShowQuickSyncBackup(false);
                handleOpenParentsCorner();
              }}
            >
              Open Full Sync & Backup Tools
            </button>
            <button
              type="button"
              className="primary-button"
              onClick={() => setShowQuickSyncBackup(false)}
            >
              Done
            </button>
          </div>
        }
      >
        <div className="form-stack">
          <div className="inline-alert">
            <span>
              {isCloudMode
                ? `Signed in as ${authUser.email ?? authUser.displayName}${household ? ` · Household: ${household.name} (Code: ${household.joinCode})` : ""}`
                : "Local-only mode — your routines and drawings are saved safely on this device."}
            </span>
          </div>
          <div className="action-row">
            {isCloudMode && (
              <button
                type="button"
                className="secondary-button"
                onClick={() => void syncNow()}
              >
                Sync Now
              </button>
            )}
            <button
              type="button"
              className="secondary-button"
              onClick={() => {
                setShowQuickSyncBackup(false);
                handleOpenDrawingSpace();
              }}
            >
              Open Drawing Space ({customIcons.length})
            </button>
          </div>
        </div>
      </ModalSheet>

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
