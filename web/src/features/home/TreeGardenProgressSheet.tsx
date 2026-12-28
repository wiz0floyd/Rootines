import { useMemo, useState } from "react";
import {
  TREE_STAGES,
  TreeGroveCodec,
  TreeGrowthEngine,
  type ChildProfile,
  type Routine,
  type TreeGroveEntry
} from "@rootines/domain";
import { GrowingTreeIllustration } from "../../components/GrowingTreeIllustration";
import { ModalSheet } from "../../components/ModalSheet";
import "../../components/shared.css";
import "./home.css";

const GROVE_PREVIEW_COUNT = 3;

export interface TreeGardenProgressSheetProps {
  isOpen: boolean;
  child: ChildProfile;
  routines?: readonly Routine[];
  isChristmas: boolean;
  statusMessage?: string | null;
  onClose: () => void;
  onOpenParentsCorner: () => void;
  onOpenFullScreen?: () => void;
  onRequestClaimIncentive?: () => void;
}

function formatGroveDate(epochMillis: number): string {
  try {
    return new Date(epochMillis).toLocaleDateString(undefined, {
      month: "short",
      day: "numeric",
      year: "numeric"
    });
  } catch {
    return "";
  }
}

function stageTitleForId(stageId: string): string {
  return TREE_STAGES.find((stage) => stage.id === stageId)?.title ?? "Mighty Starlight Tree";
}

/**
 * Displays a child's Growing Tree growth details, Tree Incentive Goal & Grove trophy log,
 * 6-stage milestone ladder with non-color cues, per-routine star breakdown,
 * and the exclusive Parents Corner entry point (AC-P1HOME1 / AC-PC1 / AC-TG3 / AC-TG5).
 */
export function TreeGardenProgressSheet({
  isOpen,
  child,
  routines = [],
  isChristmas,
  statusMessage = null,
  onClose,
  onOpenParentsCorner,
  onOpenFullScreen,
  onRequestClaimIncentive
}: TreeGardenProgressSheetProps) {
  const [showAllGrove, setShowAllGrove] = useState(false);

  const treeState = TreeGrowthEngine.evaluate(child.onTimeCompletions, child.totalCompletions);
  const currentStageIndex = TREE_STAGES.findIndex((stage) => stage.id === treeState.stage.id);
  const nextStage = currentStageIndex >= 0 ? TREE_STAGES[currentStageIndex + 1] : undefined;
  const runWord = treeState.totalCompletions === 1 ? "run" : "runs";

  const incentiveTitle = TreeGroveCodec.sanitizeIncentiveTitle(child.treeIncentiveTitle);
  const incentiveTarget = TreeGroveCodec.clampTargetStars(child.treeIncentiveTargetStars);
  const hasIncentive = incentiveTitle.length > 0;
  const incentiveReached = hasIncentive && child.onTimeCompletions >= incentiveTarget;
  const incentiveRemaining = Math.max(0, incentiveTarget - child.onTimeCompletions);
  const incentivePercent = Math.min(
    100,
    Math.round((child.onTimeCompletions / Math.max(1, incentiveTarget)) * 100)
  );

  const groveEntries = useMemo<TreeGroveEntry[]>(() => {
    const out: TreeGroveEntry[] = [];
    for (const raw of child.treeGroveHistory ?? []) {
      const decoded = TreeGroveCodec.decode(raw);
      if (decoded) out.push(decoded);
    }
    return out;
  }, [child.treeGroveHistory]);

  const visibleGroveEntries = showAllGrove
    ? groveEntries
    : groveEntries.slice(0, GROVE_PREVIEW_COUNT);

  const routineBreakdown = routines
    .filter((r) => !r.oneTime)
    .map((r) => {
      const onTime = r.childOnTimeCounts[child.id] ?? r.onTimeCompletions;
      const total = Math.max(r.childTotalCounts[child.id] ?? r.totalCompletions, onTime);
      return { id: r.id, title: r.title, onTime, total };
    });

  return (
    <ModalSheet
      isOpen={isOpen}
      title={`${child.name}'s Growing Tree`}
      onClose={onClose}
      testId="tree-garden-progress-sheet"
      footer={
        <div className="modal-footer-stack">
          <button
            type="button"
            className="secondary-button tree-parents-button"
            onClick={onOpenParentsCorner}
          >
            <span className="tree-parents-button-inner">
              <span aria-hidden="true">🛡️</span>
              <span className="tree-parents-button-text">
                <span>Parents: Adjust Stars &amp; Tools</span>
                <span className="tree-parents-button-sub">
                  Adjust stars, tree rewards, kids &amp; sync
                </span>
              </span>
              <span aria-hidden="true">›</span>
            </span>
          </button>
          <button
            type="button"
            className="primary-button tree-keep-growing-button"
            onClick={onClose}
          >
            Keep Growing!
          </button>
        </div>
      }
    >
      {statusMessage ? (
        <div className="inline-alert inline-alert--success" role="status" aria-live="polite">
          <span aria-hidden="true">✓</span>
          <span>{statusMessage}</span>
        </div>
      ) : null}

      <div className="tree-sheet-hero">
        {onOpenFullScreen ? (
          <button
            type="button"
            className="home-tree-hero-portrait"
            aria-label={`Zoom in on ${child.name}'s Growing Tree`}
            onClick={onOpenFullScreen}
          >
            <GrowingTreeIllustration
              onTimeCompletions={child.onTimeCompletions}
              totalCompletions={child.totalCompletions}
              isChristmas={isChristmas}
              size={110}
              showStarBadge={false}
            />
            <span className="home-tree-expand-badge" aria-hidden="true">
              ⤢
            </span>
          </button>
        ) : (
          <GrowingTreeIllustration
            onTimeCompletions={child.onTimeCompletions}
            totalCompletions={child.totalCompletions}
            isChristmas={isChristmas}
            size={110}
            showStarBadge={false}
          />
        )}
        <div className="tree-sheet-hero-body">
          <h3 className="home-tree-hero-title">{treeState.stage.title}</h3>
          <p className="tree-sheet-stats">
            {treeState.totalOnTimeCompletions} ★ earned · {treeState.totalCompletions} {runWord}
          </p>
          <p className="card-copy">{treeState.stage.subtitle}</p>
          <p className="tree-sheet-progress-caption">
            {nextStage
              ? `${treeState.remainingToNextStage} more ★ to reach ${nextStage.title}`
              : "Top tree stage reached!"}
          </p>
          {onOpenFullScreen && (
            <button
              type="button"
              className="secondary-button tree-sheet-fullscreen-btn"
              onClick={onOpenFullScreen}
            >
              <span aria-hidden="true">⤢</span>
              <span>Full Screen</span>
            </button>
          )}
        </div>
      </div>

      {hasIncentive ? (
        <section
          className={`tree-incentive-card ${
            incentiveReached ? "tree-incentive-card--reached" : ""
          }`.trim()}
          aria-labelledby="tree-incentive-heading"
          data-testid="tree-incentive-section"
        >
          <div className="tree-incentive-header">
            <h3 id="tree-incentive-heading" className="section-heading">
              <span aria-hidden="true">{incentiveReached ? "🎉 " : "🎁 "}</span>
              <span>{incentiveReached ? "Incentive Reached!" : "Tree Incentive Goal"}</span>
            </h3>
            <span className="badge-pill tree-incentive-count-badge">
              <span>
                {child.onTimeCompletions} / {incentiveTarget}
              </span>
              <span aria-hidden="true"> ★</span>
              <span className="visually-hidden"> stars</span>
            </span>
          </div>
          <p className="tree-incentive-reward-title">{incentiveTitle}</p>
          <div
            className="tree-progress-track"
            role="progressbar"
            aria-label="Tree incentive progress"
            aria-valuemin={0}
            aria-valuemax={incentiveTarget}
            aria-valuenow={Math.min(child.onTimeCompletions, incentiveTarget)}
            aria-valuetext={`${child.onTimeCompletions} of ${incentiveTarget} stars${
              incentiveReached ? ", goal reached" : ""
            }`}
          >
            <div
              className={`tree-progress-fill ${
                incentiveReached ? "tree-progress-fill--gold" : ""
              }`.trim()}
              style={{
                width: `${Math.max(incentivePercent, child.onTimeCompletions > 0 ? 8 : 4)}%`
              }}
            />
          </div>
          {incentiveReached ? (
            <>
              <p className="card-copy">
                Celebrate your reward, save this tree to {child.name}&apos;s Grove, and plant a
                fresh sprout!
              </p>
              {onRequestClaimIncentive ? (
                <button
                  type="button"
                  className="primary-button tree-claim-incentive-button"
                  onClick={onRequestClaimIncentive}
                >
                  <span aria-hidden="true">🌱</span>
                  <span>Claim Reward &amp; Plant New Tree</span>
                </button>
              ) : null}
            </>
          ) : (
            <p className="card-copy">
              {incentiveRemaining} more ★ to unlock &ldquo;{incentiveTitle}&rdquo; and plant a new
              tree!
            </p>
          )}
        </section>
      ) : null}

      {groveEntries.length > 0 ? (
        <section aria-labelledby="tree-grove-heading" data-testid="tree-grove-section">
          <div className="tree-grove-header">
            <h3 id="tree-grove-heading" className="section-heading">
              <span aria-hidden="true">🌳 </span>
              <span>{child.name}&apos;s Grove</span>
            </h3>
            <span className="badge-pill">
              {groveEntries.length} {groveEntries.length === 1 ? "tree" : "trees"}
            </span>
          </div>
          <ul className="tree-stage-ladder" aria-label={`${child.name}'s grown trees`}>
            {visibleGroveEntries.map((entry) => (
              <li key={entry.id} className="tree-stage-item tree-grove-item">
                <div className="tree-stage-item-main">
                  <span className="tree-stage-item-title">
                    <span aria-hidden="true">🎁 </span>
                    <span>{entry.rewardTitle}</span>
                  </span>
                  <span className="tree-stage-item-req">
                    {stageTitleForId(entry.stageId)}
                    {entry.completedAtEpochMillis > 0
                      ? ` · ${formatGroveDate(entry.completedAtEpochMillis)}`
                      : ""}
                  </span>
                </div>
                <span className="badge-pill tree-grove-star-badge">
                  <span>{entry.starsEarned}</span>
                  <span aria-hidden="true"> ★</span>
                  <span className="visually-hidden"> stars</span>
                </span>
              </li>
            ))}
          </ul>
          {groveEntries.length > GROVE_PREVIEW_COUNT ? (
            <button
              type="button"
              className="secondary-button tree-grove-toggle-btn"
              onClick={() => setShowAllGrove((prev) => !prev)}
            >
              {showAllGrove
                ? "Show fewer grown trees"
                : `Show all ${groveEntries.length} grown trees`}
            </button>
          ) : null}
        </section>
      ) : null}

      {routineBreakdown.length > 0 ? (
        <section aria-labelledby="tree-routine-stars-heading">
          <h3 id="tree-routine-stars-heading" className="section-heading">
            On-Time Stars by Routine
          </h3>
          <ul className="tree-stage-ladder" aria-label="On-time stars by routine">
            {routineBreakdown.map((item) => (
              <li key={item.id} className="tree-stage-item">
                <div className="tree-stage-item-main">
                  <span className="tree-stage-item-title">{item.title}</span>
                  <span className="tree-stage-item-req">
                    {item.total} {item.total === 1 ? "run" : "runs"}
                  </span>
                </div>
                <span className="badge-pill">{item.onTime} ★</span>
              </li>
            ))}
          </ul>
        </section>
      ) : null}

      <section aria-labelledby="tree-stages-heading">
        <h3 id="tree-stages-heading" className="section-heading">
          Growth Stages
        </h3>
        <ol className="tree-stage-ladder" aria-label="Growing Tree stages">
          {TREE_STAGES.map((stage) => {
            const isUnlocked = treeState.totalOnTimeCompletions >= stage.minOnTimeCompletions;
            const isCurrent = treeState.stage.id === stage.id;
            const starsNeeded = Math.max(
              0,
              stage.minOnTimeCompletions - treeState.totalOnTimeCompletions
            );

            const itemClasses = [
              "tree-stage-item",
              isUnlocked ? "tree-stage-item--unlocked" : "",
              isCurrent ? "tree-stage-item--current" : ""
            ]
              .filter(Boolean)
              .join(" ");

            return (
              <li
                key={stage.id}
                className={itemClasses}
                aria-current={isCurrent ? "step" : undefined}
              >
                <div className="tree-stage-item-main">
                  <span className="tree-stage-item-title">{stage.title}</span>
                  <span className="tree-stage-item-req">
                    {stage.minOnTimeCompletions === 0
                      ? "Starting stage · 0 ★"
                      : `Unlocks at ${stage.minOnTimeCompletions} ★`}
                  </span>
                </div>
                {isCurrent ? (
                  <span className="badge-pill">
                    <span aria-hidden="true">✓</span>
                    <span>Current</span>
                  </span>
                ) : isUnlocked ? (
                  <span className="badge-pill">
                    <span aria-hidden="true">✓</span>
                    <span>Unlocked</span>
                  </span>
                ) : (
                  <span className="badge-pill badge-pill--muted">{starsNeeded} more ★</span>
                )}
              </li>
            );
          })}
        </ol>
      </section>
    </ModalSheet>
  );
}
