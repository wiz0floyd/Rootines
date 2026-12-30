-- Rootines — Let a step alert again after it has had time left again
-- step_overtime_alerts keeps one row per device, run, and step so an alert is never repeated. That also
-- silenced a step that got more time, or that someone went back to, and then ran over again.
-- Saving a running step that has time left now clears its old alerts. Resuming a pause taken during
-- overtime leaves the end time in the past, so it does not repeat the alert.

CREATE OR REPLACE FUNCTION public.rearm_step_overtime_alerts()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = '' AS $$
BEGIN
  DELETE FROM public.step_overtime_alerts a
  USING public.describe_active_step(NEW) step
  WHERE a.household_id = NEW.household_id
    AND a.child_id = NEW.child_id
    AND a.run_id = NEW.run_id
    AND a.segment_id = step.segment_id;
  RETURN NULL;
EXCEPTION WHEN OTHERS THEN
  -- An alert problem must never stop the timer from saving
  RAISE WARNING 'Step overtime re-arm skipped: %', SQLERRM;
  RETURN NULL;
END $$;

DROP TRIGGER IF EXISTS trg_active_sessions_rearm_overtime ON public.active_sessions;
CREATE TRIGGER trg_active_sessions_rearm_overtime
AFTER INSERT OR UPDATE ON public.active_sessions
FOR EACH ROW
WHEN (NEW.status = 'running'
  AND NEW.segment_end_epoch_millis > extract(epoch FROM clock_timestamp()) * 1000)
EXECUTE FUNCTION public.rearm_step_overtime_alerts();

REVOKE ALL ON FUNCTION public.rearm_step_overtime_alerts() FROM PUBLIC, anon, authenticated;
