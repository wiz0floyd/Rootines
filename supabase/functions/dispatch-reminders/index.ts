import type { SupabaseClient } from "npm:@supabase/supabase-js@2";
import { withSupabase } from "npm:@supabase/server@1";
import {
  buildRoutineStartAlertPayload,
  buildStartReminderPayload,
  type DueStartReminderRow,
  type RoutineStartAlertRow
} from "../_shared/reminderPayload.ts";
import { sendWebPushNotification } from "../_shared/webPush.ts";

/**
 * Scheduled Edge Function invoked every minute by pg_cron + pg_net using the
 * project's secret key (`apikey` header).
 *
 * 1. Queries due start-time reminders via `get_due_start_reminders()`.
 * 2. Sends encrypted RFC 8030 + VAPID Web Push notifications.
 * 3. Records delivered reminders in `reminder_deliveries` (at-most-once).
 * 4. Deletes stale `404`/`410 Gone` subscriptions automatically.
 * 5. Prunes delivery ledger rows older than 7 days.
 *
 * Every call first sends queued routine start alerts. The `active_sessions` trigger
 * calls with `{ mode: "routine-start-alerts" }` to send only those, so it can never
 * race the scheduled run into sending a start-time reminder twice.
 */
async function sendRoutineStartAlerts(
  admin: SupabaseClient
): Promise<{ delivered: number; pruned: number; retried: number; error?: string }> {
  const totals = { delivered: 0, pruned: 0, retried: 0 };
  const { data, error } = await admin.rpc("claim_routine_start_alerts");
  if (error) {
    console.error("claim_routine_start_alerts failed:", error.message);
    return { ...totals, error: error.message };
  }

  await Promise.all(
    ((data ?? []) as RoutineStartAlertRow[]).map(async (row) => {
      const result = await sendWebPushNotification(row, buildRoutineStartAlertPayload(row));
      if (result.outcome === "delivered") {
        totals.delivered += 1;
      } else if (result.outcome === "gone") {
        await admin.from("push_subscriptions").delete().eq("id", row.subscription_id);
        totals.pruned += 1;
      } else {
        // Release the claim so the next scheduled run retries (3 attempts within 5 minutes)
        await admin
          .from("routine_start_alerts")
          .update({ claimed_at: null })
          .eq("subscription_id", row.subscription_id)
          .eq("run_id", row.run_id);
        totals.retried += 1;
        console.warn(
          `Transient start alert failure (status ${result.statusCode ?? "unknown"}): ${result.errorMessage ?? ""}`
        );
      }
    })
  );
  return totals;
}

export default {
  fetch: withSupabase({ auth: "secret" }, async (req, ctx) => {
    if (req.method !== "POST") {
      return Response.json({ error: "Method not allowed" }, { status: 405 });
    }

    const admin = ctx.supabaseAdmin;
    const body = (await req.json().catch(() => null)) as { mode?: unknown } | null;
    const startAlerts = await sendRoutineStartAlerts(admin);
    if (body?.mode === "routine-start-alerts") {
      return Response.json({ startAlerts }, { status: startAlerts.error ? 500 : 200 });
    }

    const { data: dueRows, error: dueError } = await admin.rpc("get_due_start_reminders");
    if (dueError) {
      console.error("get_due_start_reminders failed:", dueError.message);
      return Response.json({ error: dueError.message }, { status: 500 });
    }

    const reminders = (dueRows ?? []) as DueStartReminderRow[];
    let delivered = 0;
    let pruned = 0;
    let retried = 0;

    for (const row of reminders) {
      const payload = buildStartReminderPayload(row);
      const result = await sendWebPushNotification(
        {
          endpoint: row.endpoint,
          p256dh: row.p256dh,
          auth: row.auth
        },
        payload
      );

      if (result.outcome === "delivered") {
        const { error: insertErr } = await admin.from("reminder_deliveries").upsert(
          {
            subscription_id: row.subscription_id,
            routine_id: row.routine_id,
            scheduled_for_date: row.scheduled_for_date,
            scheduled_fire_at: row.scheduled_fire_at
          },
          { onConflict: "subscription_id,routine_id,scheduled_for_date", ignoreDuplicates: true }
        );
        if (insertErr) {
          console.error("Failed to record reminder delivery:", insertErr.message);
        } else {
          delivered += 1;
        }
      } else if (result.outcome === "gone") {
        const { error: deleteErr } = await admin
          .from("push_subscriptions")
          .delete()
          .eq("id", row.subscription_id);
        if (deleteErr) {
          console.error("Failed to prune stale subscription:", deleteErr.message);
        } else {
          pruned += 1;
        }
      } else {
        retried += 1;
        console.warn(
          `Transient push failure for subscription ${row.subscription_id} (status ${result.statusCode ?? "unknown"}): ${result.errorMessage ?? ""}`
        );
      }
    }

    // Periodically prune ledger rows older than 7 days
    await admin.rpc("prune_old_reminder_deliveries");

    return Response.json({
      checked: reminders.length,
      delivered,
      pruned,
      retried,
      startAlerts
    });
  })
};
