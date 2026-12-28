import { useEffect, useState } from "react";
import {
  TreeGroveCodec,
  TreeGrowthEngine,
  type ChildProfile
} from "@rootines/domain";
import { AccessibleSwitchRow } from "../../components/AccessibleSwitchRow";
import { ModalSheet } from "../../components/ModalSheet";
import "../../components/shared.css";
import "./home.css";

export interface PlantNewTreeModalProps {
  isOpen: boolean;
  child: ChildProfile;
  busy?: boolean;
  onClose: () => void;
  onConfirm: (keepIncentive: boolean) => void | Promise<void>;
}

/**
 * Confirmation & celebration modal for archiving a grown tree into a child's Grove
 * and planting a fresh 0 ★ Tiny Sprout (AC-TG3, AC-TG4).
 */
export function PlantNewTreeModal({
  isOpen,
  child,
  busy = false,
  onClose,
  onConfirm
}: PlantNewTreeModalProps) {
  const [keepIncentive, setKeepIncentive] = useState(false);
  const savedTitle = TreeGroveCodec.sanitizeIncentiveTitle(child.treeIncentiveTitle);
  const displayReward = savedTitle || "Grown Tree Reward";
  const treeState = TreeGrowthEngine.evaluate(child.onTimeCompletions, child.totalCompletions);

  useEffect(() => {
    if (isOpen) {
      setKeepIncentive(false);
    }
  }, [isOpen, child.id]);

  return (
    <ModalSheet
      isOpen={isOpen}
      title="Plant a New Tree?"
      onClose={onClose}
      testId="plant-new-tree-modal"
      footer={
        <div className="modal-footer-stack">
          <button
            type="button"
            className="primary-button"
            disabled={busy}
            onClick={() => void onConfirm(keepIncentive)}
          >
            <span aria-hidden="true">🌱</span>
            <span>{busy ? "Planting…" : "Confirm & Plant New Tree!"}</span>
          </button>
          <button
            type="button"
            className="secondary-button"
            disabled={busy}
            onClick={onClose}
          >
            Not Yet — Keep Current Tree
          </button>
        </div>
      }
    >
      <div className="tree-incentive-card tree-incentive-card--reached tree-plant-celebration">
        <div className="tree-plant-celebration-emoji" aria-hidden="true">
          🎉🌳🎁
        </div>
        <h3 className="tree-incentive-reward-title">{displayReward}</h3>
        <p className="card-copy">
          {child.name} earned {child.onTimeCompletions}{" "}
          {child.onTimeCompletions === 1 ? "★" : "★"} and grew a {treeState.stage.title}!
        </p>
      </div>

      <div className="tree-plant-details">
        <h3 className="section-heading">What happens next</h3>
        <ul className="tree-plant-list">
          <li>
            This grown tree and reward are saved in <strong>{child.name}&apos;s Grove</strong>.
          </li>
          <li>
            {child.name}&apos;s active tree restarts as a fresh <strong>Tiny Sprout (0 ★)</strong>{" "}
            to grow again.
          </li>
          <li>Routine lifetime star counts stay untouched.</li>
        </ul>
      </div>

      {savedTitle.length > 0 ? (
        <AccessibleSwitchRow
          title={`Keep "${savedTitle}" as the next tree goal`}
          description="Leave off to pick a brand-new reward next time."
          checked={keepIncentive}
          onToggle={() => setKeepIncentive((prev) => !prev)}
        />
      ) : null}
    </ModalSheet>
  );
}
