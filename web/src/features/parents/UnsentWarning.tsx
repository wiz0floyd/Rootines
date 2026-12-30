export interface UnsentWarningProps {
  count: number;
  consequence: string;
  goLabel: string;
  onStay: () => void;
  onGo: () => void;
}

/** Shown when leaving or switching households would leave unsent changes behind (AC-RL7). */
export function UnsentWarning({ count, consequence, goLabel, onStay, onGo }: UnsentWarningProps) {
  return (
    <div className="parents-confirm-box" role="alertdialog" aria-label="Unsent changes">
      <p className="card-copy">
        <strong>
          {count === 1 ? "1 change hasn’t been sent" : `${count} changes haven’t been sent`}
        </strong>
      </p>
      <p className="card-copy">
        {navigator.onLine === false ? "This phone is offline. " : ""}
        {consequence}
      </p>
      <div className="parents-action-row">
        <button type="button" className="primary-button" onClick={onStay}>
          Stay and try again
        </button>
        <button type="button" className="danger-button" onClick={onGo}>
          {goLabel}
        </button>
      </div>
    </div>
  );
}
