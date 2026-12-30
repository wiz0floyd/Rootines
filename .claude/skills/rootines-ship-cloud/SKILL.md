---
name: rootines-ship-cloud
description: >-
  Use before merging a Rootines change that adds a Supabase migration or changes
  an Edge Function, or when asked to apply a migration or deploy functions to
  Cloud. Covers backup, apply, compare, deploy, verify, and merge.
---

# Ship a Rootines Cloud change

`AGENTS.md` section 6 holds the project ref and deploy rules. Writes to Cloud need the user's explicit go-ahead in this session.

## 1. Check
1. Run the database tests (`rootines-local-verify`).
2. List Cloud migrations (Supabase MCP `list_migrations`) and compare them to `supabase/migrations/` **by name**.
3. Tell the user what will change and how to roll it back, then wait for approval.

## 2. Back up and count
1. Select the rows the migration can touch and save them as JSON **outside the repository**.
2. For anything near stars, record the counters:
   ```sql
   SELECT 'child' AS kind, id, on_time_completions, total_completions, NULL::jsonb AS per_child
     FROM public.children
   UNION ALL
   SELECT 'routine', id, on_time_completions, total_completions, child_total_counts
     FROM public.routines
   ORDER BY kind, id;
   ```

## 3. Apply and compare
1. Apply with Supabase MCP `apply_migration`, named after the repo file.
2. Run the same count query and confirm the only differences are intended ones.
3. Run `get_advisors` and report new findings.

## 4. Edge Functions (only if changed)
1. Deploy with Supabase MCP `deploy_edge_function`, including `_shared/reminderPayload.ts` and `_shared/webPush.ts`:
   - `dispatch-reminders`: `verify_jwt` false
   - `send-test-reminder`: `verify_jwt` true
2. After a few minutes, check that the newest rows of `net._http_response` from the every-minute cron are status 200.

## 5. Merge and watch
1. Merge the pull request.
2. Watch the `pwa-ci.yml` run on `main` until the Pages deploy passes.
3. Put what was applied, the count comparison, and open checks in the pull request.
