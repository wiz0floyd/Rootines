import webpush from "npm:web-push@3.6.7";
import {
  classifyPushStatusCode,
  type PushDeliveryOutcome,
  type RootinesPushPayload
} from "./reminderPayload.ts";

export interface WebPushSubscriptionTarget {
  endpoint: string;
  p256dh: string;
  auth: string;
}

export interface WebPushSendResult {
  outcome: PushDeliveryOutcome;
  statusCode?: number;
  errorMessage?: string;
}

let vapidConfigured = false;

function ensureVapidConfigured(): void {
  if (vapidConfigured) return;
  const publicKey = Deno.env.get("VAPID_PUBLIC_KEY")?.trim();
  const privateKey = Deno.env.get("VAPID_PRIVATE_KEY")?.trim();
  const subject = Deno.env.get("VAPID_SUBJECT")?.trim() || "mailto:rootines@wiz0floyd.do";

  if (!publicKey || !privateKey) {
    throw new Error("Missing VAPID_PUBLIC_KEY or VAPID_PRIVATE_KEY Edge Function secrets.");
  }

  webpush.setVapidDetails(subject, publicKey, privateKey);
  vapidConfigured = true;
}

export async function sendWebPushNotification(
  target: WebPushSubscriptionTarget,
  payload: RootinesPushPayload,
  topic?: string
): Promise<WebPushSendResult> {
  ensureVapidConfigured();

  try {
    const response = await webpush.sendNotification(
      {
        endpoint: target.endpoint,
        keys: {
          p256dh: target.p256dh,
          auth: target.auth
        }
      },
      JSON.stringify(payload),
      {
        TTL: 300,
        urgency: "high",
        ...(topic ? { topic } : {})
      }
    );
    const statusCode = typeof response?.statusCode === "number" ? response.statusCode : 201;
    return {
      outcome: classifyPushStatusCode(statusCode),
      statusCode
    };
  } catch (err: unknown) {
    const statusCode =
      typeof err === "object" && err !== null && "statusCode" in err
        ? Number((err as { statusCode?: unknown }).statusCode)
        : undefined;
    const errorMessage = err instanceof Error ? err.message : String(err);
    return {
      outcome: classifyPushStatusCode(Number.isFinite(statusCode) ? statusCode : undefined),
      statusCode: Number.isFinite(statusCode) ? statusCode : undefined,
      errorMessage
    };
  }
}

export const CORS_HEADERS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS"
};
