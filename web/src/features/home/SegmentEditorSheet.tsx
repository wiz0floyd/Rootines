import { useId } from "react";
import {
  PENCIL_BOX,
  effectivePlannedSeconds,
  isCountedFlexSegment,
  type CustomSketchIcon,
  type RoutineSegment
} from "@rootines/domain";
import { SOUND_CUE_OPTIONS, playCue } from "../../audio/chimeAudioEngine";
import { AccessibleSwitchRow } from "../../components/AccessibleSwitchRow";
import { IconPreview } from "../../components/IconPreview";
import { ModalSheet } from "../../components/ModalSheet";
import "../../components/shared.css";
import "./home.css";

const QUICK_DURATION_MINUTES: readonly number[] = [1, 2, 3, 5, 10, 15, 20];
const FLEX_UNIT_MINUTES: readonly number[] = [1, 2, 3, 5, 10];
const MIN_MINUTES = 1;
const MAX_MINUTES = 60;

export interface SegmentEditorSheetProps {
  isOpen: boolean;
  segment: RoutineSegment | null;
  customIcons: readonly CustomSketchIcon[];
  isChristmas: boolean;
  onClose: () => void;
  onChange: (updater: (prev: RoutineSegment) => RoutineSegment) => void;
  onOpenIconPicker: () => void;
}

function resolveCueLabel(cueKey: string): string {
  return SOUND_CUE_OPTIONS.find((opt) => opt.key === cueKey)?.label ?? "Gentle Chime";
}

/**
 * Android-parity SegmentEditorSheet opened when tapping a compact step row
 * (or + Add Step) inside RoutineEditorSheet.
 * - Hero circular icon medallion + Step Title input
 * - Minutes-only +/- stepper (1–60 min) + >= 48px quick-pick chips (no Seconds)
 * - Progressive disclosure for Flexible Step -> Combine Repeats (Counted Flex)
 * - PencilBox color swatches & Sound Cue with Preview Chime
 */
export function SegmentEditorSheet({
  isOpen,
  segment,
  customIcons,
  isChristmas,
  onClose,
  onChange,
  onOpenIconPicker
}: SegmentEditorSheetProps) {
  const baseId = useId();
  if (!segment) return null;

  const titleInputId = `${baseId}-title`;
  const cueSelectId = `${baseId}-cue`;
  const stepLabel = segment.title.trim() || "Step";
  const countedFlex = isCountedFlexSegment(segment);
  const currentMinutes = Math.min(
    MAX_MINUTES,
    Math.max(MIN_MINUTES, Math.round(effectivePlannedSeconds(segment) / 60))
  );
  const eachMinutes = Math.min(
    20,
    Math.max(1, Math.round((segment.flexUnitSeconds || 120) / 60))
  );
  const totalCountedMinutes = segment.flexUnitCount * eachMinutes;

  const setMinutes = (nextMin: number) => {
    const clamped = Math.min(MAX_MINUTES, Math.max(MIN_MINUTES, Math.round(nextMin)));
    onChange((prev) => ({
      ...prev,
      durationSeconds: clamped * 60
    }));
  };

  const handleToggleFlexible = () => {
    onChange((prev) => {
      const nextFlex = !prev.flexible;
      if (!nextFlex) {
        const totalSec = Math.max(60, Math.round(effectivePlannedSeconds(prev) / 60) * 60);
        return {
          ...prev,
          flexible: false,
          durationSeconds: totalSec,
          flexUnitCount: 1,
          flexUnitSeconds: 0
        };
      }
      return {
        ...prev,
        flexible: true
      };
    });
  };

  const handleToggleCombineRepeats = () => {
    onChange((prev) => {
      if (isCountedFlexSegment(prev)) {
        const totalSec = Math.min(
          MAX_MINUTES * 60,
          Math.max(60, Math.round(effectivePlannedSeconds(prev) / 60) * 60)
        );
        return {
          ...prev,
          durationSeconds: totalSec,
          flexUnitCount: 1,
          flexUnitSeconds: 0
        };
      }
      const defaultEach = 300;
      const defaultCount = 2;
      return {
        ...prev,
        flexible: true,
        flexUnitCount: defaultCount,
        flexUnitSeconds: defaultEach,
        durationSeconds: defaultCount * defaultEach
      };
    });
  };

  const setItemCount = (nextCount: number) => {
    const clamped = Math.min(12, Math.max(2, nextCount));
    onChange((prev) => {
      const unitSec = Math.max(60, prev.flexUnitSeconds || 120);
      return {
        ...prev,
        flexUnitCount: clamped,
        flexUnitSeconds: unitSec,
        durationSeconds: clamped * unitSec
      };
    });
  };

  const setMinutesEach = (nextMin: number) => {
    const clamped = Math.min(20, Math.max(1, nextMin));
    const unitSec = clamped * 60;
    onChange((prev) => ({
      ...prev,
      flexUnitSeconds: unitSec,
      durationSeconds: Math.max(2, prev.flexUnitCount) * unitSec
    }));
  };

  return (
    <ModalSheet
      isOpen={isOpen}
      onClose={onClose}
      title="Edit Step"
      testId="segment-editor-sheet"
      footer={
        <button type="button" className="primary-button" onClick={onClose}>
          Done
        </button>
      }
    >
      <div className="form-stack">
        {/* Hero Icon + Step Title */}
        <div
          className="editor-step-hero segment-sheet-hero"
          data-pencil-color={segment.colorKey || "mint"}
        >
          <button
            type="button"
            className="editor-step-icon-btn"
            aria-label={`Choose icon for ${stepLabel}`}
            onClick={onOpenIconPicker}
          >
            <IconPreview iconKey={segment.iconKey} customIcons={customIcons} size={34} decorative />
            <span className="editor-step-icon-edit-cue" aria-hidden="true">
              ✎
            </span>
          </button>
          <div className="form-field editor-step-hero-text">
            <label htmlFor={titleInputId} className="form-label">
              Step Title
            </label>
            <input
              id={titleInputId}
              type="text"
              className="text-input editor-step-title-input"
              maxLength={40}
              value={segment.title}
              placeholder="e.g., Brush Teeth"
              onChange={(event) => {
                const value = event.target.value;
                onChange((prev) => ({ ...prev, title: value }));
              }}
            />
          </div>
        </div>

        {/* Flexible Step & Counted-Flex Progressive Disclosure */}
        <AccessibleSwitchRow
          title="Flexible Step"
          description="Shortens or trims gently if running behind target time."
          checked={segment.flexible}
          onToggle={handleToggleFlexible}
        />

        {segment.flexible && (
          <AccessibleSwitchRow
            title="Combine Repeats (e.g., Books)"
            description="Drops whole items first when running late."
            checked={countedFlex}
            onToggle={handleToggleCombineRepeats}
          />
        )}

        {/* Duration: 1-Minute Stepper + Quick Chips OR Counted-Flex Steppers */}
        {!countedFlex ? (
          <div className="editor-step-duration-block">
            <div className="segment-minute-stepper" role="group" aria-label="Step duration in minutes">
              <button
                type="button"
                className="sketch-icon-button sketch-icon-button--tangerine"
                aria-label="Subtract 1 minute"
                disabled={currentMinutes <= MIN_MINUTES}
                onClick={() => setMinutes(currentMinutes - 1)}
              >
                −
              </button>
              <span className="segment-minute-readout" aria-live="polite">
                {currentMinutes} min
              </span>
              <button
                type="button"
                className="sketch-icon-button sketch-icon-button--mint"
                aria-label="Add 1 minute"
                disabled={currentMinutes >= MAX_MINUTES}
                onClick={() => setMinutes(currentMinutes + 1)}
              >
                +
              </button>
            </div>
            <div className="choice-grid" role="group" aria-label={`Quick duration for ${stepLabel}`}>
              {QUICK_DURATION_MINUTES.map((m) => {
                const selected = currentMinutes === m;
                return (
                  <button
                    key={m}
                    type="button"
                    className="choice-pill editor-quick-min-pill"
                    aria-pressed={selected}
                    onClick={() => setMinutes(m)}
                  >
                    {selected && <span aria-hidden="true">✓</span>}
                    <span>{m}m</span>
                  </button>
                );
              })}
            </div>
          </div>
        ) : (
          <div className="editor-step-duration-block" data-testid="counted-flex-controls">
            <div className="segment-counted-row">
              <span className="form-label">How many? (2–12)</span>
              <div className="editor-stepper-row">
                <button
                  type="button"
                  className="sketch-icon-button sketch-icon-button--tangerine"
                  aria-label={`Decrease counted items for ${stepLabel}`}
                  disabled={segment.flexUnitCount <= 2}
                  onClick={() => setItemCount(segment.flexUnitCount - 1)}
                >
                  −
                </button>
                <span className="editor-stepper-value" aria-live="polite">
                  {segment.flexUnitCount}
                </span>
                <button
                  type="button"
                  className="sketch-icon-button sketch-icon-button--mint"
                  aria-label={`Increase counted items for ${stepLabel}`}
                  disabled={segment.flexUnitCount >= 12}
                  onClick={() => setItemCount(segment.flexUnitCount + 1)}
                >
                  +
                </button>
              </div>
            </div>

            <div className="segment-counted-row">
              <span className="form-label">Minutes each (1–20m)</span>
              <div className="editor-stepper-row">
                <button
                  type="button"
                  className="sketch-icon-button sketch-icon-button--tangerine"
                  aria-label="Decrease minutes per item"
                  disabled={eachMinutes <= 1}
                  onClick={() => setMinutesEach(eachMinutes - 1)}
                >
                  −
                </button>
                <span className="editor-stepper-value" aria-live="polite">
                  {eachMinutes}m
                </span>
                <button
                  type="button"
                  className="sketch-icon-button sketch-icon-button--mint"
                  aria-label="Increase minutes per item"
                  disabled={eachMinutes >= 20}
                  onClick={() => setMinutesEach(eachMinutes + 1)}
                >
                  +
                </button>
              </div>
            </div>

            <div className="choice-grid" role="group" aria-label="Time per item">
              {FLEX_UNIT_MINUTES.map((m) => {
                const selected = eachMinutes === m;
                return (
                  <button
                    key={m}
                    type="button"
                    className="choice-pill editor-quick-min-pill"
                    aria-pressed={selected}
                    onClick={() => setMinutesEach(m)}
                  >
                    {selected && <span aria-hidden="true">✓</span>}
                    <span>{m}m</span>
                  </button>
                );
              })}
            </div>

            <div className="editor-preview-box" aria-live="polite">
              Planned total: {segment.flexUnitCount} × {eachMinutes}m = {totalCountedMinutes} min
            </div>
          </div>
        )}

        {/* Per-Step Color Picker */}
        <div className="form-field">
          <span className="form-label">Step Card Color</span>
          <div className="pencil-swatch-row" role="group" aria-label={`Card color for ${stepLabel}`}>
            {PENCIL_BOX.map((swatch) => {
              const selected = (segment.colorKey || "mint") === swatch.key;
              return (
                <button
                  key={swatch.key}
                  type="button"
                  className="pencil-swatch-circle"
                  data-pencil-color={swatch.key}
                  aria-pressed={selected}
                  aria-label={`${swatch.label} for ${stepLabel}`}
                  onClick={() => onChange((prev) => ({ ...prev, colorKey: swatch.key }))}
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

        {/* Sound Cue & Preview */}
        <div className="editor-audio-row">
          <div className="form-field editor-audio-select-wrap">
            <label htmlFor={cueSelectId} className="form-label">
              Sound Cue
            </label>
            <select
              id={cueSelectId}
              className="text-input"
              value={segment.soundCue}
              onChange={(event) => {
                const cue = event.target.value;
                onChange((prev) => ({ ...prev, soundCue: cue }));
              }}
            >
              {SOUND_CUE_OPTIONS.map((cueOption) => (
                <option key={cueOption.key} value={cueOption.key}>
                  {cueOption.label}
                </option>
              ))}
            </select>
          </div>
          <button
            type="button"
            className="secondary-button"
            aria-label={`Preview Chime (${resolveCueLabel(segment.soundCue)}) for ${stepLabel}`}
            onClick={() => {
              void playCue(segment.soundCue, {
                isChristmas,
                enabled: true
              });
            }}
          >
            Preview Chime
          </button>
        </div>
      </div>
    </ModalSheet>
  );
}
