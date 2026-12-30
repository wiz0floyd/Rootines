-- Rootines — Running routine notifications (Web Push)
-- 1. Two per-device opt-ins on public.push_subscriptions (off by default). "Follow Other Devices" in
--    the app is the existing routine_start_alerts_enabled column.
-- 2. public.active_run_devices: which devices have changed the current run of each child
-- 3. public.running_routine_updates: one pending update per device and child; the newest state wins
-- 4. public.step_overtime_alerts: one alert per device, run, and step
-- 5. Trigger on public.active_sessions, and claim functions for dispatch-reminders (service_role only)
-- 6. claim_routine_start_alerts() also returns queued_at, so a late alert never hides a newer step

ALTER TABLE public.push_subscriptions
  ADD COLUMN IF NOT EXISTS show_current_step_enabled boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS step_overtime_enabled boolean NOT NULL DEFAULT false;

CREATE TABLE IF NOT EXISTS public.active_run_devices (
  household_id text NOT NULL REFERENCES public.households(id) ON DELETE CASCADE,
  child_id     text NOT NULL,
  device_id    text NOT NULL,
  run_id       text NOT NULL,
  PRIMARY KEY (household_id, child_id, device_id)
);

CREATE TABLE IF NOT EXISTS public.running_routine_updates (
  subscription_id          uuid NOT NULL REFERENCES public.push_subscriptions(id) ON DELETE CASCADE,
  child_id                 text NOT NULL,
  kind                     text NOT NULL CHECK (kind IN ('step', 'finished', 'ended')),
  child_name               text NOT NULL,
  routine_title            text NOT NULL,
  step_title               text NOT NULL,
  step_number              int NOT NULL,
  step_count               int NOT NULL,
  status                   text NOT NULL,
  segment_end_epoch_millis bigint NOT NULL,
  seq                      bigint NOT NULL,
  attempts                 int NOT NULL DEFAULT 0 CHECK (attempts >= 0),
  claimed_at               timestamptz,
  created_at               timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (subscription_id, child_id)
);

CREATE TABLE IF NOT EXISTS public.step_overtime_alerts (
  subscription_id uuid NOT NULL REFERENCES public.push_subscriptions(id) ON DELETE CASCADE,
  run_id          text NOT NULL,
  segment_id      text NOT NULL,
  household_id    text NOT NULL,
  child_id        text NOT NULL,
  attempts        int NOT NULL DEFAULT 0 CHECK (attempts >= 0),
  claimed_at      timestamptz,
  created_at      timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (subscription_id, run_id, segment_id)
);

CREATE INDEX IF NOT EXISTS idx_step_overtime_alerts_created_at
  ON public.step_overtime_alerts (created_at);

ALTER TABLE public.active_run_devices ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.running_routine_updates ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.step_overtime_alerts ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON public.active_run_devices, public.running_routine_updates, public.step_overtime_alerts
  FROM PUBLIC, anon, authenticated;
GRANT SELECT ON public.active_run_devices TO service_role;
GRANT SELECT, UPDATE, DELETE ON public.running_routine_updates TO service_role;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.step_overtime_alerts TO service_role;

-- Current step as the timer screen shows it: "Step <completed + 1> of <steps not skipped>"
CREATE OR REPLACE FUNCTION public.describe_active_step(p_session public.active_sessions)
RETURNS TABLE (segment_id text, routine_title text, step_title text, step_number int, step_count int)
LANGUAGE sql
STABLE
SET search_path = '' AS $$
  WITH segs AS (
    SELECT CASE WHEN jsonb_typeof(p_session.routine_snapshot->'segments') = 'array'
      THEN p_session.routine_snapshot->'segments' ELSE '[]'::jsonb END AS list
  ),
  counts AS (
    SELECT
      count(*) FILTER (WHERE NOT (coalesce(s->>'segmentId', '') = ANY (p_session.skipped_segment_ids)))::int AS total,
      count(*) FILTER (WHERE coalesce(s->>'segmentId', '') = ANY (p_session.completed_segment_ids))::int AS done
    FROM segs, jsonb_array_elements(segs.list) AS s
  )
  SELECT
    coalesce(nullif(segs.list->p_session.current_segment_index->>'segmentId', ''),
             'step_' || p_session.current_segment_index),
    left(coalesce(nullif(trim(p_session.routine_snapshot->>'title'), ''), 'a routine'), 60),
    left(coalesce(nullif(trim(segs.list->p_session.current_segment_index->>'title'), ''), 'Current step'), 60),
    least(counts.done + 1, greatest(counts.total, 1)),
    greatest(counts.total, 1)
  FROM segs, counts
$$;

-- SECURITY DEFINER: the caller cannot see other devices' subscriptions (RLS) or the Vault.
-- Any failure is downgraded to a warning so the timer always saves.
CREATE OR REPLACE FUNCTION public.queue_running_routine_updates()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = '' AS $$
DECLARE
  v_uid      uuid := auth.uid();
  v_row      public.active_sessions;
  v_step     record;
  v_old_step record;
  v_kind     text := 'step';
  v_is_start boolean := false;
  v_queued   int;
BEGIN
  IF v_uid IS NULL THEN
    RETURN NULL;
  END IF;

  BEGIN
    IF TG_OP = 'DELETE' THEN
      v_row := OLD;
      IF OLD.status = 'finished'
         OR NOT EXISTS (SELECT 1 FROM public.households h WHERE h.id = OLD.household_id) THEN
        RETURN NULL;
      END IF;
      v_kind := 'ended';
    ELSE
      v_row := NEW;
      INSERT INTO public.active_run_devices (household_id, child_id, device_id, run_id)
      VALUES (NEW.household_id, NEW.child_id, NEW.updated_by_device_id, NEW.run_id)
      ON CONFLICT (household_id, child_id, device_id) DO UPDATE SET run_id = EXCLUDED.run_id;

      v_is_start := TG_OP = 'INSERT';
      IF TG_OP = 'UPDATE' THEN
        v_is_start := NEW.run_id <> OLD.run_id;
      END IF;
      IF NEW.status = 'finished' THEN
        -- A run first seen already finished was never followed
        IF v_is_start THEN RETURN NULL; END IF;
        v_kind := 'finished';
      END IF;
    END IF;

    SELECT * INTO v_step FROM public.describe_active_step(v_row);

    IF TG_OP = 'UPDATE' AND NOT v_is_start AND NEW.status = OLD.status THEN
      SELECT * INTO v_old_step FROM public.describe_active_step(OLD);
      IF NEW.status = 'finished' OR (
        v_step IS NOT DISTINCT FROM v_old_step
        AND (NEW.status <> 'running' OR NEW.segment_end_epoch_millis = OLD.segment_end_epoch_millis)
      ) THEN
        RETURN NULL;
      END IF;
    END IF;

    INSERT INTO public.running_routine_updates AS u (
      subscription_id, child_id, kind, child_name, routine_title, step_title, step_number,
      step_count, status, segment_end_epoch_millis, seq
    )
    SELECT s.id, v_row.child_id, v_kind, v_row.child_name, v_step.routine_title, v_step.step_title,
           v_step.step_number, v_step.step_count, v_row.status, v_row.segment_end_epoch_millis,
           (extract(epoch FROM clock_timestamp()) * 1000)::bigint
    FROM public.push_subscriptions s
    WHERE s.household_id = v_row.household_id
      AND (
        -- Follow Other Devices. Another member's start is announced by routine_start_alerts instead.
        (s.routine_start_alerts_enabled AND NOT (v_is_start AND s.user_id <> v_uid))
        -- Show Current Step keeps up on devices that already took part in this run
        OR (s.show_current_step_enabled AND NOT v_is_start AND EXISTS (
          SELECT 1 FROM public.active_run_devices d
          WHERE d.household_id = v_row.household_id AND d.child_id = v_row.child_id
            AND d.device_id = s.device_id AND d.run_id = v_row.run_id
        ))
      )
      -- A delete does not say which device made it. Browsers hide the update while the app is open;
      -- Apple devices must show every push, so there the last device to change the run is left out.
      AND (s.device_id <> v_row.updated_by_device_id
           OR (TG_OP = 'DELETE' AND s.endpoint NOT LIKE 'https://web.push.apple.com/%'))
      -- Apple devices may stack notifications instead of replacing them: only the start and the end
      AND (v_kind <> 'step' OR v_is_start OR s.endpoint NOT LIKE 'https://web.push.apple.com/%')
    ON CONFLICT (subscription_id, child_id) DO UPDATE SET
      kind = EXCLUDED.kind,
      child_name = EXCLUDED.child_name,
      routine_title = EXCLUDED.routine_title,
      step_title = EXCLUDED.step_title,
      step_number = EXCLUDED.step_number,
      step_count = EXCLUDED.step_count,
      status = EXCLUDED.status,
      segment_end_epoch_millis = EXCLUDED.segment_end_epoch_millis,
      seq = greatest(EXCLUDED.seq, u.seq + 1),
      attempts = 0,
      claimed_at = NULL,
      created_at = clock_timestamp();
    GET DIAGNOSTICS v_queued = ROW_COUNT;

    -- Same mode as start alerts, so an older dispatch-reminders never runs the reminder pass twice.
    -- The every-minute job retries anything missed.
    IF v_queued > 0 AND to_regnamespace('net') IS NOT NULL THEN
      EXECUTE $net$
        SELECT net.http_post(
          url := (SELECT decrypted_secret FROM vault.decrypted_secrets WHERE name = 'project_url')
                 || '/functions/v1/dispatch-reminders',
          headers := jsonb_build_object(
            'Content-Type', 'application/json',
            'apikey', (SELECT decrypted_secret FROM vault.decrypted_secrets WHERE name = 'secret_key')
          ),
          body := jsonb_build_object('mode', 'routine-start-alerts')
        )
      $net$;
    END IF;
  EXCEPTION WHEN OTHERS THEN
    RAISE WARNING 'Running routine update skipped: %', SQLERRM;
  END;
  RETURN NULL;
END $$;

DROP TRIGGER IF EXISTS trg_active_sessions_running_updates ON public.active_sessions;
CREATE TRIGGER trg_active_sessions_running_updates
AFTER INSERT OR UPDATE OR DELETE ON public.active_sessions
FOR EACH ROW EXECUTE FUNCTION public.queue_running_routine_updates();

CREATE OR REPLACE FUNCTION public.claim_running_routine_updates()
RETURNS TABLE (
  subscription_id          uuid,
  endpoint                 text,
  p256dh                   text,
  auth                     text,
  timezone                 text,
  child_id                 text,
  kind                     text,
  child_name               text,
  routine_title            text,
  step_title               text,
  step_number              int,
  step_count               int,
  status                   text,
  segment_end_epoch_millis bigint,
  seq                      bigint
)
LANGUAGE plpgsql
SET search_path = public AS $$
#variable_conflict use_column
BEGIN
  DELETE FROM public.running_routine_updates u WHERE u.created_at < now() - interval '1 day';

  RETURN QUERY
  WITH due AS (
    SELECT u.subscription_id, u.child_id
    FROM public.running_routine_updates u
    WHERE u.claimed_at IS NULL
      AND u.attempts < 3
      AND u.created_at > now() - interval '5 minutes'
    ORDER BY u.created_at
    LIMIT 100
    FOR UPDATE SKIP LOCKED
  ),
  claimed AS (
    UPDATE public.running_routine_updates u
    SET claimed_at = now(), attempts = u.attempts + 1
    FROM due
    WHERE u.subscription_id = due.subscription_id AND u.child_id = due.child_id
    RETURNING u.*
  )
  SELECT c.subscription_id, s.endpoint, s.p256dh, s.auth, s.timezone, c.child_id, c.kind,
         c.child_name, c.routine_title, c.step_title, c.step_number, c.step_count, c.status,
         c.segment_end_epoch_millis, c.seq
  FROM claimed c
  JOIN public.push_subscriptions s ON s.id = c.subscription_id;
END $$;

CREATE OR REPLACE FUNCTION public.claim_step_overtime_alerts()
RETURNS TABLE (
  subscription_id uuid,
  run_id          text,
  segment_id      text,
  endpoint        text,
  p256dh          text,
  auth            text,
  child_id        text,
  child_name      text,
  routine_title   text,
  step_title      text,
  step_number     int,
  step_count      int,
  seq             bigint
)
LANGUAGE plpgsql
SET search_path = public AS $$
#variable_conflict use_column
DECLARE
  v_now bigint := (extract(epoch FROM clock_timestamp()) * 1000)::bigint;
BEGIN
  DELETE FROM public.step_overtime_alerts a WHERE a.created_at < now() - interval '7 days';

  INSERT INTO public.step_overtime_alerts (subscription_id, run_id, segment_id, household_id, child_id)
  SELECT s.id, act.run_id, step.segment_id, act.household_id, act.child_id
  FROM public.active_sessions act
  CROSS JOIN LATERAL public.describe_active_step(act) step
  JOIN public.push_subscriptions s
    ON s.household_id = act.household_id AND s.step_overtime_enabled
  WHERE act.status = 'running'
    AND act.segment_end_epoch_millis BETWEEN v_now - 300000 AND v_now
    AND (s.routine_start_alerts_enabled OR EXISTS (
      SELECT 1 FROM public.active_run_devices d
      WHERE d.household_id = act.household_id AND d.child_id = act.child_id
        AND d.device_id = s.device_id AND d.run_id = act.run_id
    ))
  ON CONFLICT DO NOTHING;

  RETURN QUERY
  WITH due AS (
    SELECT a.subscription_id, a.run_id, a.segment_id
    FROM public.step_overtime_alerts a
    WHERE a.claimed_at IS NULL
      AND a.attempts < 3
      AND a.created_at > now() - interval '5 minutes'
    ORDER BY a.created_at
    LIMIT 100
    FOR UPDATE SKIP LOCKED
  ),
  claimed AS (
    UPDATE public.step_overtime_alerts a
    SET claimed_at = now(), attempts = a.attempts + 1
    FROM due
    WHERE a.subscription_id = due.subscription_id AND a.run_id = due.run_id AND a.segment_id = due.segment_id
    RETURNING a.*
  )
  SELECT c.subscription_id, c.run_id, c.segment_id, s.endpoint, s.p256dh, s.auth, act.child_id,
         act.child_name, step.routine_title, step.step_title, step.step_number, step.step_count, v_now
  FROM claimed c
  JOIN public.push_subscriptions s ON s.id = c.subscription_id AND s.step_overtime_enabled
  JOIN public.active_sessions act
    ON act.household_id = c.household_id AND act.child_id = c.child_id AND act.run_id = c.run_id
   AND act.status = 'running' AND act.segment_end_epoch_millis <= v_now
  -- The step may have changed since a failed first attempt
  JOIN LATERAL public.describe_active_step(act) step ON step.segment_id = c.segment_id;
END $$;

-- Unchanged except for the added queued_at column
DROP FUNCTION IF EXISTS public.claim_routine_start_alerts();
CREATE FUNCTION public.claim_routine_start_alerts()
RETURNS TABLE (
  subscription_id    uuid,
  run_id             text,
  endpoint           text,
  p256dh             text,
  auth               text,
  timezone           text,
  child_id           text,
  child_name         text,
  routine_title      text,
  started_by_name    text,
  step_count         int,
  expected_finish_at timestamptz,
  queued_at          timestamptz
)
LANGUAGE plpgsql
SET search_path = public AS $$
#variable_conflict use_column
BEGIN
  DELETE FROM public.routine_start_alerts a WHERE a.created_at < now() - interval '7 days';

  RETURN QUERY
  WITH due AS (
    SELECT a.subscription_id, a.run_id
    FROM public.routine_start_alerts a
    WHERE a.claimed_at IS NULL
      AND a.attempts < 3
      AND a.created_at > now() - interval '5 minutes'
    ORDER BY a.created_at
    LIMIT 100
    FOR UPDATE SKIP LOCKED
  ),
  claimed AS (
    UPDATE public.routine_start_alerts a
    SET claimed_at = now(), attempts = a.attempts + 1
    FROM due
    WHERE a.subscription_id = due.subscription_id AND a.run_id = due.run_id
    RETURNING a.subscription_id, a.run_id, a.household_id, a.child_id, a.created_at
  )
  SELECT
    c.subscription_id,
    c.run_id,
    s.endpoint,
    s.p256dh,
    s.auth,
    s.timezone,
    act.child_id,
    act.child_name,
    left(COALESCE(NULLIF(trim(act.routine_snapshot->>'title'), ''), 'a routine'), 60),
    act.updated_by_name,
    CASE WHEN jsonb_typeof(act.routine_snapshot->'segments') = 'array'
      THEN jsonb_array_length(act.routine_snapshot->'segments') ELSE 0 END,
    to_timestamp(act.routine_start_epoch_millis / 1000.0)
      + make_interval(mins => public.routine_effective_planned_minutes(act.routine_snapshot->'segments')),
    c.created_at
  FROM claimed c
  JOIN public.push_subscriptions s
    ON s.id = c.subscription_id AND s.routine_start_alerts_enabled
  JOIN public.active_sessions act
    ON act.household_id = c.household_id
   AND act.child_id = c.child_id
   AND act.run_id = c.run_id
   AND act.status <> 'finished';
END $$;

REVOKE ALL ON FUNCTION public.describe_active_step(public.active_sessions) FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.queue_running_routine_updates() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.claim_running_routine_updates() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.claim_step_overtime_alerts() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.claim_routine_start_alerts() FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.describe_active_step(public.active_sessions) TO service_role;
GRANT EXECUTE ON FUNCTION public.claim_running_routine_updates() TO service_role;
GRANT EXECUTE ON FUNCTION public.claim_step_overtime_alerts() TO service_role;
GRANT EXECUTE ON FUNCTION public.claim_routine_start_alerts() TO service_role;
