import type { ActiveTimerState } from "../timer/timerEngine";

const SHOW_CURRENT_STEP_KEY = "rootines.showCurrentStep";

/** Kept on this device only: it works without an account, and must not follow synced settings. */
export function readShowCurrentStep(): boolean {
  try {
    return window.localStorage.getItem(SHOW_CURRENT_STEP_KEY) === "true";
  } catch {
    return false;
  }
}

export function writeShowCurrentStep(on: boolean): void {
  try {
    window.localStorage.setItem(SHOW_CURRENT_STEP_KEY, String(on));
  } catch {
    // Ignore storage quota/privacy mode failures.
  }
}

export function canShowLocalNotifications(): boolean {
  return typeof window !== "undefined" && "Notification" in window && "serviceWorker" in navigator;
}

export interface CurrentStepNotification {
  title: string;
  body: string;
  tag: string;
  childId: string;
  url: string;
}

/**
 * The current step for the notification shown when Rootines is left mid-routine, or null when there
 * is nothing to show. Keep the wording in step with `buildRunningRoutinePayload` in
 * supabase/functions/_shared/reminderPayload.ts.
 */
export function buildCurrentStepNotification(
  state: ActiveTimerState | null,
  nowEpochMillis: number = Date.now(),
  timeZone?: string
): CurrentStepNotification | null {
  if (!state || state.status === "finished") return null;
  const { segments, title: routineTitle } = state.routineSnapshot;
  const segment = segments[state.currentSegmentIndex];
  if (!segment) return null;

  const left = new Set([...state.skippedSegmentIds, ...state.flexPlan.trimmedSegmentIds]);
  const completed = new Set(state.completedSegmentIds);
  const total = Math.max(1, segments.filter((s) => !left.has(s.segmentId)).length);
  const done = segments.filter((s) => completed.has(s.segmentId)).length;
  const step = state.childName === "Kiddo" ? segment.title : `${state.childName} · ${segment.title}`;

  let title: string;
  if (state.status === "paused") {
    title = `${step} paused`;
  } else if (state.segmentEndEpochMillis <= nowEpochMillis) {
    title = `${step} is taking extra time`;
  } else {
    const end = new Intl.DateTimeFormat("en-US", {
      timeZone,
      hour: "numeric",
      minute: "2-digit",
      hour12: true
    }).format(state.segmentEndEpochMillis);
    title = `${step} until ${end}`;
  }
  return {
    title,
    body: `Step ${Math.min(done + 1, total)} of ${total} · ${routineTitle}`,
    tag: `rootines-run-${state.childId}`,
    childId: state.childId,
    url: `/?openTimer=${encodeURIComponent(state.childId)}`
  };
}

function postToWorker(message: unknown): void {
  if (!canShowLocalNotifications()) return;
  void navigator.serviceWorker.ready
    .then((registration) => registration.active?.postMessage(message))
    .catch(() => undefined);
}

/** `seq` is server time, so later pushes about this run can be ordered against it. */
export function showCurrentStep(notification: CurrentStepNotification, seq: number): void {
  if (!canShowLocalNotifications() || Notification.permission !== "granted") return;
  postToWorker({ type: "ROOTINES_SHOW_STEP", notification: { ...notification, seq } });
}

export function clearCurrentStep(childId: string): void {
  postToWorker({ type: "ROOTINES_CLEAR_STEP", childId });
}
