-- Phase 1 MVP PWA Sync Hardening Migration
-- 1. Allow a brand-new run_id with strictly higher watermark_epoch_millis to reset revision = 1
--    while keeping same-run revision regression strictly rejected.
-- 2. Enforce the unambiguous join_code alphabet (^[A-HJ-NP-Z2-9]{6}$) in regenerate_household_join_code.

-- ============================================================================
-- 1. Active Sessions watermark + new-run revision reset guard
-- ============================================================================

CREATE OR REPLACE FUNCTION public.enforce_active_session_watermark()
RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
  v_is_new_run boolean;
BEGIN
  IF NEW.watermark_epoch_millis < OLD.watermark_epoch_millis THEN
    RAISE EXCEPTION 'Live session watermark_epoch_millis cannot regress (% < %)', NEW.watermark_epoch_millis, OLD.watermark_epoch_millis;
  END IF;

  v_is_new_run := (
    NEW.status = 'running' AND
    NEW.run_id <> OLD.run_id AND
    NEW.watermark_epoch_millis > OLD.watermark_epoch_millis
  );

  IF OLD.status = 'finished' AND NOT v_is_new_run THEN
    RAISE EXCEPTION 'Cannot mutate a finished live session unless starting a new run_id with higher watermark';
  END IF;

  IF NOT v_is_new_run AND NEW.revision < OLD.revision THEN
    RAISE EXCEPTION 'Live session revision cannot regress (% < %)', NEW.revision, OLD.revision;
  END IF;

  NEW.updated_at := now();
  RETURN NEW;
END $$;

-- ============================================================================
-- 2. Unambiguous join code alphabet enforcement in regenerate_household_join_code
-- ============================================================================

CREATE OR REPLACE FUNCTION public.regenerate_household_join_code(
  p_household_id text,
  p_new_join_code text
) RETURNS text
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  v_uid  uuid := auth.uid();
  v_code text;
BEGIN
  IF v_uid IS NULL OR NOT public.is_household_member(p_household_id) THEN
    RAISE EXCEPTION 'Permission denied';
  END IF;

  v_code := upper(trim(p_new_join_code));
  IF v_code IS NULL OR v_code !~ '^[A-HJ-NP-Z2-9]{6}$' THEN
    RAISE EXCEPTION 'Join code must be 6 characters from A-H, J-N, P-Z, 2-9';
  END IF;

  UPDATE public.households
  SET join_code = v_code,
      updated_at = now()
  WHERE id = p_household_id;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Household not found: %', p_household_id;
  END IF;

  RETURN v_code;
END $$;
