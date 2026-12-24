import { TREE_STAGES, TreeGrowthEngine, type ChildProfile } from "@rootines/domain";
import { GrowingTreeIllustration } from "../../components/GrowingTreeIllustration";
import { ModalSheet } from "../../components/ModalSheet";
import "../../components/shared.css";
import "./home.css";

export interface TreeGardenProgressSheetProps {
  isOpen: boolean;
  child: ChildProfile;
  isChristmas: boolean;
  onClose: () => void;
  onOpenParentsCorner: () => void;
}

/**
 * Displays a child's Growing Tree growth details, 6-stage milestone ladder
 * with non-color cues, and the exclusive Parents Corner entry point (AC-P1HOME1 / AC-PC1).
 */
export function TreeGardenProgressSheet({
  isOpen,
  child,
  isChristmas,
  onClose,
  onOpenParentsCorner
}: TreeGardenProgressSheetProps) {
  const treeState = TreeGrowthEngine.evaluate(child.onTimeCompletions, child.totalCompletions);
  const progressPercent = Math.round(treeState.progressToNextStage * 100);
  const currentStageIndex = TREE_STAGES.findIndex((stage) => stage.id === treeState.stage.id);
  const nextStage = currentStageIndex >= 0 ? TREE_STAGES[currentStageIndex + 1] : undefined;
  const runWord = treeState.totalCompletions === 1 ? "run" : "runs";

  return (
    <ModalSheet
      isOpen={isOpen}
      title={`${child.name}'s Growing Tree`}
      onClose={onClose}
      testId="tree-garden-progress-sheet"
    >
      <div className="tree-sheet-hero">
        <GrowingTreeIllustration
          onTimeCompletions={child.onTimeCompletions}
          totalCompletions={child.totalCompletions}
          isChristmas={isChristmas}
          size="hero"
        />
        <h3 className="home-tree-hero-title">{treeState.stage.title}</h3>
        <p className="tree-sheet-stats">
          {treeState.totalOnTimeCompletions} ★ earned · {treeState.totalCompletions} {runWord}
        </p>
        <p className="card-copy">{treeState.stage.subtitle}</p>
        <div
          className="tree-progress-track"
          role="progressbar"
          aria-label="Progress toward next tree stage"
          aria-valuemin={0}
          aria-valuemax={100}
          aria-valuenow={progressPercent}
        >
          <div
            className="tree-progress-fill"
            style={{ width: `${Math.max(progressPercent, treeState.totalOnTimeCompletions > 0 ? 8 : 4)}%` }}
          />
        </div>
        <p className="tree-sheet-progress-caption">
          {nextStage
            ? `${treeState.remainingToNextStage} more ★ to reach ${nextStage.title}`
            : "Top tree stage reached!"}
        </p>
      </div>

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

      <section className="tree-parents-section" aria-label="Parent tools">
        <p className="card-copy">
          Grown-ups can adjust stars, manage child profiles, themes, sound chimes, cloud sync,
          and backups in Parents Corner.
        </p>
        <button
          type="button"
          className="secondary-button tree-parents-button"
          onClick={onOpenParentsCorner}
        >
          Parents: Adjust Stars &amp; Tools
        </button>
      </section>
    </ModalSheet>
  );
}
