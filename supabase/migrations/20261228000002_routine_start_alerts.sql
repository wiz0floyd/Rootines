-- Rootines — Alerts when a family member starts a routine (Web Push)
-- 1. Per-device opt-in on public.push_subscriptions (off by default)
-- 2. Server-only queue public.routine_start_alerts (one row per device per run)
-- 3. Trigger on public.active_sessions that queues alerts for other members and wakes dispatch-reminders
-- 4. claim_routine_start_alerts() for the Edge Function (service_role only)

ALTER TABLE public.push_subscriptions
  ADD COLUMN IF NOT EXISTS routine_start_alerts_enabled boolean NOT NULL DEFAULT false;

CREATE TABLE IF NOT EXISTS public.routine_start_alerts (
  subscription_id uuid NOT NULL REFERENCES public.push_subscriptions(id) ON DELETE CASCADE,
  run_id          text NOT NULL CHECK (char_length(run_id) BETWEEN 1 AND 64),
  household_id    text NOT NULL,
  child_id        text NOT NULL,
  attempts        int NOT NULL DEFAULT 0 CHECK (attempts >= 0),
  claimed_at      timestamptz,
  created_at      timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (subscription_id, run_id)
);

CREATE INDEX IF NOT EXISTS idx_routine_start_alerts_created_at
  ON public.routine_start_alerts (created_at);

ALTER TABLE public.routine_start_alerts ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON public.routine_start_alerts FROM PUBLIC, anon, authenticated;
GRANT SELECT, UPDATE, DELETE ON public.routine_start_alerts TO service_role;

-- SECURITY DEFINER: the caller cannot see other members' subscriptions (RLS) or the Vault.
-- Any failure is downgraded to a warning so a routine always starts.
CREATE OR REPLACE FUNCTION public.queue_routine_start_alerts()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = '' AS $$
DECLARE
  v_uid    uuid := auth.uid();
  v_queued int;
BEGIN
  IF v_uid IS NULL OR NEW.status <> 'running' THEN
    RETURN NULL;
  END IF;
  IF TG_OP = 'UPDATE' THEN
    IF NEW.run_id = OLD.run_id THEN
      RETURN NULL;
    END IF;
  END IF;
  -- clock_timestamp(), not now(): now() is frozen at transaction start
  IF NEW.routine_start_epoch_millis < extract(epoch FROM clock_timestamp()) * 1000 - 300000 THEN
    RETURN NULL;
  END IF;

  BEGIN
    INSERT INTO public.routine_start_alerts (subscription_id, run_id, household_id, child_id)
    SELECT s.id, NEW.run_id, NEW.household_id, NEW.child_id
    FROM public.push_subscriptions s
    WHERE s.household_id = NEW.household_id
      AND s.routine_start_alerts_enabled
      AND s.user_id <> v_uid
      AND s.device_id <> NEW.updated_by_device_id
    ON CONFLICT DO NOTHING;
    GET DIAGNOSTICS v_queued = ROW_COUNT;

    -- Send now; the every-minute dispatch-reminders job retries anything missed.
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
    RAISE WARNING 'Routine start alert skipped: %', SQLERRM;
  END;
  RETURN NULL;
END $$;

DROP TRIGGER IF EXISTS trg_active_sessions_start_alerts ON public.active_sessions;
CREATE TRIGGER trg_active_sessions_start_alerts
AFTER INSERT OR UPDATE ON public.active_sessions
FOR EACH ROW EXECUTE FUNCTION public.queue_routine_start_alerts();

-- Claims pending alerts so concurrent dispatches never send the same one twice.
CREATE OR REPLACE FUNCTION public.claim_routine_start_alerts()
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
  expected_finish_at timestamptz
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
    RETURNING a.subscription_id, a.run_id, a.household_id, a.child_id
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
      + make_interval(mins => public.routine_effective_planned_minutes(act.routine_snapshot->'segments'))
  FROM claimed c
  JOIN public.push_subscriptions s
    ON s.id = c.subscription_id AND s.routine_start_alerts_enabled
  JOIN public.active_sessions act
    ON act.household_id = c.household_id
   AND act.child_id = c.child_id
   AND act.run_id = c.run_id
   AND act.status <> 'finished';
END $$;

REVOKE ALL ON FUNCTION public.queue_routine_start_alerts() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.claim_routine_start_alerts() FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.claim_routine_start_alerts() TO service_role;
