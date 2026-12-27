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
