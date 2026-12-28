import { useEffect, useId, useMemo, useRef, useState } from "react";
import {
  ROUTINE_PALETTES,
  RoutineReminderCalculator,
  ScheduleDays,
  USE_DEFAULT_REMINDER_MINUTES,
  effectivePlannedSeconds,
  isCountedFlexSegment,
  type Routine,
  type RoutineSegment,
  type RoutineThemeKey
} from "@rootines/domain";
import { SOUND_CUE_OPTIONS } from "../../audio/chimeAudioEngine";
import { AccessibleSwitchRow } from "../../components/AccessibleSwitchRow";
import { IconPickerModal } from "../../components/IconPickerModal";
import { IconPreview } from "../../components/IconPreview";
import { ModalSheet } from "../../components/ModalSheet";
import { SortableList } from "../../components/SortableList";
import { useRoutineStore } from "../../data/routineStore";
import { SegmentEditorSheet } from "./SegmentEditorSheet";
import "../../components/shared.css";
import "./home.css";

export interface RoutineEditorSheetProps {
  isOpen: boolean;
  routine: Routine | null;
  isChristmas: boolean;
  onClose: () => void;
  onSaved?: (routine: Routine) => void;
  onStartNow?: (routine: Routine) => void;
  onEditCustomIcon?: (iconId: string) => void;
}

const MAX_STEPS = 25;
const MIN_STEP_SECONDS = 30;
const MAX_STEP_SECONDS = 7200;
const MIN_QUICK_MINUTES = 1;
const MAX_QUICK_MINUTES = 60;
const MIN_FLEX_UNIT_COUNT = 2;
const MAX_FLEX_UNIT_COUNT = 12;

const ROUTINE_THEME_OPTIONS: readonly {
  readonly key: RoutineThemeKey;
  readonly label: string;
  readonly glyph: string;
}[] = [
  { key: "sunrise", label: "Sunrise", glyph: "🌅" },
  { key: "twilight", label: "Twilight", glyph: "🌙" },
  { key: "meadow", label: "Meadow", glyph: "🌿" },
  { key: "ocean", label: "Ocean", glyph: "🌊" },
  { key: "berry", label: "Berry", glyph: "🫐" },
  { key: "sunshine", label: "Sunshine", glyph: "☀️" }
] as const;

const REMINDER_LEAD_OPTIONS: readonly { readonly minutes: number; readonly label: string }[] = [
  { minutes: USE_DEFAULT_REMINDER_MINUTES, label: "Default" },
  { minutes: 0, label: "At start" },
  { minutes: 5, label: "5m" },
  { minutes: 10, label: "10m" },
  { minutes: 15, label: "15m" },
  { minutes: 30, label: "30m" }
] as const;

const EDITOR_SOUND_CUES: readonly { readonly key: string; readonly label: string }[] = SOUND_CUE_OPTIONS;

type IconPickerTarget =
  | { kind: "routine" }
  | { kind: "step"; segmentId: string }
  | null;

let stepIdCounter = 0;

function createSegmentId(): string {
  stepIdCounter += 1;
  const cryptoObj = globalThis.crypto;
  if (cryptoObj && typeof cryptoObj.randomUUID === "function") {
    return `seg_${cryptoObj.randomUUID().slice(0, 8)}`;
  }
  return `seg_${Date.now().toString(36)}_${stepIdCounter}`;
}

function createNewSegment(index: number): RoutineSegment {
  return {
    segmentId: createSegmentId(),
    title: index === 1 ? "First Step" : `Step ${index}`,
    iconKey: "star",
    durationSeconds: 300,
    colorKey: "mint",
    flexible: false,
    soundCue: "chime",
    flexUnitCount: 1,
    flexUnitSeconds: 0
  };
}

function clampDurationSeconds(seconds: number): number {
  const safe = Number.isFinite(seconds) ? Math.trunc(seconds) : MIN_STEP_SECONDS;
  return Math.min(Math.max(safe, MIN_STEP_SECONDS), MAX_STEP_SECONDS);
}

function formatTimeInputValue(hour: number, minute: number): string {
  const safeHour = Math.min(Math.max(Math.trunc(hour), 0), 23);
  const safeMinute = Math.min(Math.max(Math.trunc(minute), 0), 59);
  return `${String(safeHour).padStart(2, "0")}:${String(safeMinute).padStart(2, "0")}`;
}

function parseTimeInputValue(raw: string): { hour: number; minute: number } | null {
  const parts = raw.split(":");
  if (parts.length !== 2) return null;
  const hour = Number.parseInt(parts[0] ?? "", 10);
  const minute = Number.parseInt(parts[1] ?? "", 10);
  if (Number.isNaN(hour) || Number.isNaN(minute)) return null;
  if (hour < 0 || hour > 23 || minute < 0 || minute > 59) return null;
  return { hour, minute };
}

function formatTotalSecondsSummary(totalSeconds: number): string {
  const safe = Math.max(0, Math.trunc(totalSeconds));
  const mins = Math.floor(safe / 60);
  const secs = safe % 60;
  if (secs === 0) {
    return `${mins} min`;
  }
  return `${mins} min ${secs} sec`;
}

function sameDaysSet(a: readonly number[], b: readonly number[]): boolean {
  return a.length === b.length && a.every((day, idx) => day === b[idx]);
}

function resolveCueLabel(cueKey: string): string {
  return EDITOR_SOUND_CUES.find((option) => option.key === cueKey)?.label ?? "Marimba Chime";
}

/**
 * Full-featured accessible Routine Editor modal sheet supporting:
 * - Create & edit routines, icons (with inline custom sketch Edit), card themes, and child assignment
 * - Target Finish Time, weekly FlowRow day chips with full-day accessible names, presets, live start preview, and reminder lead time
 * - Drag & Move Up/Down reorderable steps with duration, sound cue preview, and flexible counted steps
 * - Inline validation and in-sheet delete confirmation
 */
export function RoutineEditorSheet({
  isOpen,
  routine,
  isChristmas,
  onClose,
  onSaved,
  onStartNow,
  onEditCustomIcon
}: RoutineEditorSheetProps) {
  const {
    children,
    customIcons,
    parentSettings,
    householdId,
    authUser,
    routines,
    createRoutine,
    updateRoutine,
    deleteRoutine
  } = useRoutineStore();

  const baseId = useId();
  const titleInputId = `${baseId}-title`;
  const timeInputId = `${baseId}-finish-time`;
  const formId = `${baseId}-form`;

  const lastInitKeyRef = useRef<string | null>(null);

  const [title, setTitle] = useState("");
  const [iconKey, setIconKey] = useState("star");
  const [themeKey, setThemeKey] = useState<RoutineThemeKey>("sunrise");
  const [oneTime, setOneTime] = useState(false);
  const [assignedChildIds, setAssignedChildIds] = useState<string[]>([]);
  const [targetTimeEnabled, setTargetTimeEnabled] = useState(false);
  const [targetHour, setTargetHour] = useState(8);
  const [targetMinute, setTargetMinute] = useState(0);
  const [targetDays, setTargetDays] = useState<number[]>([]);
  const [startReminderEnabled, setStartReminderEnabled] = useState(false);
  const [startReminderMinutesBefore, setStartReminderMinutesBefore] = useState<number>(
    USE_DEFAULT_REMINDER_MINUTES
  );
  const [segments, setSegments] = useState<RoutineSegment[]>([createNewSegment(1)]);
  const [validationError, setValidationError] = useState<string | null>(null);
  const [isSaving, setIsSaving] = useState(false);
  const [confirmingDelete, setConfirmingDelete] = useState(false);
  const [pickerTarget, setPickerTarget] = useState<IconPickerTarget>(null);
  const [editingStepId, setEditingStepId] = useState<string | null>(null);

  useEffect(() => {
    if (!isOpen) {
      lastInitKeyRef.current = null;
      setPickerTarget(null);
      setConfirmingDelete(false);
      setEditingStepId(null);
      return;
    }

    const initKey = routine ? `edit:${routine.id}` : "new";
    if (lastInitKeyRef.current === initKey) return;
    lastInitKeyRef.current = initKey;

    if (routine) {
      const nextSegments =
        routine.segments.length > 0
          ? routine.segments.map((seg) => ({ ...seg }))
          : [createNewSegment(1)];
      setTitle(routine.title);
      setIconKey(routine.iconKey || "star");
      setThemeKey(routine.themeKey);
      setOneTime(routine.oneTime);
      setAssignedChildIds([...routine.assignedChildIds]);
      setTargetTimeEnabled(routine.targetTimeEnabled);
      setTargetHour(routine.targetHour);
      setTargetMinute(routine.targetMinute);
      setTargetDays(ScheduleDays.normalize(routine.targetDays));
      setStartReminderEnabled(routine.startReminderEnabled);
      setStartReminderMinutesBefore(routine.startReminderMinutesBefore);
      setSegments(nextSegments);
    } else {
      const initialSegments = [createNewSegment(1)];
      setTitle("");
      setIconKey("star");
      setThemeKey("sunrise");
      setOneTime(false);
      setAssignedChildIds([]);
      setTargetTimeEnabled(false);
      setTargetHour(8);
      setTargetMinute(0);
      setTargetDays([]);
      setStartReminderEnabled(false);
      setStartReminderMinutesBefore(USE_DEFAULT_REMINDER_MINUTES);
      setSegments(initialSegments);
    }
    setValidationError(null);
    setConfirmingDelete(false);
    setIsSaving(false);
    setEditingStepId(null);
  }, [isOpen, routine]);

  const normalizedDays = useMemo(() => ScheduleDays.normalize(targetDays), [targetDays]);
  const isEveryDay = normalizedDays.length === 0;
  const isWeekdays = sameDaysSet(normalizedDays, ScheduleDays.WEEKDAYS);
  const isWeekends = sameDaysSet(normalizedDays, ScheduleDays.WEEKENDS);

  const sanitizedSegments = useMemo(
    () =>
      segments.map((seg) => ({
        ...seg,
        durationSeconds: effectivePlannedSeconds(seg)
      })),
    [segments]
  );

  const totalPlannedSeconds = useMemo(
    () => sanitizedSegments.reduce((sum, seg) => sum + effectivePlannedSeconds(seg), 0),
    [sanitizedSegments]
  );

  const recommendedStartText = useMemo(() => {
    const draft: Routine = {
      id: routine?.id ?? "draft",
      householdId,
      createdByUserId: authUser?.id ?? "local_user",
      title: title.trim() || "Routine",
      iconKey,
      themeKey,
      targetTimeEnabled,
      targetHour,
      targetMinute,
      targetDays: oneTime ? [] : normalizedDays,
      startReminderEnabled,
      startReminderMinutesBefore,
      sortOrder: routine?.sortOrder ?? 0,
      oneTime,
      assignedChildIds,
      onTimeCompletions: 0,
      totalCompletions: 0,
      lastCompletedOnTime: false,
      childOnTimeCounts: {},
      childTotalCounts: {},
      segments: sanitizedSegments
    };
    const start = RoutineReminderCalculator.computeRecommendedStartMinutes(draft);
    const startLabel = RoutineReminderCalculator.formatClockTime(start.hour, start.minute);
    const finishLabel = RoutineReminderCalculator.formatClockTime(targetHour, targetMinute);
    return `Start by ${startLabel} to finish by ${finishLabel}`;
  }, [
    assignedChildIds,
    authUser?.id,
    householdId,
    iconKey,
    normalizedDays,
    oneTime,
    routine?.id,
    routine?.sortOrder,
    sanitizedSegments,
    startReminderEnabled,
    startReminderMinutesBefore,
    targetHour,
    targetMinute,
    targetTimeEnabled,
    themeKey,
    title
  ]);

  const toggleAssignedChild = (childId: string) => {
    setAssignedChildIds((prev) =>
      prev.includes(childId) ? prev.filter((id) => id !== childId) : [...prev, childId]
    );
  };

  const toggleScheduleDay = (isoDay: number) => {
    setTargetDays((prev) => {
      const currentNorm = ScheduleDays.normalize(prev);
      const base = currentNorm.length === 0 ? [1, 2, 3, 4, 5, 6, 7] : [...currentNorm];
      const next = base.includes(isoDay) ? base.filter((d) => d !== isoDay) : [...base, isoDay];
      return ScheduleDays.normalize(next);
    });
  };

  const updateSegment = (segmentId: string, updater: (prev: RoutineSegment) => RoutineSegment) => {
    setSegments((prev) =>
      prev.map((seg) => (seg.segmentId === segmentId ? updater(seg) : seg))
    );
  };

  const handleReorderSegments = (orderedIds: string[]) => {
    setSegments((prev) => {
      const byId = new Map(prev.map((seg) => [seg.segmentId, seg]));
      const reordered: RoutineSegment[] = [];
      for (const id of orderedIds) {
        const match = byId.get(id);
        if (match) reordered.push(match);
      }
      return reordered.length === prev.length ? reordered : prev;
    });
  };

  const handleAddStep = () => {
    if (segments.length >= MAX_STEPS) return;
    const newSeg = createNewSegment(segments.length + 1);
    setSegments((prev) => {
      if (prev.length >= MAX_STEPS) return prev;
      return [...prev, newSeg];
    });
    setEditingStepId(newSeg.segmentId);
  };

  const handleRemoveStep = (segmentId: string) => {
    setSegments((prev) => {
      if (prev.length <= 1) return prev;
      return prev.filter((seg) => seg.segmentId !== segmentId);
    });
    setEditingStepId((prev) => (prev === segmentId ? null : prev));
  };

  const handleSave = async (startImmediately = false) => {
    const trimmedTitle = title.trim();
    if (!trimmedTitle) {
      setValidationError("Please enter a routine title before saving.");
      return;
    }
    if (segments.length === 0) {
      setValidationError("Please keep at least one step in this routine.");
      return;
    }
    const hasBlankStep = segments.some((seg) => seg.title.trim().length === 0);
    if (hasBlankStep) {
      setValidationError("Every step needs a title before saving.");
      return;
    }

    const preparedSegments: RoutineSegment[] = segments.map((seg) => {
      const counted = isCountedFlexSegment(seg);
      const resolvedDuration = counted
        ? effectivePlannedSeconds(seg)
        : clampDurationSeconds(effectivePlannedSeconds(seg));
      return {
        ...seg,
        title: seg.title.trim().slice(0, 40),
        durationSeconds: resolvedDuration,
        flexUnitCount: counted ? Math.min(Math.max(seg.flexUnitCount, 2), 12) : 1,
        flexUnitSeconds: counted
          ? clampDurationSeconds(seg.flexUnitSeconds)
          : 0
      };
    });

    setValidationError(null);
    setIsSaving(true);

    try {
      const resolvedDays = oneTime ? [] : ScheduleDays.normalize(targetDays);
      const resolvedReminderEnabled = targetTimeEnabled ? startReminderEnabled : false;

      const normalizedAssignedChildIds =
        children.length <= 1 ||
        (assignedChildIds.length >= children.length &&
          children.every((c) => assignedChildIds.includes(c.id)))
          ? []
          : [...assignedChildIds];

      const seenSegIds = new Set<string>();
      const uniqueSegments = preparedSegments.map((seg, idx) => {
        let segId = seg.segmentId;
        while (seenSegIds.has(segId)) {
          segId = `${seg.segmentId}_${idx}`;
        }
        seenSegIds.add(segId);
        return {
          ...seg,
          segmentId: segId,
          title: seg.title.trim().slice(0, 40)
        };
      });

      let savedRoutine: Routine;
      if (routine && routine.id.trim().length > 0) {
        const latestRoutine = routines.find((r) => r.id === routine.id) ?? routine;
        savedRoutine = {
          ...latestRoutine,
          title: trimmedTitle.slice(0, 60),
          iconKey,
          themeKey,
          oneTime,
          assignedChildIds: normalizedAssignedChildIds,
          targetTimeEnabled,
          targetHour,
          targetMinute,
          targetDays: resolvedDays,
          startReminderEnabled: resolvedReminderEnabled,
          startReminderMinutesBefore,
          segments: uniqueSegments
        };
        await updateRoutine(savedRoutine);
      } else {
        savedRoutine = await createRoutine({
          householdId,
          createdByUserId: authUser?.id ?? "local_user",
          title: trimmedTitle.slice(0, 60),
          iconKey,
          themeKey,
          oneTime,
          assignedChildIds: normalizedAssignedChildIds,
          targetTimeEnabled,
          targetHour,
          targetMinute,
          targetDays: resolvedDays,
          startReminderEnabled: resolvedReminderEnabled,
          startReminderMinutesBefore,
          sortOrder: -1,
          onTimeCompletions: 0,
          totalCompletions: 0,
          lastCompletedOnTime: false,
          childOnTimeCounts: {},
          childTotalCounts: {},
          segments: uniqueSegments
        });
      }
      onSaved?.(savedRoutine);
      onClose();
      if (startImmediately && onStartNow) {
        onStartNow(savedRoutine);
      }
    } catch (err) {
      setValidationError(err instanceof Error ? err.message : "Could not save routine.");
    } finally {
      setIsSaving(false);
    }
  };

  const handleConfirmDelete = async () => {
    if (!routine) return;
    setIsSaving(true);
    try {
      await deleteRoutine(routine.id);
      setConfirmingDelete(false);
      onClose();
    } catch (err) {
      setValidationError(err instanceof Error ? err.message : "Could not delete routine.");
      setIsSaving(false);
    }
  };

  const pickerSelectedIconKey =
    pickerTarget?.kind === "routine"
      ? iconKey
      : pickerTarget?.kind === "step"
        ? (segments.find((seg) => seg.segmentId === pickerTarget.segmentId)?.iconKey ?? "star")
        : "star";

  const isExistingRoutine = Boolean(routine && routine.id.trim().length > 0);
  const selectedPalette =
    ROUTINE_PALETTES.find((p) => p.key === themeKey) ?? ROUTINE_PALETTES[0]!;
  const effectiveLeadMin =
    startReminderMinutesBefore === USE_DEFAULT_REMINDER_MINUTES
      ? parentSettings.defaultReminderLeadMinutes
      : startReminderMinutesBefore;
  const reminderFireTimeLabel = useMemo(() => {
    const startTotalMin =
      ((targetHour * 60 + targetMinute - Math.ceil(totalPlannedSeconds / 60) - effectiveLeadMin) %
        1440 +
        1440) %
      1440;
    return RoutineReminderCalculator.formatClockTime(
      Math.floor(startTotalMin / 60),
      startTotalMin % 60
    );
  }, [effectiveLeadMin, targetHour, targetMinute, totalPlannedSeconds]);

  const handleDuplicateStep = (seg: RoutineSegment) => {
    if (segments.length >= MAX_STEPS) return;
    const copy: RoutineSegment = {
      ...seg,
      segmentId: createSegmentId(),
      title: `${seg.title.trim() || "Step"} Copy`.slice(0, 40)
    };
    setSegments((prev) => {
      const idx = prev.findIndex((item) => item.segmentId === seg.segmentId);
      if (idx < 0) return [...prev, copy];
      const next = [...prev];
      next.splice(idx + 1, 0, copy);
      return next;
    });
  };

  const handleQuickAdjustTiming = (segmentId: string, delta: -1 | 1) => {
    updateSegment(segmentId, (prev) => {
      if (isCountedFlexSegment(prev)) {
        const nextCount = Math.min(
          MAX_FLEX_UNIT_COUNT,
          Math.max(MIN_FLEX_UNIT_COUNT, prev.flexUnitCount + delta)
        );
        const unitSec = Math.max(60, prev.flexUnitSeconds || 120);
        return {
          ...prev,
          flexUnitCount: nextCount,
          flexUnitSeconds: unitSec,
          durationSeconds: nextCount * unitSec
        };
      }
      const currentMin = Math.min(
        MAX_QUICK_MINUTES,
        Math.max(MIN_QUICK_MINUTES, Math.round(effectivePlannedSeconds(prev) / 60))
      );
      const nextMin = Math.min(
        MAX_QUICK_MINUTES,
        Math.max(MIN_QUICK_MINUTES, currentMin + delta)
      );
      return {
        ...prev,
        durationSeconds: nextMin * 60
      };
    });
    if (validationError) setValidationError(null);
  };

  const editingSegment = useMemo(
    () => (editingStepId ? segments.find((seg) => seg.segmentId === editingStepId) ?? null : null),
    [editingStepId, segments]
  );

  return (
    <>
      <ModalSheet
        isOpen={isOpen}
        title={
          isExistingRoutine
            ? "Edit Routine"
            : oneTime
              ? "One-Time Adventure"
              : "New Routine"
        }
        onClose={onClose}
        testId="routine-editor-sheet"
        footer={
          <div className="modal-footer-stack">
            {validationError && (
              <div className="inline-alert inline-alert--error" role="alert">
                <span aria-hidden="true">⚠</span>
                <span>{validationError}</span>
              </div>
            )}
            <div className="editor-footer-actions">
              <button
                type="button"
                className="secondary-button"
                onClick={onClose}
                disabled={isSaving}
              >
                Cancel
              </button>
              {!isExistingRoutine && oneTime && onStartNow ? (
                <>
                  <button
                    type="submit"
                    form={formId}
                    className="secondary-button"
                    disabled={isSaving}
                  >
                    {isSaving ? "Saving…" : "Save Routine"}
                  </button>
                  <button
                    type="button"
                    className="primary-button"
                    disabled={isSaving}
                    onClick={() => void handleSave(true)}
                  >
                    ▶ Start Now
                  </button>
                </>
              ) : (
                <button
                  type="submit"
                  form={formId}
                  className="primary-button"
                  disabled={isSaving}
                >
                  {isSaving ? "Saving…" : "Save Routine"}
                </button>
              )}
            </div>
          </div>
        }
      >
        <form
          id={formId}
          className="editor-form"
          noValidate
          onSubmit={(event) => {
            event.preventDefault();
            void handleSave();
          }}
        >

          {/* Android-parity Themed Routine Icon + Title Hero Card */}
          <section
            className={`editor-section editor-hero-card ${oneTime ? "editor-hero-card--onetime" : ""}`.trim()}
            data-routine-theme={themeKey}
            aria-label="Routine details"
          >
            <div className="editor-hero-top">
              <button
                type="button"
                className="editor-hero-medallion"
                aria-label="Choose routine icon"
                onClick={() => setPickerTarget({ kind: "routine" })}
              >
                <IconPreview iconKey={iconKey} customIcons={customIcons} size={42} decorative />
                <span className="editor-hero-medallion-badge" aria-hidden="true">
                  ✎
                </span>
              </button>
              <div className="form-field editor-hero-title-field">
                <label htmlFor={titleInputId} className="form-label">
                  Routine Title
                </label>
                <input
                  id={titleInputId}
                  type="text"
                  className="text-input"
                  maxLength={60}
                  value={title}
                  placeholder="e.g., Morning Preschool"
                  onChange={(event) => {
                    setTitle(event.target.value);
                    if (validationError) setValidationError(null);
                  }}
                />
              </div>
            </div>

            <div className="form-field">
              <span className="form-label">Card Theme · {selectedPalette.label}</span>
              <div className="pencil-swatch-row" role="group" aria-label="Routine card theme">
                {ROUTINE_PALETTES.map((palette) => {
                  const selected = themeKey === palette.key;
                  const option = ROUTINE_THEME_OPTIONS.find((o) => o.key === palette.key);
                  return (
                    <button
                      key={palette.key}
                      type="button"
                      className="pencil-swatch-circle"
                      style={{
                        backgroundColor: palette.accent,
                        borderColor: palette.stroke,
                        color: "#fffdf7"
                      }}
                      aria-pressed={selected}
                      aria-label={option?.label ?? palette.label}
                      onClick={() => setThemeKey(palette.key as RoutineThemeKey)}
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
              title="One-Time Adventure"
              description="Run once as a special adventure instead of repeating daily."
              checked={oneTime}
              onToggle={() => setOneTime((prev) => !prev)}
            />
          </section>

          {/* Assigned children (shown when >1 child, with explicit All Kids chip) */}
          {children.length > 1 && (
            <section className="editor-section" aria-label="Assigned children">
              <span className="form-label">Assigned Children</span>
              <div className="choice-grid" role="group" aria-label="Assign children">
                <button
                  type="button"
                  className="choice-pill"
                  aria-pressed={assignedChildIds.length === 0}
                  onClick={() => setAssignedChildIds([])}
                >
                  {assignedChildIds.length === 0 && <span aria-hidden="true">✓</span>}
                  <span>All Kids</span>
                </button>
                {children.map((child) => {
                  const selected = assignedChildIds.includes(child.id);
                  return (
                    <button
                      key={child.id}
                      type="button"
                      className="choice-pill"
                      aria-pressed={selected}
                      onClick={() => toggleAssignedChild(child.id)}
                    >
                      {selected && <span aria-hidden="true">✓</span>}
                      <IconPreview
                        iconKey={child.avatarIconKey}
                        customIcons={customIcons}
                        size={24}
                        colorKey={child.colorKey || "mint"}
                        decorative
                      />
                      <span>{child.name}</span>
                    </button>
                  );
                })}
              </div>
            </section>
          )}

          {/* Target Finish Time, Weekly Days & Reminder */}
          <section className="editor-section" aria-label="Schedule and reminders">
            <AccessibleSwitchRow
              title="Target Finish Time"
              description="Set a gentle finish goal to guide routine pacing."
              checked={targetTimeEnabled}
              onToggle={() => setTargetTimeEnabled((prev) => !prev)}
            />

            {targetTimeEnabled && (
              <>
                <div className="form-field">
                  <label htmlFor={timeInputId} className="form-label">
                    Finish by
                  </label>
                  <input
                    id={timeInputId}
                    type="time"
                    className="text-input editor-time-input"
                    value={formatTimeInputValue(targetHour, targetMinute)}
                    onChange={(event) => {
                      const parsed = parseTimeInputValue(event.target.value);
                      if (parsed) {
                        setTargetHour(parsed.hour);
                        setTargetMinute(parsed.minute);
                      }
                    }}
                  />
                </div>

                {!oneTime && (
                  <div className="form-field">
                    <span className="form-label">Repeat Days</span>
                    <div className="choice-grid" role="group" aria-label="Schedule presets">
                      <button
                        type="button"
                        className="choice-pill"
                        aria-pressed={isEveryDay}
                        onClick={() => setTargetDays([])}
                      >
                        {isEveryDay && <span aria-hidden="true">✓</span>}
                        <span>Every Day</span>
                      </button>
                      <button
                        type="button"
                        className="choice-pill"
                        aria-pressed={isWeekdays}
                        onClick={() => setTargetDays([...ScheduleDays.WEEKDAYS])}
                      >
                        {isWeekdays && <span aria-hidden="true">✓</span>}
                        <span>Weekdays</span>
                      </button>
                      <button
                        type="button"
                        className="choice-pill"
                        aria-pressed={isWeekends}
                        onClick={() => setTargetDays([...ScheduleDays.WEEKENDS])}
                      >
                        {isWeekends && <span aria-hidden="true">✓</span>}
                        <span>Weekends</span>
                      </button>
                    </div>

                    <div className="choice-grid" role="group" aria-label="Days of the week">
                      {ScheduleDays.UI_ORDER.map((isoDay) => {
                        const selected = ScheduleDays.isScheduledForDay(normalizedDays, isoDay);
                        return (
                          <button
                            key={isoDay}
                            type="button"
                            className="choice-pill editor-day-chip"
                            aria-label={ScheduleDays.fullLabel(isoDay)}
                            aria-pressed={selected}
                            onClick={() => toggleScheduleDay(isoDay)}
                          >
                            {selected && <span aria-hidden="true">✓</span>}
                            <span>{ScheduleDays.shortLabel(isoDay)}</span>
                          </button>
                        );
                      })}
                    </div>
                    <p className="form-hint">
                      Repeats: {ScheduleDays.formatSummary(normalizedDays)}
                    </p>
                  </div>
                )}

                <div className="editor-preview-box" aria-live="polite">
                  {recommendedStartText}
                </div>

                <AccessibleSwitchRow
                  title="Remind When to Start"
                  description={
                    effectiveLeadMin === 0
                      ? `Notifies at ${reminderFireTimeLabel} (at start) on enabled family devices.`
                      : `Notifies at ${reminderFireTimeLabel} (${effectiveLeadMin} min early) on enabled family devices.`
                  }
                  checked={startReminderEnabled}
                  onToggle={() => setStartReminderEnabled((prev) => !prev)}
                />

                {startReminderEnabled && (
                  <div className="form-field">
                    <span className="form-label">Reminder Lead Time</span>
                    <div className="choice-grid" role="group" aria-label="Reminder lead time">
                      {REMINDER_LEAD_OPTIONS.map((option) => {
                        const selected = startReminderMinutesBefore === option.minutes;
                        return (
                          <button
                            key={option.minutes}
                            type="button"
                            className="choice-pill"
                            aria-pressed={selected}
                            onClick={() => setStartReminderMinutesBefore(option.minutes)}
                          >
                            {selected && <span aria-hidden="true">✓</span>}
                            <span>{option.label}</span>
                          </button>
                        );
                      })}
                    </div>
                    <p className="form-hint">
                      Default uses your Parents Corner lead time ({parentSettings.defaultReminderLeadMinutes} min before start).
                    </p>
                  </div>
                )}
              </>
            )}
          </section>

          {/* Reorderable Steps */}
          <section className="editor-section" aria-labelledby={`${baseId}-steps-heading`}>
            <div className="editor-steps-header">
              <h3 id={`${baseId}-steps-heading`} className="section-heading">
                Steps ({segments.length})
              </h3>
              <span className="badge-pill badge-pill--muted">
                Total: {formatTotalSecondsSummary(totalPlannedSeconds)}
              </span>
            </div>

            <SortableList
              items={segments}
              getKey={(seg) => seg.segmentId}
              getLabel={(seg) => seg.title.trim() || "Untitled step"}
              onReorder={handleReorderSegments}
              showMoveButtons={parentSettings.showReorderButtons}
              ariaLabel="Routine steps"
              renderItem={(seg, idx, controls) => {
                const stepLabel = seg.title.trim() || `Step ${idx + 1}`;
                const plannedSeconds = effectivePlannedSeconds(seg);
                const countedFlex = isCountedFlexSegment(seg);
                const currentMinutes = Math.min(
                  MAX_QUICK_MINUTES,
                  Math.max(MIN_QUICK_MINUTES, Math.round(plannedSeconds / 60))
                );
                const timingMinReached = countedFlex
                  ? seg.flexUnitCount <= MIN_FLEX_UNIT_COUNT
                  : plannedSeconds <= MIN_QUICK_MINUTES * 60;
                const timingMaxReached = countedFlex
                  ? seg.flexUnitCount >= MAX_FLEX_UNIT_COUNT
                  : currentMinutes >= MAX_QUICK_MINUTES;

                const metaParts: string[] = [];
                if (countedFlex) {
                  const eachMin = Math.max(1, Math.round(seg.flexUnitSeconds / 60));
                  const totalMin = Math.max(1, Math.round(plannedSeconds / 60));
                  metaParts.push(`${seg.flexUnitCount} × ${eachMin}m (${totalMin}m)`);
                } else {
                  metaParts.push(formatTotalSecondsSummary(plannedSeconds));
                }
                if (seg.flexible) {
                  metaParts.push("Flex");
                }
                if (seg.soundCue !== "chime") {
                  metaParts.push(resolveCueLabel(seg.soundCue));
                }

                return (
                  <div
                    className={`editor-step-summary-card ${seg.flexible ? "editor-step-summary-card--flex" : ""}`.trim()}
                    data-pencil-color={seg.colorKey || "mint"}
                  >
                    <div className="editor-step-summary-row">
                      <button
                        type="button"
                        className="editor-step-summary-main"
                        onClick={() => setEditingStepId(seg.segmentId)}
                      >
                        <span
                          className={`editor-step-summary-medallion ${seg.flexible ? "editor-step-summary-medallion--flex" : ""}`.trim()}
                          aria-hidden="true"
                        >
                          <IconPreview
                            iconKey={seg.iconKey}
                            customIcons={customIcons}
                            size={28}
                            decorative
                          />
                        </span>
                        <span className="editor-step-summary-text">
                          <span className="visually-hidden">Edit step: </span>
                          <span className="editor-step-summary-title">{stepLabel}</span>
                          <span className="editor-step-summary-meta">
                            {metaParts.join(" · ")}
                          </span>
                        </span>
                      </button>

                      {controls.renderDragHandle()}
                    </div>

                    <div className="editor-step-summary-actions">
                      <div
                        className="editor-step-timing-actions"
                        role="group"
                        aria-label={`Quick timing for ${stepLabel}`}
                      >
                        <button
                          type="button"
                          className="editor-step-timing-btn editor-step-timing-btn--minus"
                          disabled={timingMinReached}
                          onClick={() => handleQuickAdjustTiming(seg.segmentId, -1)}
                        >
                          {countedFlex ? "−1" : "−1m"}
                          <span className="visually-hidden">
                            {countedFlex ? ` item for ${stepLabel}` : ` for ${stepLabel}`}
                          </span>
                        </button>
                        <button
                          type="button"
                          className="editor-step-timing-btn editor-step-timing-btn--plus"
                          disabled={timingMaxReached}
                          onClick={() => handleQuickAdjustTiming(seg.segmentId, 1)}
                        >
                          {countedFlex ? "+1" : "+1m"}
                          <span className="visually-hidden">
                            {countedFlex ? ` item for ${stepLabel}` : ` for ${stepLabel}`}
                          </span>
                        </button>
                      </div>
                      {parentSettings.showReorderButtons ? controls.renderMoveButtons() : null}
                      <div className="editor-step-summary-icon-actions">
                        <button
                          type="button"
                          className="sketch-icon-button editor-step-copy-btn"
                          aria-label={`Duplicate ${stepLabel}`}
                          disabled={segments.length >= MAX_STEPS}
                          onClick={() => handleDuplicateStep(seg)}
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
                          className="sketch-icon-button editor-step-delete-btn"
                          aria-label={`Remove ${stepLabel}`}
                          disabled={segments.length <= 1}
                          onClick={() => handleRemoveStep(seg.segmentId)}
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
                            <path d="M3 6h18" />
                            <path d="M8 6V4a1 1 0 0 1 1-1h6a1 1 0 0 1 1 1v2" />
                            <path d="M19 6l-1 14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2L5 6" />
                            <line x1="10" y1="11" x2="10" y2="17" />
                            <line x1="14" y1="11" x2="14" y2="17" />
                          </svg>
                        </button>
                      </div>
                    </div>
                  </div>
                );
              }}
            />

            <button
              type="button"
              className="secondary-button"
              disabled={segments.length >= MAX_STEPS}
              onClick={handleAddStep}
            >
              + Add Step
            </button>
          </section>

          {/* Delete Routine confirmation (edit mode only) */}
          {isExistingRoutine && routine && (
            <section className="editor-section" aria-label="Delete routine">
              {confirmingDelete ? (
                <div className="editor-delete-confirm" role="region" aria-label="Confirm delete routine">
                  <p className="card-copy">
                    Delete <strong>{routine.title}</strong>? This removes it from this device and
                    syncs the deletion to your household.
                  </p>
                  <div className="editor-delete-actions">
                    <button
                      type="button"
                      className="secondary-button"
                      onClick={() => setConfirmingDelete(false)}
                      disabled={isSaving}
                    >
                      Cancel
                    </button>
                    <button
                      type="button"
                      className="danger-button"
                      onClick={() => void handleConfirmDelete()}
                      disabled={isSaving}
                    >
                      Confirm Delete
                    </button>
                  </div>
                </div>
              ) : (
                <button
                  type="button"
                  className="danger-button"
                  onClick={() => setConfirmingDelete(true)}
                  disabled={isSaving}
                >
                  Delete Routine
                </button>
              )}
            </section>
          )}
        </form>
      </ModalSheet>

      <SegmentEditorSheet
        isOpen={editingSegment !== null}
        segment={editingSegment}
        customIcons={customIcons}
        isChristmas={isChristmas}
        onClose={() => setEditingStepId(null)}
        onChange={(updater) => {
          if (!editingSegment) return;
          updateSegment(editingSegment.segmentId, updater);
          if (validationError) setValidationError(null);
        }}
        onOpenIconPicker={() => {
          if (!editingSegment) return;
          setPickerTarget({ kind: "step", segmentId: editingSegment.segmentId });
        }}
      />

      <IconPickerModal
        isOpen={pickerTarget !== null}
        selectedIconKey={pickerSelectedIconKey}
        customIcons={customIcons}
        tintThemeKey={pickerTarget?.kind === "routine" ? themeKey : undefined}
        tintColorKey={
          pickerTarget?.kind === "step"
            ? (segments.find((seg) => seg.segmentId === pickerTarget.segmentId)?.colorKey ?? "mint")
            : undefined
        }
        onClose={() => setPickerTarget(null)}
        onSelect={(selectedKey, suggestedLabel) => {
          if (pickerTarget?.kind === "routine") {
            setIconKey(selectedKey);
          } else if (pickerTarget?.kind === "step") {
            updateSegment(pickerTarget.segmentId, (prev) => {
              const isDefaultTitle =
                prev.title.trim() === "" ||
                prev.title.trim() === "First Step" ||
                /^Step \d+$/.test(prev.title.trim());
              return {
                ...prev,
                iconKey: selectedKey,
                title: isDefaultTitle && suggestedLabel ? suggestedLabel : prev.title
              };
            });
          }
          setPickerTarget(null);
        }}
        onEditCustomIcon={
          onEditCustomIcon
            ? (iconId) => {
                setPickerTarget(null);
                onEditCustomIcon(iconId);
              }
            : undefined
        }
      />
    </>
  );
}
