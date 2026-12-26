import { useEffect, useId, useMemo, useRef, useState } from "react";
import {
  RoutineReminderCalculator,
  ScheduleDays,
  USE_DEFAULT_REMINDER_MINUTES,
  effectivePlannedSeconds,
  isCountedFlexSegment,
  type Routine,
  type RoutineSegment,
  type RoutineThemeKey
} from "@rootines/domain";
import { SOUND_CUE_OPTIONS, playCue } from "../../audio/chimeAudioEngine";
import { AccessibleSwitchRow } from "../../components/AccessibleSwitchRow";
import { IconPickerModal } from "../../components/IconPickerModal";
import { IconPreview } from "../../components/IconPreview";
import { ModalSheet } from "../../components/ModalSheet";
import { SortableList } from "../../components/SortableList";
import { useRoutineStore } from "../../data/routineStore";
import "../../components/shared.css";
import "./home.css";

export interface RoutineEditorSheetProps {
  isOpen: boolean;
  routine: Routine | null;
  isChristmas: boolean;
  onClose: () => void;
  onSaved?: (routine: Routine) => void;
  onEditCustomIcon?: (iconId: string) => void;
}

const MAX_STEPS = 25;
const MIN_STEP_SECONDS = 30;
const MAX_STEP_SECONDS = 7200;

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

const FLEX_UNIT_SECONDS_OPTIONS: readonly { readonly seconds: number; readonly label: string }[] = [
  { seconds: 60, label: "1m" },
  { seconds: 120, label: "2m" },
  { seconds: 180, label: "3m" },
  { seconds: 300, label: "5m" },
  { seconds: 600, label: "10m" }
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

function draftFromSeconds(seconds: number): { mins: string; secs: string } {
  const safe = Math.max(0, Math.trunc(seconds));
  return {
    mins: String(Math.floor(safe / 60)),
    secs: String(safe % 60)
  };
}

function buildDurationDrafts(
  segments: readonly RoutineSegment[]
): Record<string, { mins: string; secs: string }> {
  const drafts: Record<string, { mins: string; secs: string }> = {};
  for (const seg of segments) {
    drafts[seg.segmentId] = draftFromSeconds(effectivePlannedSeconds(seg));
  }
  return drafts;
}

function parseDurationDraft(draft: { mins: string; secs: string }): number | null {
  const trimmedMins = draft.mins.trim();
  const trimmedSecs = draft.secs.trim();
  if (trimmedMins === "" && trimmedSecs === "") return null;
  const parsedMins = trimmedMins === "" ? 0 : Number.parseInt(trimmedMins, 10);
  const parsedSecs = trimmedSecs === "" ? 0 : Number.parseInt(trimmedSecs, 10);
  if (Number.isNaN(parsedMins) || Number.isNaN(parsedSecs)) return null;
  const safeMins = Math.max(0, parsedMins);
  const safeSecs = Math.max(0, Math.min(parsedSecs, 59));
  return safeMins * 60 + safeSecs;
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
  const [durationDrafts, setDurationDrafts] = useState<
    Record<string, { mins: string; secs: string }>
  >({});
  const [validationError, setValidationError] = useState<string | null>(null);
  const [isSaving, setIsSaving] = useState(false);
  const [confirmingDelete, setConfirmingDelete] = useState(false);
  const [pickerTarget, setPickerTarget] = useState<IconPickerTarget>(null);
  const [expandedStepIds, setExpandedStepIds] = useState<Set<string>>(() => new Set());

  useEffect(() => {
    if (!isOpen) {
      lastInitKeyRef.current = null;
      setPickerTarget(null);
      setConfirmingDelete(false);
      setExpandedStepIds(new Set());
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
      setDurationDrafts(buildDurationDrafts(nextSegments));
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
      setDurationDrafts(buildDurationDrafts(initialSegments));
    }
    setValidationError(null);
    setConfirmingDelete(false);
    setIsSaving(false);
    setExpandedStepIds(new Set());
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
    const newSeg = createNewSegment(segments.length + 1);
    setSegments((prev) => {
      if (prev.length >= MAX_STEPS) return prev;
      return [...prev, newSeg];
    });
    setDurationDrafts((prev) => ({
      ...prev,
      [newSeg.segmentId]: draftFromSeconds(effectivePlannedSeconds(newSeg))
    }));
  };

  const handleRemoveStep = (segmentId: string) => {
    setSegments((prev) => {
      if (prev.length <= 1) return prev;
      return prev.filter((seg) => seg.segmentId !== segmentId);
    });
    setDurationDrafts((prev) => {
      const next = { ...prev };
      delete next[segmentId];
      return next;
    });
    setExpandedStepIds((prev) => {
      if (!prev.has(segmentId)) return prev;
      const next = new Set(prev);
      next.delete(segmentId);
      return next;
    });
  };

  const toggleStepExpanded = (segmentId: string) => {
    setExpandedStepIds((prev) => {
      const next = new Set(prev);
      if (next.has(segmentId)) {
        next.delete(segmentId);
      } else {
        next.add(segmentId);
      }
      return next;
    });
  };

  const handleFlexToggle = (seg: RoutineSegment) => {
    const nextSeconds = effectivePlannedSeconds(seg);
    updateSegment(seg.segmentId, (prev) => {
      if (prev.flexible) {
        return {
          ...prev,
          flexible: false,
          durationSeconds: effectivePlannedSeconds(prev),
          flexUnitCount: 1,
          flexUnitSeconds: 0
        };
      }
      return {
        ...prev,
        flexible: true,
        flexUnitCount: prev.flexUnitCount >= 1 ? Math.min(prev.flexUnitCount, 12) : 1
      };
    });
    setDurationDrafts((prev) => ({
      ...prev,
      [seg.segmentId]: draftFromSeconds(nextSeconds)
    }));
  };

  const handleFlexCountChange = (seg: RoutineSegment, nextCount: number) => {
    const clampedCount = Math.min(Math.max(Math.trunc(nextCount), 1), 12);
    const nextDuration =
      clampedCount === 1
        ? effectivePlannedSeconds(seg)
        : clampDurationSeconds(
            clampedCount * (seg.flexUnitSeconds >= MIN_STEP_SECONDS ? seg.flexUnitSeconds : 120)
          );
    updateSegment(seg.segmentId, (prev) => {
      if (clampedCount === 1) {
        return {
          ...prev,
          flexUnitCount: 1,
          flexUnitSeconds: 0,
          durationSeconds: effectivePlannedSeconds(prev)
        };
      }
      const nextUnitSeconds = prev.flexUnitSeconds >= MIN_STEP_SECONDS ? prev.flexUnitSeconds : 120;
      return {
        ...prev,
        flexUnitCount: clampedCount,
        flexUnitSeconds: nextUnitSeconds,
        durationSeconds: clampDurationSeconds(clampedCount * nextUnitSeconds)
      };
    });
    setDurationDrafts((prev) => ({
      ...prev,
      [seg.segmentId]: draftFromSeconds(nextDuration)
    }));
  };

  const handleFlexUnitSecondsSelect = (seg: RoutineSegment, unitSeconds: number) => {
    const count = Math.max(seg.flexUnitCount, 2);
    const nextDuration = clampDurationSeconds(count * unitSeconds);
    updateSegment(seg.segmentId, (prev) => {
      const prevCount = Math.max(prev.flexUnitCount, 2);
      return {
        ...prev,
        flexUnitCount: prevCount,
        flexUnitSeconds: unitSeconds,
        durationSeconds: clampDurationSeconds(prevCount * unitSeconds)
      };
    });
    setDurationDrafts((prev) => ({
      ...prev,
      [seg.segmentId]: draftFromSeconds(nextDuration)
    }));
  };

  const handleDurationChange = (seg: RoutineSegment, minutesRaw: string, secondsRaw: string) => {
    const nextDraft = { mins: minutesRaw, secs: secondsRaw };
    setDurationDrafts((prev) => ({
      ...prev,
      [seg.segmentId]: nextDraft
    }));
    const parsedTotal = parseDurationDraft(nextDraft);
    if (parsedTotal !== null && parsedTotal >= MIN_STEP_SECONDS && parsedTotal <= MAX_STEP_SECONDS) {
      updateSegment(seg.segmentId, (prev) => ({
        ...prev,
        durationSeconds: parsedTotal
      }));
    }
  };

  const handleDurationBlur = (seg: RoutineSegment) => {
    const currentDraft = durationDrafts[seg.segmentId] ?? draftFromSeconds(effectivePlannedSeconds(seg));
    const parsedTotal = parseDurationDraft(currentDraft);
    const clamped = clampDurationSeconds(parsedTotal ?? effectivePlannedSeconds(seg));
    updateSegment(seg.segmentId, (prev) => ({
      ...prev,
      durationSeconds: clamped
    }));
    setDurationDrafts((prev) => ({
      ...prev,
      [seg.segmentId]: draftFromSeconds(clamped)
    }));
  };

  const handleSave = async () => {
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
      const draft = durationDrafts[seg.segmentId];
      const parsedDraftTotal = !counted && draft ? parseDurationDraft(draft) : null;
      const resolvedDuration = counted
        ? effectivePlannedSeconds(seg)
        : clampDurationSeconds(parsedDraftTotal ?? effectivePlannedSeconds(seg));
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

  return (
    <>
      <ModalSheet
        isOpen={isOpen}
        title={routine ? "Edit Routine" : "New Routine"}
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
              <button
                type="submit"
                form={formId}
                className="primary-button"
                disabled={isSaving}
              >
                {isSaving ? "Saving…" : "Save Routine"}
              </button>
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

          {/* Title & Icon */}
          <section className="editor-section" aria-label="Routine details">
            <div className="form-field">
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

            <div className="editor-icon-row">
              <button
                type="button"
                className="secondary-button editor-icon-button"
                onClick={() => setPickerTarget({ kind: "routine" })}
              >
                <IconPreview iconKey={iconKey} customIcons={customIcons} size={32} decorative />
                <span>Choose routine icon</span>
              </button>
            </div>

            <div className="form-field">
              <span className="form-label">Card Theme</span>
              <div className="choice-grid" role="group" aria-label="Routine card theme">
                {ROUTINE_THEME_OPTIONS.map((option) => {
                  const selected = themeKey === option.key;
                  return (
                    <button
                      key={option.key}
                      type="button"
                      className="choice-pill"
                      aria-pressed={selected}
                      onClick={() => setThemeKey(option.key)}
                    >
                      {selected && <span aria-hidden="true">✓</span>}
                      <span aria-hidden="true">{option.glyph}</span>
                      <span>{option.label}</span>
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

          {/* Assigned children */}
          {children.length > 0 && (
            <section className="editor-section" aria-label="Assigned children">
              <span className="form-label">Assigned Children</span>
              <p className="form-hint">
                Leave unchecked to show this routine for every child.
              </p>
              <div className="choice-grid" role="group" aria-label="Assign children">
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
                  description="Saves your preferred lead time (background push reminders arrive in v1.1)."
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
              ariaLabel="Routine steps"
              renderItem={(seg, idx, controls) => {
                const stepLabel = seg.title.trim() || `Step ${idx + 1}`;
                const plannedSeconds = effectivePlannedSeconds(seg);
                const fallbackDraft = draftFromSeconds(plannedSeconds);
                const draft = durationDrafts[seg.segmentId] ?? fallbackDraft;
                const draftMins = draft.mins;
                const draftSecs = draft.secs;
                const countedFlex = isCountedFlexSegment(seg);
                const stepTitleId = `${baseId}-step-title-${seg.segmentId}`;
                const stepMinId = `${baseId}-step-min-${seg.segmentId}`;
                const stepSecId = `${baseId}-step-sec-${seg.segmentId}`;
                const stepCueId = `${baseId}-step-cue-${seg.segmentId}`;
                const stepOptionsId = `${baseId}-step-options-${seg.segmentId}`;
                const isExpanded = expandedStepIds.has(seg.segmentId);

                return (
                  <div className="editor-step-card">
                    <div className="editor-step-top">
                      <div className="editor-step-meta-row">
                        <span className="badge-pill badge-pill--muted">Step {idx + 1}</span>
                        <button
                          type="button"
                          className="icon-button"
                          aria-label={`Choose icon for ${stepLabel}`}
                          onClick={() =>
                            setPickerTarget({ kind: "step", segmentId: seg.segmentId })
                          }
                        >
                          <IconPreview
                            iconKey={seg.iconKey}
                            customIcons={customIcons}
                            size={28}
                            decorative
                          />
                        </button>
                      </div>
                      <div className="editor-step-meta-row">
                        {controls.renderControls()}
                        <button
                          type="button"
                          className="danger-button"
                          aria-label={`Remove ${stepLabel}`}
                          disabled={segments.length <= 1}
                          onClick={() => handleRemoveStep(seg.segmentId)}
                        >
                          Remove
                        </button>
                      </div>
                    </div>

                    <div className="form-field">
                      <label htmlFor={stepTitleId} className="form-label">
                        Step Title
                      </label>
                      <input
                        id={stepTitleId}
                        type="text"
                        className="text-input"
                        maxLength={40}
                        value={seg.title}
                        placeholder="e.g., Brush Teeth"
                        onChange={(event) => {
                          const value = event.target.value;
                          updateSegment(seg.segmentId, (prev) => ({ ...prev, title: value }));
                          if (validationError) setValidationError(null);
                        }}
                      />
                    </div>

                    {!countedFlex && (
                      <div className="editor-duration-grid">
                        <div className="form-field editor-duration-field">
                          <label htmlFor={stepMinId} className="form-label">
                            Minutes
                          </label>
                          <input
                            id={stepMinId}
                            type="number"
                            inputMode="numeric"
                            min={0}
                            max={120}
                            className="text-input"
                            value={draftMins}
                            onChange={(event) =>
                              handleDurationChange(seg, event.target.value, draftSecs)
                            }
                            onBlur={() => handleDurationBlur(seg)}
                          />
                        </div>
                        <div className="form-field editor-duration-field">
                          <label htmlFor={stepSecId} className="form-label">
                            Seconds
                          </label>
                          <input
                            id={stepSecId}
                            type="number"
                            inputMode="numeric"
                            min={0}
                            max={59}
                            className="text-input"
                            value={draftSecs}
                            onChange={(event) =>
                              handleDurationChange(seg, draftMins, event.target.value)
                            }
                            onBlur={() => handleDurationBlur(seg)}
                          />
                        </div>
                      </div>
                    )}

                    <div className="editor-step-disclosure-row">
                      <div className="editor-step-summary-badges">
                        {seg.flexible && (
                          <span className="badge-pill">
                            {countedFlex
                              ? `Flexible · ${seg.flexUnitCount} × ${Math.round(seg.flexUnitSeconds / 60)}m`
                              : "Flexible"}
                          </span>
                        )}
                        {!isExpanded && seg.soundCue !== "chime" && (
                          <span className="badge-pill badge-pill--muted">
                            {resolveCueLabel(seg.soundCue)}
                          </span>
                        )}
                      </div>
                      <button
                        type="button"
                        className="secondary-button editor-step-more-button"
                        aria-expanded={isExpanded}
                        aria-controls={stepOptionsId}
                        aria-label={`${isExpanded ? "Hide" : "More"} options for ${stepLabel}`}
                        onClick={() => toggleStepExpanded(seg.segmentId)}
                      >
                        {isExpanded ? "Hide options" : "More options"}
                      </button>
                    </div>

                    {isExpanded && (
                      <div id={stepOptionsId} className="editor-step-options">
                        <div className="editor-audio-row">
                          <div className="form-field editor-audio-select-wrap">
                            <label htmlFor={stepCueId} className="form-label">
                              Sound Cue
                            </label>
                            <select
                              id={stepCueId}
                              className="text-input"
                              value={seg.soundCue}
                              onChange={(event) => {
                                const cue = event.target.value;
                                updateSegment(seg.segmentId, (prev) => ({
                                  ...prev,
                                  soundCue: cue
                                }));
                              }}
                            >
                              {EDITOR_SOUND_CUES.map((cueOption) => (
                                <option key={cueOption.key} value={cueOption.key}>
                                  {cueOption.label}
                                </option>
                              ))}
                            </select>
                          </div>
                          <button
                            type="button"
                            className="secondary-button"
                            aria-label={`Preview Chime (${resolveCueLabel(seg.soundCue)}) for ${stepLabel}`}
                            onClick={() => {
                              void playCue(seg.soundCue, {
                                isChristmas,
                                enabled: true
                              });
                            }}
                          >
                            Preview Chime
                          </button>
                        </div>

                        <AccessibleSwitchRow
                          title="Flexible Step"
                          description="Can shrink or trim extra items if running behind schedule."
                          checked={seg.flexible}
                          onToggle={() => handleFlexToggle(seg)}
                        />

                        {seg.flexible && (
                          <div className="form-field">
                            <span className="form-label">Counted Items (1–12)</span>
                            <p className="form-hint">
                              Set 2 or more (for example, 3 books) to drop whole items before trimming.
                            </p>
                            <div className="editor-stepper-row">
                              <button
                                type="button"
                                className="secondary-button"
                                aria-label={`Decrease counted items for ${stepLabel}`}
                                disabled={seg.flexUnitCount <= 1}
                                onClick={() => handleFlexCountChange(seg, seg.flexUnitCount - 1)}
                              >
                                −
                              </button>
                              <span className="editor-stepper-value" aria-live="polite">
                                {seg.flexUnitCount}
                              </span>
                              <button
                                type="button"
                                className="secondary-button"
                                aria-label={`Increase counted items for ${stepLabel}`}
                                disabled={seg.flexUnitCount >= 12}
                                onClick={() => handleFlexCountChange(seg, seg.flexUnitCount + 1)}
                              >
                                +
                              </button>
                            </div>

                            {seg.flexUnitCount > 1 && (
                              <div className="form-field">
                                <span className="form-label">Time Per Item</span>
                                <div className="choice-grid" role="group" aria-label="Time per item">
                                  {FLEX_UNIT_SECONDS_OPTIONS.map((option) => {
                                    const selected = seg.flexUnitSeconds === option.seconds;
                                    return (
                                      <button
                                        key={option.seconds}
                                        type="button"
                                        className="choice-pill"
                                        aria-pressed={selected}
                                        onClick={() =>
                                          handleFlexUnitSecondsSelect(seg, option.seconds)
                                        }
                                      >
                                        {selected && <span aria-hidden="true">✓</span>}
                                        <span>{option.label}</span>
                                      </button>
                                    );
                                  })}
                                </div>
                                <p className="form-hint">
                                  Planned total: {seg.flexUnitCount} ×{" "}
                                  {Math.round(seg.flexUnitSeconds / 60)}m ={" "}
                                  {formatTotalSecondsSummary(effectivePlannedSeconds(seg))}
                                </p>
                              </div>
                            )}
                          </div>
                        )}
                      </div>
                    )}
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
          {routine && (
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

      <IconPickerModal
        isOpen={pickerTarget !== null}
        selectedIconKey={pickerSelectedIconKey}
        customIcons={customIcons}
        onClose={() => setPickerTarget(null)}
        onSelect={(selectedKey) => {
          if (pickerTarget?.kind === "routine") {
            setIconKey(selectedKey);
          } else if (pickerTarget?.kind === "step") {
            updateSegment(pickerTarget.segmentId, (prev) => ({ ...prev, iconKey: selectedKey }));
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
