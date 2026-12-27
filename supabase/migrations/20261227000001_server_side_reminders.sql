-- v1.1 Server-Side Start-Time Reminders (Web Push) Migration
-- 1. Create public.push_subscriptions (per-device Web Push registration with strict RLS & household_members cascade)
-- 2. Create public.reminder_deliveries (server-only at-most-once idempotency ledger)
-- 3. Add routine_effective_planned_minutes(), get_due_start_reminders(), and prune_old_reminder_deliveries()
-- 4. Revoke PUBLIC/anon/authenticated execute on server-only scheduling functions; grant to service_role

-- Ensure service_role exists when running against vanilla Postgres in CI/Docker
DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'service_role') THEN
    CREATE ROLE service_role NOLOGIN;
  END IF;
END $$;

-- ============================================================================
-- 1. Core Tables
-- ============================================================================

CREATE TABLE IF NOT EXISTS public.push_subscriptions (
  id                            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id                       uuid NOT NULL,
  household_id                  text NOT NULL REFERENCES public.households(id) ON DELETE CASCADE,
  device_id                     text NOT NULL CHECK (char_length(device_id) BETWEEN 1 AND 64),
  endpoint                      text NOT NULL UNIQUE CHECK (char_length(endpoint) BETWEEN 16 AND 2048),
  p256dh                        text NOT NULL CHECK (char_length(p256dh) BETWEEN 16 AND 512),
  auth                          text NOT NULL CHECK (char_length(auth) BETWEEN 8 AND 256),
  timezone                      text NOT NULL DEFAULT 'UTC' CHECK (char_length(timezone) BETWEEN 1 AND 64),
  start_reminders_enabled       boolean NOT NULL DEFAULT true,
  default_reminder_lead_minutes int NOT NULL DEFAULT 5 CHECK (default_reminder_lead_minutes BETWEEN 0 AND 120),
  device_label                  text NOT NULL DEFAULT '' CHECK (char_length(device_label) <= 80),
  failure_count                 int NOT NULL DEFAULT 0 CHECK (failure_count >= 0),
  last_seen_at                  timestamptz NOT NULL DEFAULT now(),
  created_at                    timestamptz NOT NULL DEFAULT now(),
  updated_at                    timestamptz NOT NULL DEFAULT now(),
  UNIQUE (user_id, device_id),
  CONSTRAINT push_subscriptions_member_fk
    FOREIGN KEY (household_id, user_id)
    REFERENCES public.household_members(household_id, user_id)
    ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_push_subscriptions_household_enabled
  ON public.push_subscriptions (household_id)
  WHERE start_reminders_enabled = true;

CREATE TABLE IF NOT EXISTS public.reminder_deliveries (
  subscription_id    uuid NOT NULL REFERENCES public.push_subscriptions(id) ON DELETE CASCADE,
  routine_id         text NOT NULL CHECK (routine_id ~ '^[a-zA-Z0-9_\-]{1,128}$'),
  scheduled_for_date date NOT NULL,
  scheduled_fire_at  timestamptz NOT NULL,
  sent_at            timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (subscription_id, routine_id, scheduled_for_date)
);

CREATE INDEX IF NOT EXISTS idx_reminder_deliveries_sent_at
  ON public.reminder_deliveries (sent_at);

-- ============================================================================
-- 2. updated_at Trigger
-- ============================================================================

CREATE OR REPLACE FUNCTION public.touch_push_subscription_updated_at()
RETURNS trigger
LANGUAGE plpgsql
SET search_path = public AS $$
BEGIN
  NEW.updated_at := now();
  RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_push_subscriptions_updated_at ON public.push_subscriptions;
CREATE TRIGGER trg_push_subscriptions_updated_at
BEFORE UPDATE ON public.push_subscriptions
FOR EACH ROW EXECUTE FUNCTION public.touch_push_subscription_updated_at();

-- ============================================================================
-- 3. Row-Level Security & Least-Privilege Grants
-- ============================================================================

ALTER TABLE public.push_subscriptions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.reminder_deliveries ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS push_subscriptions_owner_all ON public.push_subscriptions;
CREATE POLICY push_subscriptions_owner_all ON public.push_subscriptions
  FOR ALL TO authenticated
  USING (
    user_id = (select auth.uid())
    AND public.is_household_member(household_id)
  )
  WITH CHECK (
    user_id = (select auth.uid())
    AND public.is_household_member(household_id)
  );

REVOKE ALL ON public.push_subscriptions FROM PUBLIC, anon;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.push_subscriptions TO authenticated;
GRANT SELECT, UPDATE, DELETE ON public.push_subscriptions TO service_role;

REVOKE ALL ON public.reminder_deliveries FROM PUBLIC, anon, authenticated;
GRANT SELECT, INSERT, DELETE ON public.reminder_deliveries TO service_role;

-- ============================================================================
-- 4. Due Start-Time Reminder Scheduling Functions (Server-Only)
-- ============================================================================

CREATE OR REPLACE FUNCTION public.routine_effective_planned_minutes(p_segments jsonb)
RETURNS int
LANGUAGE sql
IMMUTABLE
SET search_path = public AS $$
  SELECT GREATEST(
    CEIL(
      COALESCE((
        SELECT SUM(
          CASE
            WHEN COALESCE((seg->>'flexible')::boolean, false)
              AND COALESCE((seg->>'flexUnitCount')::int, 1) > 1
              AND COALESCE((seg->>'flexUnitSeconds')::int, 0) >= 30
            THEN LEAST(GREATEST((seg->>'flexUnitCount')::int * (seg->>'flexUnitSeconds')::int, 30), 7200)
            ELSE LEAST(GREATEST(COALESCE((seg->>'durationSeconds')::int, 30), 30), 7200)
          END
        )
        FROM jsonb_array_elements(COALESCE(p_segments, '[]'::jsonb)) AS seg
      ), 30) / 60.0
    )::int,
    1
  );
$$;

CREATE OR REPLACE FUNCTION public.get_due_start_reminders(
  p_now timestamptz DEFAULT now()
)
RETURNS TABLE (
  subscription_id        uuid,
  user_id                uuid,
  household_id           text,
  device_id              text,
  endpoint               text,
  p256dh                 text,
  auth                   text,
  timezone               text,
  routine_id             text,
  routine_title          text,
  target_hour            int,
  target_minute          int,
  planned_minutes        int,
  effective_lead_minutes int,
  scheduled_for_date     date,
  recommended_start_at   timestamptz,
  scheduled_fire_at      timestamptz
)
LANGUAGE sql
STABLE
SET search_path = public AS $$
  WITH active_subs AS (
    SELECT
      s.id AS subscription_id,
      s.user_id,
      s.household_id,
      s.device_id,
      s.endpoint,
      s.p256dh,
      s.auth,
      CASE
        WHEN EXISTS (SELECT 1 FROM pg_timezone_names tz WHERE tz.name = s.timezone)
        THEN s.timezone
        ELSE 'UTC'
      END AS resolved_tz,
      s.default_reminder_lead_minutes
    FROM public.push_subscriptions s
    WHERE s.start_reminders_enabled = true
  ),
  candidates AS (
    SELECT
      sub.subscription_id,
      sub.user_id,
      sub.household_id,
      sub.device_id,
      sub.endpoint,
      sub.p256dh,
      sub.auth,
      sub.resolved_tz AS timezone,
      r.id AS routine_id,
      r.title AS routine_title,
      r.target_hour,
      r.target_minute,
      public.routine_effective_planned_minutes(r.segments) AS planned_minutes,
      CASE
        WHEN r.start_reminder_minutes_before >= 0 THEN r.start_reminder_minutes_before
        ELSE sub.default_reminder_lead_minutes
      END AS effective_lead_minutes,
      cand_date::date AS scheduled_for_date,
      r.target_days
    FROM active_subs sub
    JOIN public.routines r
      ON r.household_id = sub.household_id
     AND r.target_time_enabled = true
     AND r.start_reminder_enabled = true
     AND r.one_time = false
    CROSS JOIN LATERAL (
      SELECT ((p_now AT TIME ZONE sub.resolved_tz)::date + offs) AS cand_date
      FROM (VALUES (0), (1)) AS day_offsets(offs)
    ) d
  ),
  computed AS (
    SELECT
      c.subscription_id,
      c.user_id,
      c.household_id,
      c.device_id,
      c.endpoint,
      c.p256dh,
      c.auth,
      c.timezone,
      c.routine_id,
      c.routine_title,
      c.target_hour,
      c.target_minute,
      c.planned_minutes,
      c.effective_lead_minutes,
      c.scheduled_for_date,
      (
        (c.scheduled_for_date + make_time(c.target_hour, c.target_minute, 0))
        AT TIME ZONE c.timezone
      ) - make_interval(mins => c.planned_minutes) AS recommended_start_at,
      (
        (c.scheduled_for_date + make_time(c.target_hour, c.target_minute, 0))
        AT TIME ZONE c.timezone
      ) - make_interval(mins => c.planned_minutes + c.effective_lead_minutes) AS scheduled_fire_at
    FROM candidates c
    WHERE cardinality(c.target_days) = 0
       OR EXTRACT(ISODOW FROM c.scheduled_for_date)::int = ANY(c.target_days)
  )
  SELECT
    comp.subscription_id,
    comp.user_id,
    comp.household_id,
    comp.device_id,
    comp.endpoint,
    comp.p256dh,
    comp.auth,
    comp.timezone,
    comp.routine_id,
    comp.routine_title,
    comp.target_hour,
    comp.target_minute,
    comp.planned_minutes,
    comp.effective_lead_minutes,
    comp.scheduled_for_date,
    comp.recommended_start_at,
    comp.scheduled_fire_at
  FROM computed comp
  WHERE comp.scheduled_fire_at <= p_now
    AND comp.scheduled_fire_at > p_now - interval '5 minutes'
    AND NOT EXISTS (
      SELECT 1
      FROM public.active_sessions a
      WHERE a.household_id = comp.household_id
        AND a.status IN ('running', 'paused')
        AND a.routine_snapshot->>'id' = comp.routine_id
    )
    AND NOT EXISTS (
      SELECT 1
      FROM public.reminder_deliveries d
      WHERE d.subscription_id = comp.subscription_id
        AND d.routine_id = comp.routine_id
        AND d.scheduled_for_date = comp.scheduled_for_date
    );
$$;

CREATE OR REPLACE FUNCTION public.prune_old_reminder_deliveries(
  p_older_than interval DEFAULT interval '7 days'
)
RETURNS int
LANGUAGE plpgsql
SET search_path = public AS $$
DECLARE
  v_deleted int;
BEGIN
  DELETE FROM public.reminder_deliveries
  WHERE sent_at < now() - p_older_than;
  GET DIAGNOSTICS v_deleted = ROW_COUNT;
  RETURN v_deleted;
END $$;

REVOKE ALL ON FUNCTION public.touch_push_subscription_updated_at() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.routine_effective_planned_minutes(jsonb) FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.get_due_start_reminders(timestamptz) FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.prune_old_reminder_deliveries(interval) FROM PUBLIC, anon, authenticated;

GRANT EXECUTE ON FUNCTION public.routine_effective_planned_minutes(jsonb) TO service_role;
GRANT EXECUTE ON FUNCTION public.get_due_start_reminders(timestamptz) TO service_role;
GRANT EXECUTE ON FUNCTION public.prune_old_reminder_deliveries(interval) TO service_role;
