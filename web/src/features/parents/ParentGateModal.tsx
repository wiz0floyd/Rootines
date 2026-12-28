import { useState } from "react";
import { ParentGateChallenge, type ParentGateChallengeResult } from "@rootines/domain";
import { ModalSheet } from "../../components/ModalSheet";
import "../../components/shared.css";
import "./parents.css";

export interface ParentGateModalProps {
  isOpen: boolean;
  description?: string;
  onClose: () => void;
  onPassed: () => void;
}

function ParentGateDialog({
  description,
  onClose,
  onPassed
}: Omit<ParentGateModalProps, "isOpen">) {
  const [challenge, setChallenge] = useState<ParentGateChallengeResult>(() =>
    ParentGateChallenge.generate()
  );
  const [feedback, setFeedback] = useState<string | null>(null);

  const handleSelectOption = (value: number) => {
    if (challenge.isCorrect(value)) {
      setFeedback(null);
      onPassed();
      return;
    }
    setFeedback("Not quite — try this new question.");
    setChallenge(ParentGateChallenge.generate());
  };

  return (
    <ModalSheet
      isOpen={true}
      title="Parent Check"
      onClose={onClose}
      testId="parent-gate-modal"
    >
      <div className="parents-gate-intro">
        <span className="parents-gate-shield" aria-hidden="true">
          🛡️
        </span>
        <p className="card-copy">
          {description ?? "Solve this quick math check to open Parents Corner."}
        </p>
      </div>

      <p className="parents-gate-question" data-testid="parent-gate-question">
        {challenge.questionText}
      </p>

      {feedback ? (
        <div className="inline-alert inline-alert--error" role="alert">
          <span aria-hidden="true">!</span>
          <span>{feedback}</span>
        </div>
      ) : null}

      <div className="parents-gate-grid" role="group" aria-label="Answer choices">
        {challenge.options.map((option) => (
          <button
            key={option}
            type="button"
            className="parents-gate-option"
            onClick={() => handleSelectOption(option)}
          >
            {option}
          </button>
        ))}
      </div>

      <button type="button" className="secondary-button parents-gate-cancel" onClick={onClose}>
        Cancel
      </button>
    </ModalSheet>
  );
}

/**
 * Accessible arithmetic Parent Gate modal (AC-P1PC1):
 * - Mounts fresh content only while open so a single challenge is generated
 *   synchronously with zero stale-question flash
 * - Displays 4 large >= 48px answer buttons in a wrapping grid
 * - Wrong tap displays gentle role="alert" feedback and generates a fresh challenge
 * - Correct tap calls onPassed()
 */
export function ParentGateModal({ isOpen, description, onClose, onPassed }: ParentGateModalProps) {
  if (!isOpen) return null;
  return <ParentGateDialog description={description} onClose={onClose} onPassed={onPassed} />;
}
