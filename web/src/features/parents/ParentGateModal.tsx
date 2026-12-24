import { useEffect, useRef, useState } from "react";
import { ParentGateChallenge, type ParentGateChallengeResult } from "@rootines/domain";
import { ModalSheet } from "../../components/ModalSheet";
import "../../components/shared.css";
import "./parents.css";

export interface ParentGateModalProps {
  isOpen: boolean;
  onClose: () => void;
  onPassed: () => void;
}

/**
 * Accessible arithmetic Parent Gate modal (AC-P1PC1):
 * - Generates a fresh ParentGateChallenge when opened
 * - Displays 4 large >= 48px answer buttons in a wrapping grid
 * - Wrong tap displays gentle role="alert" feedback and generates a fresh challenge
 * - Correct tap calls onPassed()
 */
export function ParentGateModal({ isOpen, onClose, onPassed }: ParentGateModalProps) {
  const [challenge, setChallenge] = useState<ParentGateChallengeResult>(() =>
    ParentGateChallenge.generate()
  );
  const [feedback, setFeedback] = useState<string | null>(null);
  const wasOpenRef = useRef(isOpen);

  useEffect(() => {
    if (isOpen && !wasOpenRef.current) {
      setChallenge(ParentGateChallenge.generate());
      setFeedback(null);
    }
    wasOpenRef.current = isOpen;
  }, [isOpen]);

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
      isOpen={isOpen}
      title="Parent Check"
      onClose={onClose}
      testId="parent-gate-modal"
      footer={
        <button type="button" className="secondary-button" onClick={onClose}>
          Cancel
        </button>
      }
    >
      <p className="card-copy">
        Solve this quick math check to open Parents Corner.
      </p>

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
    </ModalSheet>
  );
}
