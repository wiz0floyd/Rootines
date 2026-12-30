import { withSupabase } from "npm:@supabase/server@1";
import { buildTestReminderPayload } from "../_shared/reminderPayload.ts";
import { CORS_HEADERS, sendWebPushNotification } from "../_shared/webPush.ts";

/**
 * Authenticated Edge Function invoked by a signed-in caregiver from
 * Notification & Chime Settings to verify Web Push delivery on their current device.
 * Uses RLS-scoped `ctx.supabase` so a caller can only push to their own device.
 */
const authedFetch = withSupabase({ auth: "user" }, async (req, ctx) => {
  if (req.method !== "POST") {
    return Response.json({ error: "Method not allowed" }, { status: 405, headers: CORS_HEADERS });
  }

  let deviceId = "";
  try {
    const body = (await req.json()) as { deviceId?: unknown };
    deviceId = typeof body?.deviceId === "string" ? body.deviceId.trim() : "";
  } catch {
    return Response.json({ error: "Invalid JSON body" }, { status: 400, headers: CORS_HEADERS });
  }

  if (!deviceId || deviceId.length > 64) {
    return Response.json(
      { error: "deviceId is required (1-64 chars)" },
      { status: 400, headers: CORS_HEADERS }
    );
  }

  const { data: sub, error: lookupError } = await ctx.supabase
    .from("push_subscriptions")
    .select(
      "id, endpoint, p256dh, auth, start_reminders_enabled, routine_start_alerts_enabled, show_current_step_enabled, step_overtime_enabled"
    )
    .eq("device_id", deviceId)
    .maybeSingle();

  if (lookupError) {
    return Response.json({ error: lookupError.message }, { status: 500, headers: CORS_HEADERS });
  }

  if (!sub || !(
    sub.start_reminders_enabled ||
    sub.routine_start_alerts_enabled ||
    sub.show_current_step_enabled ||
    sub.step_overtime_enabled
  )) {
    return Response.json(
      { error: "Notifications are not active on this device yet." },
      { status: 404, headers: CORS_HEADERS }
    );
  }

  const result = await sendWebPushNotification(
    {
      endpoint: sub.endpoint,
      p256dh: sub.p256dh,
      auth: sub.auth
    },
    buildTestReminderPayload()
  );

  if (result.outcome === "gone") {
    await ctx.supabase.from("push_subscriptions").delete().eq("id", sub.id);
    return Response.json(
      {
        sent: false,
        pruned: true,
        error: "This device's push subscription expired. Turn notifications off and back on to reconnect."
      },
      { status: 410, headers: CORS_HEADERS }
    );
  }

  if (result.outcome !== "delivered") {
    return Response.json(
      {
        sent: false,
        error: result.errorMessage ?? "Push service temporarily unavailable. Please try again."
      },
      { status: 502, headers: CORS_HEADERS }
    );
  }

  return Response.json({ sent: true }, { status: 200, headers: CORS_HEADERS });
});

export default {
  fetch: (req: Request): Promise<Response> | Response => {
    if (req.method === "OPTIONS") {
      return new Response("ok", { headers: CORS_HEADERS });
    }
    return authedFetch(req);
  }
};
