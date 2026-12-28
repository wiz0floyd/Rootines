import { useEffect, useState } from "react";
import { PENCIL_BOX, type CustomSketchIcon, type RoutineSegment } from "@rootines/domain";
import { AccessibleSwitchRow } from "../../components/AccessibleSwitchRow";
import { IconPickerModal } from "../../components/IconPickerModal";
import { IconPreview } from "../../components/IconPreview";
import { ModalSheet } from "../../components/ModalSheet";
import "../../components/shared.css";
import "./timer.css";

export interface LiveCardCustomizeSheetProps {
  isOpen: boolean;
  segment: RoutineSegment | null;
  customIcons: readonly CustomSketchIcon[];
  onClose: () => void;
  onApply: (
    segmentId: string,
    patch: { iconKey: string; colorKey: string },
    saveToRoutine: boolean
  ) => void;
}

/**
 * Android-parity LiveCardCustomizeSheet allowing parents/kids to change a step's
 * icon and colored-pencil swatch live during an active run.
 */
export function LiveCardCustomizeSheet({
  isOpen,
  segment,
  customIcons,
  onClose,
  onApply
}: LiveCardCustomizeSheetProps) {
  const [iconKey, setIconKey] = useState("star");
  const [colorKey, setColorKey] = useState("mint");
  const [saveToRoutine, setSaveToRoutine] = useState(true);
  const [showIconPicker, setShowIconPicker] = useState(false);

  useEffect(() => {
    if (!isOpen || !segment) return;
    setIconKey(segment.iconKey || "star");
    setColorKey(segment.colorKey || "mint");
    setSaveToRoutine(true);
  }, [isOpen, segment]);

  if (!segment) return null;

  return (
    <>
      <ModalSheet
        isOpen={isOpen}
        onClose={onClose}
        title={`Customize "${segment.title}"`}
        testId="live-card-customize-sheet"
        footer={
          <div className="action-row">
            <button type="button" className="secondary-button" onClick={onClose}>
              Cancel
            </button>
            <button
              type="button"
              className="primary-button"
              onClick={() => {
                onApply(segment.segmentId, { iconKey, colorKey }, saveToRoutine);
                onClose();
              }}
            >
              Apply Look
            </button>
          </div>
        }
      >
        <div className="form-stack">
          <div className="step-action-header" data-pencil-color={colorKey}>
            <span className="step-action-medallion" aria-hidden="true">
              <IconPreview iconKey={iconKey} customIcons={customIcons} size={44} decorative />
            </span>
            <button
              type="button"
              className="secondary-button"
              onClick={() => setShowIconPicker(true)}
            >
              Change Icon
            </button>
          </div>

          <div className="form-field">
            <span className="form-label">Card Color</span>
            <div className="pencil-swatch-row" role="group" aria-label="Choose step card color">
              {PENCIL_BOX.map((swatch) => {
                const selected = colorKey === swatch.key;
                return (
                  <button
                    key={swatch.key}
                    type="button"
                    className="pencil-swatch-circle"
                    data-pencil-color={swatch.key}
                    aria-pressed={selected}
                    aria-label={swatch.label}
                    onClick={() => setColorKey(swatch.key)}
                  >
                    {selected ? (
                      <span className="pencil-swatch-check" aria-hidden="true">
                        ✓
                      </span>
                    ) : null}
                  </button>
                );
              })}
            </div>
          </div>

          <AccessibleSwitchRow
            title="Save to routine"
            description="Keep this icon and color for future runs of this routine."
            checked={saveToRoutine}
            onToggle={() => setSaveToRoutine((prev) => !prev)}
          />
        </div>
      </ModalSheet>

      <IconPickerModal
        isOpen={showIconPicker}
        selectedIconKey={iconKey}
        customIcons={customIcons}
        tintColorKey={colorKey}
        onSelect={(nextKey) => {
          setIconKey(nextKey);
          setShowIconPicker(false);
        }}
        onClose={() => setShowIconPicker(false)}
      />
    </>
  );
}
