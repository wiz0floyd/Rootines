#!/usr/bin/env bash
# Two sessions record overlapping runs at once. Exactly one may count.
# Sourced by scripts/run-db-tests.sh, which defines db_psql (reads SQL on stdin).

LEDGER_USER="bbbbbbbb-0000-0000-0000-000000000001"
AS_USER="SET ROLE authenticated; SELECT set_config('request.jwt.claim.sub', '$LEDGER_USER', false);"

db_psql <<SQL
$AS_USER
SELECT public.create_household('hh_race', 'Race', 'RAC234', 'Mom');
INSERT INTO public.children (id, household_id, name) VALUES ('kid_r', 'hh_race', 'Rae');
SQL

# First session holds its transaction open so the second must wait. Either the
# household lock or the child row lock is enough here; the test fails only
# without both.
db_psql <<SQL &
$AS_USER
BEGIN;
SELECT public.record_run('hh_race', 'race_a', 'kid_r', 'rt_r', true, now() - interval '20 min', now() - interval '10 min', true);
SELECT pg_sleep(3);
COMMIT;
SQL
first_pid=$!

sleep 1
db_psql <<SQL
$AS_USER
SELECT public.record_run('hh_race', 'race_b', 'kid_r', 'rt_r', true, now() - interval '18 min', now() - interval '8 min', true);
SQL
wait "$first_pid"

db_psql <<'SQL'
DO $$
BEGIN
  ASSERT (SELECT count(*) FROM public.star_ledger WHERE household_id = 'hh_race' AND state = 'counted') = 1,
    'exactly one of two simultaneous overlapping runs counts';
  ASSERT (SELECT count(*) FROM public.star_ledger WHERE household_id = 'hh_race' AND state = 'held') = 1,
    'the other is held';
  ASSERT (SELECT total_completions FROM public.children WHERE household_id = 'hh_race' AND id = 'kid_r') = 1,
    'child counted once';
  RAISE NOTICE 'LEDGER CONCURRENCY INVARIANT PASSED!';
END $$;
DELETE FROM public.households WHERE id = 'hh_race';
SQL
