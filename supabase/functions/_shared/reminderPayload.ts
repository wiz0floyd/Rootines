export interface DueStartReminderRow {
  subscription_id: string;
  user_id: string;
  household_id: string;
  device_id: string;
  endpoint: string;
  p256dh: string;
  auth: string;
  timezone: string;
  routine_id: string;
  routine_title: string;
  target_hour: number;
  target_minute: number;
  planned_minutes: number;
  effective_lead_minutes: number;
  scheduled_for_date: string;
  recommended_start_at: string;
  scheduled_fire_at: string;
}

export interface RoutineStartAlertRow {
  subscription_id: string;
  run_id: string;
  endpoint: string;
  p256dh: string;
  auth: string;
  timezone: string;
  child_id: string;
  child_name: string;
  routine_title: string;
  started_by_name: string;
  step_count: number;
  expected_finish_at: string;
  queued_at?: string;
}

export interface RunningRoutineUpdateRow {
  subscription_id: string;
  endpoint: string;
  p256dh: string;
  auth: string;
  timezone: string;
  child_id: string;
  kind: "step" | "finished" | "ended";
  child_name: string;
  routine_title: string;
  step_title: string;
  step_number: number;
  step_count: number;
  status: string;
  segment_end_epoch_millis: number;
  seq: number;
}

export type StepOvertimeRow = Pick<
  RunningRoutineUpdateRow,
  | "subscription_id"
  | "endpoint"
  | "p256dh"
  | "auth"
  | "child_id"
  | "child_name"
  | "routine_title"
  | "step_title"
  | "step_number"
  | "step_count"
  | "seq"
> & { run_id: string; segment_id: string };

export interface RootinesPushPayload {
  title: string;
  body: string;
  routineId: string | null;
  /** Opens this child's live timer when tapped. */
  childId?: string;
  url: string;
  tag: string;
  isTest: boolean;
  /** Replaces the text without sound. */
  silent?: boolean;
  /** Skipped while Rootines is open on the device. Never set for Apple, which must show every push. */
  hideWhenOpen?: boolean;
  /** Server time in milliseconds. A push older than the notification on screen is ignored. */
  seq?: number;
}

export type PushDeliveryOutcome = "delivered" | "gone" | "retry";

export function formatClockTime(hour24: number, minute: number): string {
  const safeHour = ((Math.trunc(hour24) % 24) + 24) % 24;
  const safeMinute = ((Math.trunc(minute) % 60) + 60) % 60;
  const meridiem = safeHour >= 12 ? "PM" : "AM";
  const hour12 = safeHour % 12 === 0 ? 12 : safeHour % 12;
  return `${hour12}:${String(safeMinute).padStart(2, "0")} ${meridiem}`;
}

export function formatIsoTimeInTimezone(isoTimestamp: string, timezone: string): string {
  const date = new Date(isoTimestamp);
  if (Number.isNaN(date.getTime())) {
    return "now";
  }
  try {
    return new Intl.DateTimeFormat("en-US", {
      timeZone: timezone || "UTC",
      hour: "numeric",
      minute: "2-digit",
      hour12: true
    }).format(date);
  } catch {
    return new Intl.DateTimeFormat("en-US", {
      timeZone: "UTC",
      hour: "numeric",
      minute: "2-digit",
      hour12: true
    }).format(date);
  }
}

export function buildStartReminderPayload(row: DueStartReminderRow): RootinesPushPayload {
  const startLabel = formatIsoTimeInTimezone(row.recommended_start_at, row.timezone);
  const finishLabel = formatClockTime(row.target_hour, row.target_minute);
  const encodedId = encodeURIComponent(row.routine_id);
  return {
    title: `Time to start ${row.routine_title}`,
    body: `Start by ${startLabel} to finish by ${finishLabel}.`,
    routineId: row.routine_id,
    url: `/?startRoutine=${encodedId}`,
    tag: `rootines-start-${row.routine_id}`,
    isTest: false
  };
}

export function buildRoutineStartAlertPayload(row: RoutineStartAlertRow): RootinesPushPayload {
  const steps = `${row.step_count} ${row.step_count === 1 ? "step" : "steps"}`;
  const finish = formatIsoTimeInTimezone(row.expected_finish_at, row.timezone);
  return {
    title: `${row.child_name} started ${row.routine_title}`,
    body: `Started by ${row.started_by_name}. ${steps}, done around ${finish}.`,
    routineId: null,
    childId: row.child_id,
    url: `/?openTimer=${encodeURIComponent(row.child_id)}`,
    tag: `rootines-run-${row.child_id}`,
    isTest: false,
    ...(row.queued_at ? { seq: Date.parse(row.queued_at) } : {})
  };
}

function runningRoutineBase(row: RunningRoutineUpdateRow | StepOvertimeRow) {
  return {
    body: `Step ${row.step_number} of ${row.step_count} · ${row.routine_title}`,
    routineId: null,
    childId: row.child_id,
    url: `/?openTimer=${encodeURIComponent(row.child_id)}`,
    tag: `rootines-run-${row.child_id}`,
    isTest: false,
    hideWhenOpen: !row.endpoint.startsWith("https://web.push.apple.com/"),
    seq: Number(row.seq)
  };
}

/** Keep the wording in step with web/src/pwa/runningRoutineNotification.ts. */
export function buildRunningRoutinePayload(
  row: RunningRoutineUpdateRow,
  nowEpochMillis: number = Date.now()
): RootinesPushPayload {
  const base = { ...runningRoutineBase(row), silent: true };
  const child = row.child_name === "Kiddo" ? "" : row.child_name;
  if (row.kind === "finished") {
    return {
      ...base,
      title: child ? `${child} finished ${row.routine_title}` : `${row.routine_title} finished`,
      body: "All steps are done."
    };
  }
  if (row.kind === "ended") {
    return {
      ...base,
      title: child ? `${child}'s ${row.routine_title} ended` : `${row.routine_title} ended`,
      body: "It was ended early."
    };
  }
  const step = child ? `${child} · ${row.step_title}` : row.step_title;
  const end = Number(row.segment_end_epoch_millis);
  if (row.status === "paused") return { ...base, title: `${step} paused` };
  if (end <= nowEpochMillis) return { ...base, title: `${step} is taking extra time` };
  return {
    ...base,
    title: `${step} until ${formatIsoTimeInTimezone(new Date(end).toISOString(), row.timezone)}`
  };
}

export function buildStepOvertimePayload(row: StepOvertimeRow): RootinesPushPayload {
  const child = row.child_name === "Kiddo" ? "" : `${row.child_name} · `;
  return {
    ...runningRoutineBase(row),
    title: `${child}${row.step_title} is taking extra time`,
    silent: false
  };
}

/** Push services keep only the newest undelivered message per topic (RFC 8030: 32 URL-safe characters). */
export function pushTopicForChild(childId: string): string {
  let a = 0x811c9dc5;
  let b = 0x01000193;
  for (let i = 0; i < childId.length; i++) {
    a = Math.imul(a ^ childId.charCodeAt(i), 0x01000193) >>> 0;
    b = Math.imul(b + childId.charCodeAt(i), 0x85ebca6b) >>> 0;
  }
  return `run-${a.toString(16)}-${b.toString(16)}`;
}

export function buildTestReminderPayload(): RootinesPushPayload {
  return {
    title: "Rootines Test Notification",
    body: "Notifications are working on this device!",
    routineId: null,
    url: "/",
    tag: "rootines-test-reminder",
    isTest: true
  };
}

export function classifyPushStatusCode(statusCode: number | undefined): PushDeliveryOutcome {
  if (statusCode === 200 || statusCode === 201 || statusCode === 202) {
    return "delivered";
  }
  if (statusCode === 404 || statusCode === 410) {
    return "gone";
  }
  return "retry";
}
