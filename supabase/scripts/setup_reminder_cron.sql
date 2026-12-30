-- One-time Supabase Cloud setup for v1.1 Server-Side Start-Time Reminders
-- Run in the Supabase Dashboard SQL Editor after deploying `dispatch-reminders`
-- and setting VAPID_PUBLIC_KEY, VAPID_PRIVATE_KEY, and VAPID_SUBJECT Edge Function secrets.
--
-- Never commit real secret keys into git! Replace the placeholder below before running.

-- 1. Enable required extensions
CREATE EXTENSION IF NOT EXISTS pg_cron;
CREATE EXTENSION IF NOT EXISTS pg_net WITH SCHEMA extensions;

-- 2. Store project URL and secret key in Supabase Vault
SELECT vault.create_secret('https://mcsxeoslouxcrhlksogt.supabase.co', 'project_url');
SELECT vault.create_secret('REPLACE_WITH_SUPABASE_SECRET_KEY', 'secret_key');

-- 3. Schedule dispatch-reminders every minute
SELECT cron.schedule(
  'rootines-dispatch-start-reminders',
  '* * * * *',
  $$
  SELECT net.http_post(
    url := (SELECT decrypted_secret FROM vault.decrypted_secrets WHERE name = 'project_url')
           || '/functions/v1/dispatch-reminders',
    headers := jsonb_build_object(
      'Content-Type', 'application/json',
      'apikey', (SELECT decrypted_secret FROM vault.decrypted_secrets WHERE name = 'secret_key')
    ),
    body := jsonb_build_object('scheduledAt', now())
  ) AS request_id;
  $$
);

-- 4. Check every 2 seconds for steps that just ended, and trim that check's run log hourly.
--    Migration 20261230000003 schedules both when pg_cron already exists; this covers a new project.
--    The check runs inside Postgres, so only an actual alert counts as an Edge Function invocation.
SELECT cron.schedule('rootines-step-overtime', '2 seconds',
  'SELECT public.queue_step_overtime_alerts(true)');
SELECT cron.schedule('rootines-trim-overtime-run-log', '17 * * * *', $$
  DELETE FROM cron.job_run_details d USING cron.job j
  WHERE d.jobid = j.jobid AND j.jobname = 'rootines-step-overtime'
    AND d.end_time < now() - interval '1 hour'
$$);
