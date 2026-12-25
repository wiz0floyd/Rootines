import { useMemo, useState } from "react";
import {
  RoutineReminderCalculator,
  TreeGrowthEngine,
  effectivePlannedSeconds,
  resolvedRoutineIconKey,
  type LiveRoutineSession,
  type Routine
} from "@rootines/domain";
import { GrowingTreeIllustration } from "../../components/GrowingTreeIllustration";
import { IconPreview, hasResolvedCustomIcon } from "../../components/IconPreview";
import { SortableList } from "../../components/SortableList";
import { useRoutineStore, type CloudSyncState } from "../../data/routineStore";
import { resolveScheduledTargetEpochMillis } from "../../timer/timerEngine";
import { RoutineEditorSheet } from "./RoutineEditorSheet";
import { StartDeadlinePromptSheet } from "./StartDeadlinePromptSheet";
import { TreeGardenProgressSheet } from "./TreeGardenProgressSheet";
import "../../components/shared.css";
import "./home.css";

export interface HomeScreenProps {
  isChristmas: boolean;
  showInstallCard?: boolean;
  canPromptInstall?: boolean;
  isIosSafari?: boolean;
  onPromptInstall?: () => void;
  onDismissInstall?: () => void;
  onStartRoutine: (routine: Routine, overrideTargetEpochMillis?: number | null) => void;
  onResumeLiveSession?: (session: LiveRoutineSession) => void;
  onOpenDrawingSpace: () => void;
  onOpenParentsCorner: () => void;
  onEditCustomIconFromPicker?: (iconId: string) => void;
}

function getSyncPillInfo(state: CloudSyncState): { label: string; isMuted: boolean; isAlert: boolean } {
  switch (state) {
    case "synced":
      return { label: "✓ Synced", isMuted: false, isAlert: false };
    case "syncing":
      return { label: "Syncing…", isMuted: true, isAlert: false };
    case "offline":
      return { label: "Offline", isMuted: true, isAlert: false };
    case "error":
      return { label: "Sync issue", isMuted: false, isAlert: true };
    case "local":
    default:
      return { label: "Local only", isMuted: true, isAlert: false };
  }
}

function computeRoutineTotalMinutes(routine: Routine): number {
  const totalSeconds = routine.segments.reduce(
    (sum, seg) => sum + effectivePlannedSeconds(seg),
    0
  );
  return Math.max(1, Math.ceil(totalSeconds / 60));
}

function findActiveSession(
  routine: Routine,
  liveSessions: Record<string, LiveRoutineSession>,
  preferredChildId?: string
): LiveRoutineSession | undefined {
  const targetChildId =
    routine.assignedChildIds.length > 0 &&
    preferredChildId &&
    !routine.assignedChildIds.includes(preferredChildId)
      ? routine.assignedChildIds[0]
      : preferredChildId;

  const matching = Object.values(liveSessions).filter(
    (session) => session.routineSnapshot.id === routine.id && session.status !== "finished"
  );
  if (matching.length === 0) return undefined;
  if (targetChildId) {
    return matching.find((session) => session.childId === targetChildId);
  }
  return matching[0];
}

function resolveAssignedChildNames(
  routine: Routine,
  children: ReadonlyArray<{ id: string; name: string }>
): string[] {
  if (children.length <= 1 || routine.assignedChildIds.length === 0) return [];
  const byId = new Map(children.map((child) => [child.id, child.name]));
  const names: string[] = [];
  for (const childId of routine.assignedChildIds) {
    const name = byId.get(childId);
    if (name) names.push(name);
  }
  return names;
}

/**
 * Uncluttered Home screen for Rootines Phase 1 PWA (AC-P1HOME1..5, AC-PC1):
 * - No top-level Parents button/card (entered exclusively via Growing Tree progress sheet)
 * - Child switcher FlowRow chips when multiple children exist
 * - Theme-reactive Growing Tree hero card + Drawing Space 1-tap card
 * - Reorderable Daily Routines + One-Time Adventures with schedule summary & assigned-child pills
 */
export function HomeScreen({
  isChristmas,
  showInstallCard = false,
  canPromptInstall = false,
  isIosSafari = false,
  onPromptInstall,
  onDismissInstall,
  onStartRoutine,
  onResumeLiveSession,
  onOpenDrawingSpace,
  onOpenParentsCorner,
  onEditCustomIconFromPicker
}: HomeScreenProps) {
  const {
    isReady,
    children,
    selectedChild,
    routines,
    customIcons,
    liveSessions,
    syncStatus,
    updateParentSettings,
    reorderRoutines
  } = useRoutineStore();

  const [progressSheetOpen, setProgressSheetOpen] = useState(false);
  const [editorOpen, setEditorOpen] = useState(false);
  const [editingRoutine, setEditingRoutine] = useState<Routine | null>(null);
  const [routinePendingStart, setRoutinePendingStart] = useState<Routine | null>(null);
  const [isReorderingDaily, setIsReorderingDaily] = useState(false);

  const activeChild = selectedChild ?? children[0] ?? null;

  const activeLiveSessions = useMemo(() => {
    const running = Object.values(liveSessions).filter(
      (session) => session.status !== "finished"
    );
    if (!activeChild) return running;
    return [...running].sort((a, b) => {
      const aIsActive = a.childId === activeChild.id ? 0 : 1;
      const bIsActive = b.childId === activeChild.id ? 0 : 1;
      return aIsActive - bIsActive;
    });
  }, [activeChild, liveSessions]);

  const handleRequestStartRoutine = (routine: Routine) => {
    const now = Date.now();
    const scheduled = resolveScheduledTargetEpochMillis(routine, now);
    if (scheduled === null) {
      onStartRoutine(routine, null);
      return;
    }
    const diffMs = scheduled - now;
    if (diffMs >= 60_000 && diffMs <= 3 * 3_600_000) {
      onStartRoutine(routine, scheduled);
      return;
    }
    setRoutinePendingStart(routine);
  };

  const dailyRoutines = useMemo(
    () => routines.filter((routine) => !routine.oneTime),
    [routines]
  );
  const oneTimeRoutines = useMemo(
    () => routines.filter((routine) => routine.oneTime),
    [routines]
  );

  const syncPill = getSyncPillInfo(syncStatus.state);
  const showReorderControls = isReorderingDaily && dailyRoutines.length > 1;

  const handleOpenNewRoutine = () => {
    setEditingRoutine(null);
    setEditorOpen(true);
  };

  const handleOpenEditRoutine = (routine: Routine) => {
    setEditingRoutine(routine);
    setEditorOpen(true);
  };

  const handleReorderDaily = (orderedDailyIds: string[]) => {
    const oneTimeIds = oneTimeRoutines.map((routine) => routine.id);
    void reorderRoutines([...orderedDailyIds, ...oneTimeIds]);
  };

  if (!isReady) {
    return (
      <div className="home-screen" aria-busy="true">
        <p className="card-copy">Loading your routines…</p>
      </div>
    );
  }

  const treeState = TreeGrowthEngine.evaluate(
    activeChild?.onTimeCompletions ?? 0,
    activeChild?.totalCompletions ?? 0
  );
  const progressPercent = Math.round(treeState.progressToNextStage * 100);
  const iconCountLabel =
    customIcons.length === 1
      ? "1 saved drawing or photo"
      : `${customIcons.length} saved drawings & photos`;

  return (
    <div className="home-screen">
      {children.length > 1 && (
        <div
          className="home-child-switcher"
          role="group"
          aria-label="Choose child profile"
        >
          {children.map((child) => {
            const isSelected = child.id === activeChild?.id;
            return (
              <button
                key={child.id}
                type="button"
                className="choice-pill home-child-chip"
                aria-pressed={isSelected}
                onClick={() => void updateParentSettings({ selectedChildId: child.id })}
              >
                {isSelected && <span aria-hidden="true">✓</span>}
                <IconPreview
                  iconKey={child.avatarIconKey}
                  customIcons={customIcons}
                  size={24}
                  decorative
                />
                <span>{child.name}</span>
                <span className="home-child-stars">{child.onTimeCompletions} ★</span>
              </button>
            );
          })}
        </div>
      )}

      {activeLiveSessions.length > 0 && onResumeLiveSession && (
        <section
          className="story-card home-active-banner"
          aria-label="Active routines in progress"
          data-testid="active-routine-resume-banner"
        >
          {activeLiveSessions.map((session) => (
            <div key={session.childId} className="home-active-banner-row">
              <div className="home-routine-text">
                <span className="badge-pill">
                  <span aria-hidden="true">●</span>
                  <span>{session.childName} active now</span>
                </span>
                <p className="home-routine-meta">{session.routineSnapshot.title}</p>
              </div>
              <button
                type="button"
                className="primary-button home-active-banner-resume"
                aria-label={`Resume ${session.childName}'s ${session.routineSnapshot.title}`}
                onClick={() => onResumeLiveSession(session)}
              >
                Resume {session.childName}
              </button>
            </div>
          ))}
        </section>
      )}

      {activeChild && (
        <button
          type="button"
          className="home-tree-hero"
          onClick={() => setProgressSheetOpen(true)}
        >
          <GrowingTreeIllustration
            onTimeCompletions={activeChild.onTimeCompletions}
            totalCompletions={activeChild.totalCompletions}
            isChristmas={isChristmas}
            size={112}
          />
          <span className="home-tree-hero-body">
            <span className="home-tree-hero-title">
              {children.length > 1 ? `${activeChild.name} · ` : ""}
              {treeState.stage.title}
            </span>
            <span className="home-tree-hero-stats">
              {treeState.totalOnTimeCompletions} ★ earned
            </span>
            <span className="tree-progress-track" aria-hidden="true">
              <span
                className="tree-progress-fill"
                style={{
                  width: `${Math.max(progressPercent, treeState.totalOnTimeCompletions > 0 ? 8 : 4)}%`
                }}
              />
            </span>
            <span className="home-tree-hero-subtitle">
              {treeState.remainingToNextStage > 0
                ? `${treeState.remainingToNextStage} more ★ to next stage`
                : "Top tree stage reached!"}
            </span>
            <span className="home-tree-hero-cta">
              Tap to view progress &amp; parent tools
            </span>
          </span>
        </button>
      )}

      <section className="home-section" aria-labelledby="daily-routines-heading">
        <div className="home-section-header">
          <div className="home-section-title-group">
            <h2 id="daily-routines-heading" className="section-heading">
              Daily Routines
            </h2>
            <span
              className={[
                "badge-pill",
                syncPill.isMuted ? "badge-pill--muted" : "",
                syncPill.isAlert ? "badge-pill--alert" : ""
              ]
                .filter(Boolean)
                .join(" ")}
              aria-live="polite"
              aria-label={`Sync status: ${syncPill.label.replace(/^✓\s*/, "")}`}
            >
              {syncPill.label}
            </span>
          </div>
          <div className="home-section-actions">
            {dailyRoutines.length > 1 && (
              <button
                type="button"
                className="secondary-button"
                aria-pressed={showReorderControls}
                onClick={() => setIsReorderingDaily((prev) => !prev)}
              >
                {showReorderControls ? "Done Reordering" : "Reorder"}
              </button>
            )}
            <button
              type="button"
              className="primary-button"
              onClick={handleOpenNewRoutine}
            >
              + New Routine
            </button>
          </div>
        </div>

        {dailyRoutines.length === 0 ? (
          <div className="empty-state">
            <p className="card-copy">
              No daily routines yet. Tap <strong>New Routine</strong> to create your first
              storybook rhythm.
            </p>
          </div>
        ) : (
          <SortableList
            items={dailyRoutines}
            getKey={(routine) => routine.id}
            getLabel={(routine) => routine.title}
            onReorder={handleReorderDaily}
            disabled={!showReorderControls}
            ariaLabel="Daily Routines"
            renderItem={(routine, _index, controls) => {
              const scheduleSummary = RoutineReminderCalculator.formatScheduleSummary(routine);
              const activeSession = findActiveSession(routine, liveSessions, activeChild?.id);
              const active = Boolean(activeSession);
              const assignedNames = resolveAssignedChildNames(routine, children);
              const totalMinutes = computeRoutineTotalMinutes(routine);
              const stepWord = routine.segments.length === 1 ? "step" : "steps";
              const routineIconKey = resolvedRoutineIconKey(routine);
              const isCustomRoutineIcon = hasResolvedCustomIcon(routineIconKey, customIcons);

              return (
                <article
                  className={`home-routine-card ${active ? "home-routine-card--active" : ""}`.trim()}
                  data-routine-theme={routine.themeKey || "meadow"}
                >
                  <div className="home-routine-top">
                    <div className="home-routine-info">
                      <span
                        className={`home-routine-icon-frame ${isCustomRoutineIcon ? "home-routine-icon-frame--custom" : ""}`.trim()}
                      >
                        <IconPreview
                          iconKey={routineIconKey}
                          customIcons={customIcons}
                          size={isCustomRoutineIcon ? 48 : 34}
                          frameless={isCustomRoutineIcon}
                          decorative
                        />
                      </span>
                      <div className="home-routine-text">
                        <h3 className="home-routine-title">{routine.title}</h3>
                        <p className="home-routine-meta">
                          {routine.segments.length} {stepWord} · {totalMinutes} min
                        </p>
                      </div>
                    </div>
                    {showReorderControls ? controls.renderControls() : null}
                  </div>

                  {(scheduleSummary || active || assignedNames.length > 0) && (
                    <div className="home-routine-badges">
                      {active && (
                        <span className="badge-pill">
                          <span aria-hidden="true">●</span>
                          <span>Active now</span>
                        </span>
                      )}
                      {assignedNames.length > 0 && (
                        <span className="badge-pill badge-pill--muted">
                          For {assignedNames.join(", ")}
                        </span>
                      )}
                      {scheduleSummary && (
                        <span className="badge-pill badge-pill--muted">{scheduleSummary}</span>
                      )}
                    </div>
                  )}

                  <div className="home-routine-actions">
                    <button
                      type="button"
                      className="primary-button"
                      aria-label={`${activeSession ? "Resume" : "Start"} ${routine.title}`}
                      onClick={() => {
                        if (activeSession && onResumeLiveSession) {
                          onResumeLiveSession(activeSession);
                        } else {
                          handleRequestStartRoutine(routine);
                        }
                      }}
                    >
                      {activeSession ? "Resume" : "Start"}
                    </button>
                    <button
                      type="button"
                      className="secondary-button"
                      aria-label={`Edit ${routine.title}`}
                      onClick={() => handleOpenEditRoutine(routine)}
                    >
                      Edit
                    </button>
                  </div>
                </article>
              );
            }}
          />
        )}
      </section>

      {oneTimeRoutines.length > 0 && (
        <section className="home-section" aria-labelledby="onetime-routines-heading">
          <h2 id="onetime-routines-heading" className="section-heading">
            One-Time Adventures
          </h2>
          <ul className="home-routine-list">
            {oneTimeRoutines.map((routine) => {
              const scheduleSummary = RoutineReminderCalculator.formatScheduleSummary(routine);
              const activeSession = findActiveSession(routine, liveSessions, activeChild?.id);
              const active = Boolean(activeSession);
              const assignedNames = resolveAssignedChildNames(routine, children);
              const totalMinutes = computeRoutineTotalMinutes(routine);
              const stepWord = routine.segments.length === 1 ? "step" : "steps";
              const routineIconKey = resolvedRoutineIconKey(routine);
              const isCustomRoutineIcon = hasResolvedCustomIcon(routineIconKey, customIcons);

              return (
                <li key={routine.id}>
                  <article
                    className={`home-routine-card ${active ? "home-routine-card--active" : ""}`.trim()}
                    data-routine-theme={routine.themeKey || "meadow"}
                  >
                    <div className="home-routine-top">
                      <div className="home-routine-info">
                        <span
                          className={`home-routine-icon-frame ${isCustomRoutineIcon ? "home-routine-icon-frame--custom" : ""}`.trim()}
                        >
                          <IconPreview
                            iconKey={routineIconKey}
                            customIcons={customIcons}
                            size={isCustomRoutineIcon ? 48 : 34}
                            frameless={isCustomRoutineIcon}
                            decorative
                          />
                        </span>
                        <div className="home-routine-text">
                          <h3 className="home-routine-title">{routine.title}</h3>
                          <p className="home-routine-meta">
                            {routine.segments.length} {stepWord} · {totalMinutes} min
                          </p>
                        </div>
                      </div>
                    </div>

                    {(scheduleSummary || active || assignedNames.length > 0) && (
                      <div className="home-routine-badges">
                        {active && (
                          <span className="badge-pill">
                            <span aria-hidden="true">●</span>
                            <span>Active now</span>
                          </span>
                        )}
                        {assignedNames.length > 0 && (
                          <span className="badge-pill badge-pill--muted">
                            For {assignedNames.join(", ")}
                          </span>
                        )}
                        {scheduleSummary && (
                          <span className="badge-pill badge-pill--muted">{scheduleSummary}</span>
                        )}
                      </div>
                    )}

                    <div className="home-routine-actions">
                      <button
                        type="button"
                        className="primary-button"
                        aria-label={`${activeSession ? "Resume" : "Start"} ${routine.title}`}
                        onClick={() => {
                          if (activeSession && onResumeLiveSession) {
                            onResumeLiveSession(activeSession);
                          } else {
                            handleRequestStartRoutine(routine);
                          }
                        }}
                      >
                        {activeSession ? "Resume" : "Start"}
                      </button>
                      <button
                        type="button"
                        className="secondary-button"
                        aria-label={`Edit ${routine.title}`}
                        onClick={() => handleOpenEditRoutine(routine)}
                      >
                        Edit
                      </button>
                    </div>
                  </article>
                </li>
              );
            })}
          </ul>
        </section>
      )}

      <button
        type="button"
        className="home-drawing-card"
        onClick={onOpenDrawingSpace}
      >
        <span className="home-drawing-card-main">
          <span className="home-routine-icon-frame" aria-hidden="true">
            <span style={{ fontSize: "1.5rem", lineHeight: 1 }}>🎨</span>
          </span>
          <span className="home-drawing-card-text">
            <span className="home-drawing-card-title">Drawing Space</span>
            <span className="home-drawing-card-meta">{iconCountLabel}</span>
          </span>
        </span>
        <span className="home-drawing-card-action" aria-hidden="true">
          Open →
        </span>
      </button>

      {showInstallCard && (
        <section className="install-card" aria-label="Install on Home Screen">
          <h2 className="card-heading">Install on Home Screen</h2>
          <p className="card-copy">
            {isIosSafari
              ? "Tap Share → Add to Home Screen to keep Rootines one tap away for full-screen timers and offline routines."
              : "Keep Rootines one tap away for full-screen timers and reliable offline routines."}
          </p>
          <div className="install-actions">
            {canPromptInstall && onPromptInstall && (
              <button
                type="button"
                className="primary-button"
                onClick={onPromptInstall}
              >
                Install App
              </button>
            )}
            <button
              type="button"
              className="secondary-button"
              onClick={onDismissInstall}
            >
              Dismiss
            </button>
          </div>
        </section>
      )}

      {activeChild && (
        <TreeGardenProgressSheet
          isOpen={progressSheetOpen}
          child={activeChild}
          routines={routines}
          isChristmas={isChristmas}
          onClose={() => setProgressSheetOpen(false)}
          onOpenParentsCorner={() => {
            setProgressSheetOpen(false);
            onOpenParentsCorner();
          }}
        />
      )}

      <StartDeadlinePromptSheet
        routine={routinePendingStart}
        onClose={() => setRoutinePendingStart(null)}
        onStartWithDeadline={(routine, targetEpochMillis) => {
          setRoutinePendingStart(null);
          onStartRoutine(routine, targetEpochMillis);
        }}
      />

      <RoutineEditorSheet
        isOpen={editorOpen}
        routine={editingRoutine}
        isChristmas={isChristmas}
        onClose={() => setEditorOpen(false)}
        onEditCustomIcon={
          onEditCustomIconFromPicker
            ? (iconId) => {
                onEditCustomIconFromPicker(iconId);
              }
            : undefined
        }
      />
    </div>
  );
}
