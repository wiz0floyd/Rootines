import { useCallback, useEffect, useState } from "react";
import { APP_IDENTITY, type Routine } from "@rootines/domain";
import { unlockAudioContext } from "./audio/chimeAudioEngine";
import { vault } from "./data/indexedDbVault";
import { RoutineStoreProvider, useRoutineStore } from "./data/routineStore";
import { DrawingSpaceScreen } from "./features/drawing";
import { HomeScreen } from "./features/home";
import { ParentGateModal, ParentsCornerScreen } from "./features/parents";
import { ActiveTimerScreen } from "./features/timer";
import { useTheme } from "./theme/useTheme";
import { startRoutineRun, type ActiveTimerState } from "./timer/timerEngine";

type AppView = "home" | "timer" | "drawing" | "parents";

function isRunningStandalone(): boolean {
  if (typeof window === "undefined") return false;
  const nav = window.navigator as Navigator & { standalone?: boolean };
  return (
    window.matchMedia?.("(display-mode: standalone)").matches === true ||
    nav.standalone === true
  );
}

function RootinesAppContent() {
  const { themeKey, tokens, setThemeKey, toggleDark, toggleChristmas } = useTheme();
  const {
    isReady,
    selectedChild,
    deviceId,
    serverClockOffsetMillis,
    parentSettings
  } = useRoutineStore();

  const [view, setView] = useState<AppView>("home");
  const [installDismissed, setInstallDismissed] = useState<boolean>(() =>
    isRunningStandalone()
  );
  const [activeTimerState, setActiveTimerState] = useState<ActiveTimerState | null>(null);
  const [timerHydrated, setTimerHydrated] = useState(false);
  const [showParentGate, setShowParentGate] = useState(false);
  const [drawingInitialEditIconId, setDrawingInitialEditIconId] = useState<string | null>(
    null
  );

  // Restore an interrupted foreground timer from the IndexedDB Local Vault on reopen.
  useEffect(() => {
    if (!isReady || timerHydrated) return;
    let cancelled = false;
    void (async () => {
      try {
        const saved = await vault.loadActiveTimerState<ActiveTimerState>();
        if (cancelled) return;
        if (saved && saved.status !== "finished" && saved.routineSnapshot?.segments?.length > 0) {
          setActiveTimerState(saved);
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

  const handleTimerStateChange = useCallback((next: ActiveTimerState) => {
    setActiveTimerState(next);
    void vault.saveActiveTimerState(next);
  }, []);

  const handleStartRoutine = useCallback(
    (routine: Routine) => {
      // Unlock Web Audio inside the user gesture for iOS Safari / mobile autoplay rules.
      void unlockAudioContext();
      const childId = selectedChild?.id ?? routine.assignedChildIds[0] ?? "child_primary";
      const childName = selectedChild?.name ?? "Kiddo";
      const next = startRoutineRun({
        routine,
        childId,
        childName,
        deviceId,
        updatedByName: "Parent",
        nowEpochMillis: Date.now(),
        serverClockOffsetMillis
      });
      setActiveTimerState(next);
      void vault.saveActiveTimerState(next);
      setView("timer");
    },
    [deviceId, selectedChild, serverClockOffsetMillis]
  );

  const handleExitTimerToHome = useCallback(() => {
    setActiveTimerState(null);
    void vault.saveActiveTimerState(null);
    setView("home");
  }, []);

  const handleOpenParentsCorner = useCallback(() => {
    if (parentSettings.requireParentGate) {
      setShowParentGate(true);
    } else {
      setView("parents");
    }
  }, [parentSettings.requireParentGate]);

  const handleParentGatePassed = useCallback(() => {
    setShowParentGate(false);
    setView("parents");
  }, []);

  const handleOpenDrawingSpace = useCallback(() => {
    setDrawingInitialEditIconId(null);
    setView("drawing");
  }, []);

  const handleEditCustomIconFromPicker = useCallback((iconId: string) => {
    setDrawingInitialEditIconId(iconId);
    setView("drawing");
  }, []);

  const handleClearInitialEdit = useCallback(() => {
    setDrawingInitialEditIconId(null);
  }, []);

  const isHome = view === "home";

  return (
    <div className="app-shell">
      <a className="skip-link" href="#main-content">
        Skip to main content
      </a>

      <header className="app-header">
        <div className="app-title-row">
          {isHome ? (
            <h1 className="app-title">{APP_IDENTITY.appName}</h1>
          ) : (
            <span className="app-title" aria-label={APP_IDENTITY.appName}>
              {APP_IDENTITY.appName}
            </span>
          )}
          <span className="status-pill" aria-label={`Active theme: ${tokens.label}`}>
            <span aria-hidden="true">✓</span>
            <span>{tokens.label}</span>
          </span>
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
          />
        ) : view === "drawing" ? (
          <DrawingSpaceScreen
            onBack={() => {
              setDrawingInitialEditIconId(null);
              setView("home");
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
            onBack={() => setView("home")}
          />
        ) : (
          <HomeScreen
            isChristmas={tokens.isChristmas}
            showInstallCard={!installDismissed}
            onDismissInstall={() => setInstallDismissed(true)}
            onStartRoutine={handleStartRoutine}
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
    </div>
  );
}

export function App() {
  return (
    <RoutineStoreProvider>
      <RootinesAppContent />
    </RoutineStoreProvider>
  );
}
