-- Rootines — Send step overtime alerts within seconds instead of up to a minute
-- 1. queue_step_overtime_alerts(): queues steps that just ended and, when asked, wakes dispatch-reminders
-- 2. claim_step_overtime_alerts() uses it, so the every-minute job still catches anything missed
-- 3. pg_cron runs the check every 2 seconds. It is one small query; HTTP is used only when a step ended

CREATE OR REPLACE FUNCTION public.queue_step_overtime_alerts(p_wake_sender boolean DEFAULT false)
RETURNS int
LANGUAGE plpgsql
SET search_path = '' AS $$
DECLARE
  v_now    bigint := (extract(epoch FROM clock_timestamp()) * 1000)::bigint;
  v_queued int;
BEGIN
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
  GET DIAGNOSTICS v_queued = ROW_COUNT;

  -- Same mode as the active_sessions triggers: it never runs the start-time reminder pass
  IF p_wake_sender AND v_queued > 0 AND to_regnamespace('net') IS NOT NULL THEN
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
  RETURN v_queued;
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
  v_now bigint;
BEGIN
  DELETE FROM public.step_overtime_alerts a WHERE a.created_at < now() - interval '7 days';
  PERFORM public.queue_step_overtime_alerts(false);
  v_now := (extract(epoch FROM clock_timestamp()) * 1000)::bigint;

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
  -- The step may have changed since it was queued
  JOIN LATERAL public.describe_active_step(act) step ON step.segment_id = c.segment_id;
END $$;

REVOKE ALL ON FUNCTION public.queue_step_overtime_alerts(boolean) FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.claim_step_overtime_alerts() FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.queue_step_overtime_alerts(boolean) TO service_role;
GRANT EXECUTE ON FUNCTION public.claim_step_overtime_alerts() TO service_role;

-- pg_cron exists on Cloud but not in the plain Postgres used by the tests.
-- The second job keeps pg_cron's own run log small: 43,200 checks a day would otherwise pile up.
DO $$
BEGIN
  IF to_regnamespace('cron') IS NOT NULL THEN
    PERFORM cron.schedule('rootines-step-overtime', '2 seconds',
      'SELECT public.queue_step_overtime_alerts(true)');
    PERFORM cron.schedule('rootines-trim-overtime-run-log', '17 * * * *', $job$
      DELETE FROM cron.job_run_details d USING cron.job j
      WHERE d.jobid = j.jobid AND j.jobname = 'rootines-step-overtime'
        AND d.end_time < now() - interval '1 hour'
    $job$);
  END IF;
END $$;
