import { useEffect, useId, useState } from "react";
import { formatCustomIconKey, type CustomSketchIcon } from "@rootines/domain";
import { IconPreview } from "../../components/IconPreview";
import { ModalSheet } from "../../components/ModalSheet";
import "../../components/shared.css";
import "./drawing.css";

export interface PhotoDetailSheetProps {
  isOpen: boolean;
  icon: CustomSketchIcon | null;
  usageCount: number;
  onClose: () => void;
  onRename: (icon: CustomSketchIcon, newLabel: string) => Promise<void>;
  onExport: (icon: CustomSketchIcon) => void;
  onRequestDelete: (icon: CustomSketchIcon) => void;
}

const MAX_LABEL_LENGTH = 30;

function formatUsageSummary(usageCount: number): string {
  if (usageCount <= 0) return "Unused in routines or steps";
  if (usageCount === 1) return "Used in 1 place";
  return `Used in ${usageCount} places`;
}

export function PhotoDetailSheet({
  isOpen,
  icon,
  usageCount,
  onClose,
  onRename,
  onExport,
  onRequestDelete
}: PhotoDetailSheetProps) {
  const inputId = useId();
  const [nameInput, setNameInput] = useState("");
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [isSaving, setIsSaving] = useState(false);

  useEffect(() => {
    if (!isOpen || !icon) return;
    setNameInput(icon.label);
    setErrorMessage(null);
    setStatusMessage(null);
    setIsSaving(false);
    // Reset only when opening or switching to a different icon so renaming preserves status feedback.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isOpen, icon?.id]);

  if (!icon) return null;

  const handleRenameSubmit = async () => {
    const trimmed = nameInput.trim().slice(0, MAX_LABEL_LENGTH);
    if (trimmed.length === 0) {
      setErrorMessage("Please enter a photo name.");
      return;
    }
    setIsSaving(true);
    setErrorMessage(null);
    setStatusMessage(null);
    try {
      await onRename(icon, trimmed);
      setStatusMessage("Name updated.");
    } catch (err) {
      setErrorMessage(err instanceof Error ? err.message : "Could not rename photo.");
    } finally {
      setIsSaving(false);
    }
  };

  return (
    <ModalSheet
      isOpen={isOpen}
      title={icon.label}
      onClose={onClose}
      testId="photo-detail-sheet"
      footer={
        <div className="modal-footer-stack">
          {errorMessage && (
            <div className="inline-alert inline-alert--error" role="alert">
              {errorMessage}
            </div>
          )}
          <div className="drawing-modal-actions">
            <button
              type="button"
              className="primary-button"
              onClick={() => void handleRenameSubmit()}
              disabled={isSaving}
            >
              {isSaving ? "Saving…" : "Save Name"}
            </button>
          </div>
        </div>
      }
    >
      <div className="photo-detail-preview">
        <IconPreview
          iconKey={formatCustomIconKey(icon.id)}
          customIcons={[icon]}
          size={180}
          label={icon.label}
        />
      </div>

      {usageCount > 0 && <p className="card-copy">{formatUsageSummary(usageCount)}</p>}

      <div className="form-field">
        <label htmlFor={inputId} className="form-label">
          Photo name
        </label>
        <input
          id={inputId}
          type="text"
          className="text-input"
          value={nameInput}
          maxLength={MAX_LABEL_LENGTH}
          onChange={(e) => {
            setNameInput(e.target.value);
            setStatusMessage(null);
            setErrorMessage(null);
          }}
        />
      </div>

      {statusMessage && (
        <div className="inline-alert inline-alert--success" role="status">
          {statusMessage}
        </div>
      )}

      <div className="photo-detail-actions">
        <button
          type="button"
          className="secondary-button"
          onClick={() => onExport(icon)}
        >
          Export JSON
        </button>
        <button
          type="button"
          className="danger-button"
          onClick={() => onRequestDelete(icon)}
        >
          Delete
        </button>
      </div>
    </ModalSheet>
  );
}
