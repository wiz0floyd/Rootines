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
}

export interface RootinesPushPayload {
  title: string;
  body: string;
  routineId: string | null;
  /** Opens this child's live timer when tapped. */
  childId?: string;
  url: string;
  tag: string;
  isTest: boolean;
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
    isTest: false
  };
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
