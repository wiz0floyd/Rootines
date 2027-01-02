import { useMemo, useState } from "react";
import {
  RoutineReminderCalculator,
  TreeGroveCodec,
  TreeGrowthEngine,
  effectivePlannedSeconds,
  resolvedRoutineIconKey,
  type ChildProfile,
  type LiveRoutineSession,
  type Routine
} from "@rootines/domain";
import { playCue } from "../../audio/chimeAudioEngine";
import { GrowingTreeIllustration } from "../../components/GrowingTreeIllustration";
import { IconPreview, hasResolvedCustomIcon } from "../../components/IconPreview";
import { paperStackDepth } from "../../components/paperStack";
import { SortableList, type SortableItemControls } from "../../components/SortableList";
import { useRoutineStore, type CloudSyncState } from "../../data/routineStore";
import { ParentGateModal } from "../parents/ParentGateModal";
import { StarCheck } from "../stars/StarCheck";
import { isInLaunchWindow, resolveScheduledTargetEpochMillis } from "../../timer/timerEngine";
import { ChildProfileSheet } from "./ChildProfileSheet";
import {
  OneTimeStarterSheet,
  buildOneTimeDraftFromTemplate,
  type OneTimeStarterTemplate
} from "./OneTimeStarterSheet";
import { PlantNewTreeModal } from "./PlantNewTreeModal";
import { RoutineEditorSheet } from "./RoutineEditorSheet";
import { StartDeadlinePromptSheet } from "./StartDeadlinePromptSheet";
import { TreeFullScreenModal } from "./TreeFullScreenModal";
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
  onPreviewRoutine: (routine: Routine) => void;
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

function formatBannerTime(ms: number): string {
  const totalSec = Math.max(0, Math.ceil(ms / 1000));
  const mins = Math.floor(totalSec / 60);
  const secs = totalSec % 60;
  return `${mins}:${String(secs).padStart(2, "0")}`;
}

export function findActiveSession(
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
 * Android-parity Home screen for Rootines Phase 1 PWA:
 * - Always-visible color-tinted ChildProfileSwitcherStrip (+ Add Child & tap-selected to edit)
 * - Rich ActiveRoutineResumeBanner with step medallion, live time & progress bar
 * - Growing Tree Hero Card (gold star pill, 12 canopy stars, Christmas holly accent)
 * - Drawing Space card directly below Growing Tree and above Daily Routines
 * - Full RoutinePalettes-tinted Routine Cards with Duplicate/Copy, star badge & One-Time Starter Sheet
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
  onPreviewRoutine,
  onOpenDrawingSpace,
  onOpenParentsCorner,
  onEditCustomIconFromPicker
}: HomeScreenProps) {
  const {
    isReady,
    householdId,
    authUser,
    children,
    selectedChild,
    routines,
    customIcons,
    liveSessions,
    parentSettings,
    syncStatus,
    updateParentSettings,
    reorderRoutines,
    duplicateRoutine,
    redeemTreeIncentive
  } = useRoutineStore();

  const [progressSheetOpen, setProgressSheetOpen] = useState(false);
  const [fullScreenTreeOpen, setFullScreenTreeOpen] = useState(false);
  const [claimGateOpen, setClaimGateOpen] = useState(false);
  const [plantModalOpen, setPlantModalOpen] = useState(false);
  const [plantingTree, setPlantingTree] = useState(false);
  const [treeSheetStatus, setTreeSheetStatus] = useState<string | null>(null);
  const [editorOpen, setEditorOpen] = useState(false);
  const [editingRoutine, setEditingRoutine] = useState<Routine | null>(null);
  const [routinePendingStart, setRoutinePendingStart] = useState<Routine | null>(null);
  const [childSheetOpen, setChildSheetOpen] = useState(false);
  const [editingChild, setEditingChild] = useState<ChildProfile | null>(null);
  const [oneTimeStarterOpen, setOneTimeStarterOpen] = useState(false);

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

  const activeChildIds = useMemo(
    () => new Set(activeLiveSessions.map((session) => session.childId)),
    [activeLiveSessions]
  );

  const handleRequestStartRoutine = (routine: Routine) => {
    const now = Date.now();
    const scheduled = resolveScheduledTargetEpochMillis(routine, now);
    if (scheduled === null) {
      onStartRoutine(routine, null);
      return;
    }
    if (isInLaunchWindow(scheduled, now)) {
      onStartRoutine(routine, scheduled);
      return;
    }
    setRoutinePendingStart(routine);
  };

  // Empty assignment means All Kids.
  const visibleRoutines = useMemo(
    () =>
      routines.filter(
        (routine) =>
          !activeChild ||
          routine.assignedChildIds.length === 0 ||
          routine.assignedChildIds.includes(activeChild.id)
      ),
    [routines, activeChild]
  );
  const dailyRoutines = useMemo(
    () => visibleRoutines.filter((routine) => !routine.oneTime),
    [visibleRoutines]
  );
  const oneTimeRoutines = useMemo(
    () => visibleRoutines.filter((routine) => routine.oneTime),
    [visibleRoutines]
  );

  const syncPill = getSyncPillInfo(syncStatus.state);

  const handleOpenNewRoutine = () => {
    setEditingRoutine(null);
    setEditorOpen(true);
  };

  const handleOpenEditRoutine = (routine: Routine) => {
    setEditingRoutine(routine);
    setEditorOpen(true);
  };

  const handleSelectOneTimeTemplate = (template: OneTimeStarterTemplate) => {
    const draft = buildOneTimeDraftFromTemplate(
      template,
      householdId,
      authUser?.id ?? "local_user"
    );
    setOneTimeStarterOpen(false);
    setEditingRoutine(draft);
    setEditorOpen(true);
  };

  const handleReorderDaily = (orderedDailyIds: string[]) => {
    // Refill only the visible daily slots so hidden routines keep their place.
    const moved = new Set(orderedDailyIds);
    let next = 0;
    void reorderRoutines(
      routines.map((routine) =>
        moved.has(routine.id) ? orderedDailyIds[next++]! : routine.id
      )
    );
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
  const activeIncentiveTitle = TreeGroveCodec.sanitizeIncentiveTitle(
    activeChild?.treeIncentiveTitle
  );
  const activeIncentiveTarget = TreeGroveCodec.clampTargetStars(
    activeChild?.treeIncentiveTargetStars
  );
  const hasActiveIncentive = activeIncentiveTitle.length > 0;
  const activeIncentiveReached =
    hasActiveIncentive && (activeChild?.onTimeCompletions ?? 0) >= activeIncentiveTarget;
  const activeIncentiveRemaining = Math.max(
    0,
    activeIncentiveTarget - (activeChild?.onTimeCompletions ?? 0)
  );
  const activeGroveCount = (activeChild?.treeGroveHistory ?? []).length;
  const progressPercent = hasActiveIncentive
    ? Math.min(
        100,
        Math.round(((activeChild?.onTimeCompletions ?? 0) / Math.max(1, activeIncentiveTarget)) * 100)
      )
    : Math.round(treeState.progressToNextStage * 100);

  const handleRequestClaimIncentive = () => {
    setTreeSheetStatus(null);
    if (parentSettings.requireParentGate) {
      setProgressSheetOpen(false);
      setClaimGateOpen(true);
    } else {
      setProgressSheetOpen(false);
      setPlantModalOpen(true);
    }
  };

  const handleConfirmPlantNewTree = async (keepIncentive: boolean) => {
    if (!activeChild || plantingTree) return;
    setPlantingTree(true);
    try {
      await redeemTreeIncentive(activeChild.id, { keepIncentive });
      if (parentSettings.chimesEnabled) {
        playCue("fanfare");
      }
      setPlantModalOpen(false);
      setTreeSheetStatus(
        `Fresh Tiny Sprout planted! Saved to ${activeChild.name}'s Grove.`
      );
      setProgressSheetOpen(true);
    } finally {
      setPlantingTree(false);
    }
  };
  const iconCountLabel =
    customIcons.length === 1
      ? "1 saved drawing or photo"
      : `${customIcons.length} saved drawings & photos`;

  const renderRoutineCard = (
    routine: Routine,
    reorderControls?: SortableItemControls
  ) => {
    const scheduleSummary = RoutineReminderCalculator.formatScheduleSummary(routine);
    const activeSession = findActiveSession(routine, liveSessions, activeChild?.id);
    const active = Boolean(activeSession);
    const assignedNames = resolveAssignedChildNames(routine, children);
    const totalMinutes = computeRoutineTotalMinutes(routine);
    const stepWord = routine.segments.length === 1 ? "step" : "steps";
    const flexCount = routine.segments.filter((seg) => seg.flexible).length;
    const routineIconKey = resolvedRoutineIconKey(routine);
    const isCustomRoutineIcon = hasResolvedCustomIcon(routineIconKey, customIcons);
    const routineStars = activeChild
      ? (routine.childOnTimeCounts[activeChild.id] ?? routine.onTimeCompletions)
      : routine.onTimeCompletions;

    return (
      <article
        className={[
          "home-routine-card",
          active ? "home-routine-card--active" : "",
          routine.oneTime ? "home-routine-card--onetime" : ""
        ]
          .filter(Boolean)
          .join(" ")}
        data-routine-theme={routine.themeKey || "meadow"}
        data-paper-stack={paperStackDepth(routine.segments.length)}
      >
        <div className="home-routine-top">
          <div className="home-routine-info">
            <span
              className={[
                "home-routine-icon-frame",
                isCustomRoutineIcon ? "home-routine-icon-frame--custom" : "",
                routine.oneTime ? "home-routine-icon-frame--onetime" : ""
              ]
                .filter(Boolean)
                .join(" ")}
            >
              <IconPreview
                iconKey={routineIconKey}
                customIcons={customIcons}
                size={isCustomRoutineIcon ? 60 : 38}
                frameless={isCustomRoutineIcon}
                decorative
              />
            </span>
            <div className="home-routine-text">
              <div className="home-routine-title-row">
                <h3 className="home-routine-title">{routine.title}</h3>
                {!routine.oneTime && (
                  <span
                    className="home-routine-star-pill"
                    aria-label={`${routineStars} on-time stars`}
                  >
                    <span aria-hidden="true">★</span>
                    <span>{routineStars}</span>
                  </span>
                )}
              </div>
              <p className="home-routine-meta">
                {routine.segments.length} {stepWord} · {totalMinutes} min
              </p>
            </div>
            {!active && (
              <>
                <span className="home-routine-preview-chevron" aria-hidden="true">›</span>
                <button
                  type="button"
                  className="home-routine-preview-btn"
                  data-testid={`home-routine-preview-btn-${routine.id}`}
                  aria-label={`Preview ${routine.title}`}
                  onClick={() => onPreviewRoutine(routine)}
                />
              </>
            )}
          </div>
          {reorderControls ? reorderControls.renderDragHandle() : null}
        </div>

        {reorderControls && parentSettings.showReorderButtons ? (
          <div className="home-routine-move-row">
            {reorderControls.renderMoveButtons()}
          </div>
        ) : null}

        {(routine.oneTime || flexCount > 0 || scheduleSummary || active || assignedNames.length > 0) && (
          <div className="home-routine-badges">
            {active && (
              <span className="badge-pill">
                <span aria-hidden="true">●</span>
                <span>Active now</span>
              </span>
            )}
            {routine.oneTime && (
              <span className="badge-pill badge-pill--muted">
                <span aria-hidden="true">✨</span>
                <span>One-Time</span>
              </span>
            )}
            {flexCount > 0 && (
              <span className="badge-pill badge-pill--muted">
                <span aria-hidden="true">🌿</span>
                <span>{flexCount} flex</span>
              </span>
            )}
            {assignedNames.length > 0 && (
              <span className="badge-pill badge-pill--muted">
                <span aria-hidden="true">{assignedNames.length > 1 ? "👥" : "👤"}</span>
                <span>For {assignedNames.join(", ")}</span>
              </span>
            )}
            {scheduleSummary && (
              <span className="badge-pill badge-pill--muted">
                <span aria-hidden="true">{routine.startReminderEnabled ? "🔔" : "🕒"}</span>
                <span>{scheduleSummary}</span>
              </span>
            )}
          </div>
        )}

        <div className="home-routine-actions">
          <button
            type="button"
            className="primary-button home-routine-start-btn"
            data-testid={`home-routine-start-btn-${routine.id}`}
            aria-label={`${activeSession ? "View" : "Start"} ${routine.title}`}
            onClick={() => {
              if (activeSession && onResumeLiveSession) {
                onResumeLiveSession(activeSession);
              } else {
                handleRequestStartRoutine(routine);
              }
            }}
          >
            <span aria-hidden="true">▶</span>
            <span>{activeSession ? "View" : "Start"}</span>
          </button>
          <button
            type="button"
            className="sketch-icon-button home-routine-copy-btn"
            aria-label={`Duplicate ${routine.title}`}
            onClick={() => void duplicateRoutine(routine.id)}
          >
            <svg
              viewBox="0 0 24 24"
              width="20"
              height="20"
              fill="none"
              stroke="currentColor"
              strokeWidth="2.1"
              strokeLinecap="round"
              strokeLinejoin="round"
              aria-hidden="true"
            >
              <rect x="9" y="9" width="11" height="11" rx="2" />
              <path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1" />
            </svg>
          </button>
          <button
            type="button"
            className="secondary-button home-routine-edit-btn"
            aria-label={`Edit ${routine.title}`}
            onClick={() => handleOpenEditRoutine(routine)}
          >
            <span aria-hidden="true">✎</span>
            <span>Edit</span>
          </button>
        </div>
      </article>
    );
  };

  return (
    <div className="home-screen">
      {/* Always-visible Android-parity Child Profile Switcher Strip */}
      <div
        className="home-child-switcher"
        role="group"
        aria-label="Choose child profile"
        data-testid="child-profile-switcher"
      >
        {children.map((child) => {
          const isSelected = child.id === activeChild?.id;
          const isRunning = activeChildIds.has(child.id);
          return (
            <button
              key={child.id}
              type="button"
              className="choice-pill home-child-chip"
              data-pencil-color={child.colorKey || "mint"}
              aria-pressed={isSelected}
              onClick={() => {
                if (isSelected) {
                  setEditingChild(child);
                  setChildSheetOpen(true);
                } else {
                  void updateParentSettings({ selectedChildId: child.id });
                }
              }}
            >
              <span className="home-child-avatar-wrap" aria-hidden="true">
                <IconPreview
                  iconKey={child.avatarIconKey}
                  customIcons={customIcons}
                  size={24}
                  decorative
                />
                {isRunning && <span className="home-child-live-dot" />}
              </span>
              <span>{child.name}</span>
              {isSelected ? (
                <>
                  <span className="home-child-edit-cue" aria-hidden="true">
                    ✎
                  </span>
                  <span className="visually-hidden">, selected — tap to edit profile</span>
                </>
              ) : (
                <span className="home-child-stars">{child.onTimeCompletions} ★</span>
              )}
            </button>
          );
        })}
        <button
          type="button"
          className="choice-pill home-child-add-chip"
          onClick={() => {
            setEditingChild(null);
            setChildSheetOpen(true);
          }}
        >
          <span aria-hidden="true">+</span>
          <span>Add Child</span>
        </button>
      </div>

      <StarCheck />

      {activeLiveSessions.length > 0 && onResumeLiveSession && (
        <section
          className="story-card home-active-banner"
          aria-label="Active routines in progress"
          data-testid="active-routine-resume-banner"
        >
          {activeLiveSessions.map((session) => {
            const segments = session.routineSnapshot.segments;
            const currentSeg = segments[session.currentSegmentIndex] ?? segments[0];
            const completedCount = session.completedSegmentIds.length;
            const totalCount = Math.max(1, segments.length);
            const pct = Math.min(100, Math.round((completedCount / totalCount) * 100));
            const remainingMs =
              session.status === "paused"
                ? session.pausedRemainingMillis
                : Math.max(0, session.segmentEndEpochMillis - Date.now());
            const timeLabel =
              session.status === "paused"
                ? `Paused · ${formatBannerTime(remainingMs)} left`
                : remainingMs > 0
                  ? `${formatBannerTime(remainingMs)} left`
                  : "Overtime";

            return (
              <div
                key={session.childId}
                className="home-active-banner-item"
                data-routine-theme={session.routineSnapshot.themeKey || "meadow"}
              >
                <div className="home-active-banner-row">
                  <div className="home-active-banner-main">
                    {currentSeg && (
                      <span
                        className="home-active-banner-icon"
                        data-pencil-color={currentSeg.colorKey || "mint"}
                        aria-hidden="true"
                      >
                        <IconPreview
                          iconKey={currentSeg.iconKey}
                          customIcons={customIcons}
                          size={30}
                          decorative
                        />
                      </span>
                    )}
                    <div className="home-routine-text">
                      <div className="home-active-banner-badges">
                        <span className="badge-pill">
                          <span aria-hidden="true">●</span>
                          <span>{session.childName} active now</span>
                        </span>
                        <span className="home-active-banner-time">{timeLabel}</span>
                      </div>
                      <p className="home-active-banner-title">
                        {currentSeg ? `${currentSeg.title} · ` : ""}
                        {session.routineSnapshot.title}
                      </p>
                      {session.updatedByName && (
                        <p className="home-routine-meta">Updated by {session.updatedByName}</p>
                      )}
                    </div>
                  </div>
                  <button
                    type="button"
                    className="primary-button home-active-banner-resume"
                    data-testid={`home-active-banner-open-${session.childId}`}
                    aria-label={`View ${session.childName}'s ${session.routineSnapshot.title}`}
                    onClick={() => onResumeLiveSession(session)}
                  >
                    View {session.childName}
                  </button>
                </div>
                <div className="tree-progress-track" aria-hidden="true">
                  <div
                    className="tree-progress-fill"
                    style={{ width: `${Math.max(pct, 6)}%` }}
                  />
                </div>
              </div>
            );
          })}
        </section>
      )}

      {activeChild && (
        <div
          className={`home-tree-hero ${isChristmas ? "home-tree-hero--christmas" : ""}`.trim()}
        >
          <button
            type="button"
            className="home-tree-hero-portrait"
            data-testid="home-tree-zoom-button"
            aria-label={`Zoom in on ${activeChild.name}'s Growing Tree`}
            onClick={() => setFullScreenTreeOpen(true)}
          >
            <GrowingTreeIllustration
              onTimeCompletions={activeChild.onTimeCompletions}
              totalCompletions={activeChild.totalCompletions}
              isChristmas={isChristmas}
              size={104}
              showStarBadge={false}
            />
            <span className="home-tree-expand-badge" aria-hidden="true">
              ⤢
            </span>
          </button>
          <button
            type="button"
            className="home-tree-hero-body"
            data-testid="home-tree-progress-button"
            data-crayon-tap-size="big"
            onClick={() => {
              setTreeSheetStatus(null);
              setProgressSheetOpen(true);
            }}
          >
            <span className="home-tree-hero-badges">
              <span className="home-tree-star-pill">
                <span aria-hidden="true">★</span>
                <span>
                  {treeState.totalOnTimeCompletions}{" "}
                  {treeState.totalOnTimeCompletions === 1 ? "star" : "stars"}
                </span>
              </span>
              {activeGroveCount > 0 ? (
                <span className="badge-pill home-tree-grove-pill">
                  <span aria-hidden="true">🌳</span>
                  <span>{activeGroveCount}</span>
                  <span className="visually-hidden">
                    {" "}
                    {activeGroveCount === 1 ? "tree grown in Grove" : "trees grown in Grove"}
                  </span>
                </span>
              ) : null}
            </span>
            <span className="home-tree-hero-title">
              {children.length > 1 ? `${activeChild.name} · ` : ""}
              {treeState.stage.title}
            </span>
            {activeIncentiveReached ? (
              <span className="home-tree-incentive-ready-pill">
                <span aria-hidden="true">🎁</span>
                <span>Ready! {activeIncentiveTitle}</span>
              </span>
            ) : hasActiveIncentive ? (
              <span className="home-tree-hero-subtitle">
                <span aria-hidden="true">🎁 </span>
                {activeIncentiveTitle} · {activeIncentiveRemaining} more ★
              </span>
            ) : (
              <span className="home-tree-hero-subtitle">
                {treeState.remainingToNextStage > 0
                  ? `${treeState.remainingToNextStage} more ★ to next stage`
                  : "Top tree stage reached!"}
              </span>
            )}
            <span className="tree-progress-track" aria-hidden="true">
              <span
                className={`tree-progress-fill ${
                  activeIncentiveReached ? "tree-progress-fill--gold" : ""
                }`.trim()}
                style={{
                  width: `${Math.max(progressPercent, treeState.totalOnTimeCompletions > 0 ? 8 : 4)}%`
                }}
              />
            </span>
            <span className="visually-hidden">Tap to view progress and parent tools</span>
          </button>
        </div>
      )}

      {/* Android-parity Drawing Space card directly below Growing Tree and above Daily Routines */}
      <button
        type="button"
        className="home-drawing-card"
        data-pencil-color="lavender"
        data-testid="home-drawing-button"
        onClick={onOpenDrawingSpace}
      >
        <span className="home-drawing-card-main">
          <span className="home-drawing-icon-badge" aria-hidden="true">
            <span style={{ fontSize: "1.4rem", lineHeight: 1 }}>🎨</span>
          </span>
          <span className="home-drawing-card-text">
            <span className="home-drawing-card-title">Drawing Space</span>
            <span className="home-drawing-card-meta">
              Draw or upload custom icons · {iconCountLabel}
            </span>
          </span>
        </span>
        <span className="home-drawing-card-action" aria-hidden="true">
          ›
        </span>
      </button>

      <section className="home-section" aria-labelledby="daily-routines-heading">
        <div className="home-section-header">
          <div className="home-section-title-group">
            <h2 id="daily-routines-heading" className="section-heading">
              {children.length > 1 && activeChild
                ? `${activeChild.name}'s Routines`
                : "Daily Routines"}
            </h2>
            <span className="badge-pill badge-pill--muted">
              {dailyRoutines.length} saved
            </span>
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
            <button
              type="button"
              className="secondary-button home-onetime-cta"
              data-pencil-color="tangerine"
              onClick={() => setOneTimeStarterOpen(true)}
            >
              <span aria-hidden="true">✨</span>
              <span>One-Time</span>
            </button>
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
          <div className="empty-state home-empty-state">
            <span className="app-brand-badge home-empty-badge" aria-hidden="true">
              <svg viewBox="0 0 24 24" width="28" height="28" fill="currentColor">
                <path d="M12 2L6.5 10h2.4L5 16h5.5v4.5a1.5 1.5 0 0 0 3 0V16H19l-3.9-6h2.4L12 2z" />
              </svg>
            </span>
            <h3 className="card-heading">Plant your first routine!</h3>
            <p className="card-copy">
              Tap <strong>+ New Routine</strong> to build your daily rhythm, or try a quick{" "}
              <strong>One-Time</strong> adventure.
            </p>
          </div>
        ) : (
          <SortableList
            items={dailyRoutines}
            getKey={(routine) => routine.id}
            getLabel={(routine) => routine.title}
            onReorder={handleReorderDaily}
            showMoveButtons={parentSettings.showReorderButtons}
            ariaLabel="Daily Routines"
            renderItem={(routine, _index, controls) =>
              renderRoutineCard(routine, dailyRoutines.length > 1 ? controls : undefined)
            }
          />
        )}
      </section>

      {oneTimeRoutines.length > 0 && (
        <section className="home-section" aria-labelledby="onetime-routines-heading">
          <div className="home-section-header">
            <div className="home-section-title-group">
              <h2 id="onetime-routines-heading" className="section-heading">
                One-Time Adventures
              </h2>
              <span className="badge-pill badge-pill--muted">
                {oneTimeRoutines.length} ready
              </span>
            </div>
          </div>
          <p className="home-section-subtitle">Auto-clears when finished unless kept</p>
          <ul className="home-routine-list">
            {oneTimeRoutines.map((routine) => (
              <li key={routine.id}>{renderRoutineCard(routine)}</li>
            ))}
          </ul>
        </section>
      )}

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
        <>
          <TreeGardenProgressSheet
            isOpen={progressSheetOpen}
            child={activeChild}
            routines={visibleRoutines}
            isChristmas={isChristmas}
            statusMessage={treeSheetStatus}
            onClose={() => {
              setProgressSheetOpen(false);
              setTreeSheetStatus(null);
            }}
            onOpenParentsCorner={() => {
              setProgressSheetOpen(false);
              setTreeSheetStatus(null);
              onOpenParentsCorner();
            }}
            onOpenFullScreen={() => {
              setProgressSheetOpen(false);
              setFullScreenTreeOpen(true);
            }}
            onRequestClaimIncentive={handleRequestClaimIncentive}
          />
          <ParentGateModal
            isOpen={claimGateOpen}
            description="Ask a grown-up to solve this quick check to celebrate and plant your new tree!"
            onClose={() => {
              setClaimGateOpen(false);
              setProgressSheetOpen(true);
            }}
            onPassed={() => {
              setClaimGateOpen(false);
              setPlantModalOpen(true);
            }}
          />
          <PlantNewTreeModal
            isOpen={plantModalOpen}
            child={activeChild}
            busy={plantingTree}
            onClose={() => {
              setPlantModalOpen(false);
              setProgressSheetOpen(true);
            }}
            onConfirm={handleConfirmPlantNewTree}
          />
          <TreeFullScreenModal
            isOpen={fullScreenTreeOpen}
            child={activeChild}
            isChristmas={isChristmas}
            onClose={() => setFullScreenTreeOpen(false)}
            onOpenDetails={() => {
              setFullScreenTreeOpen(false);
              setProgressSheetOpen(true);
            }}
          />
        </>
      )}

      <ChildProfileSheet
        isOpen={childSheetOpen}
        editingChild={editingChild}
        onClose={() => setChildSheetOpen(false)}
        onEditCustomIcon={onEditCustomIconFromPicker}
      />

      <OneTimeStarterSheet
        isOpen={oneTimeStarterOpen}
        onClose={() => setOneTimeStarterOpen(false)}
        onSelectTemplate={handleSelectOneTimeTemplate}
      />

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
        onStartNow={(saved) => handleRequestStartRoutine(saved)}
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
