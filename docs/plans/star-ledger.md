# Plan: server-side star ledger

Status: **Proposed, awaiting approval.** Reviewed twice by a data architect agent. Replaces the counter-increment design behind `docs/features/run-log.md`.

## Goal

Any phone can join or leave at any time and see the correct stars. Sending the same thing twice changes nothing. Two finishes that cannot both be true are shown to a parent.

## Why the first design is not enough

- Stars are stored totals that any phone may overwrite. A manual adjustment, "award star anyway" or a tree claim writes a new total with a higher revision, which erases runs counted meanwhile.
- Two offline finishes can merge (by maximum) into one.
- A finish has no ID, so it can be counted twice.
- If the finishing phone dies before sending, watching phones never record the run.

## Model

One server ledger, `star_ledger`, holds every star change. The existing counter columns remain and are recalculated by the server:

`counter = opening balance + counted ledger entries`

Opening balance is today's value, so no existing stars change.

| Entry kind | Created by | Effect on the child | Held when |
| :--- | :--- | :--- | :--- |
| `run` | Finishing or watching a run | +1 total, +1 on time if on time or excused | Overlaps a counted run of the same routine, or the same run has a different result |
| `adjust` | Parents Corner, reset | Difference from what the parent saw, stopping at zero | Never |
| `redeem` | Tree claim | Removes the stars the parent saw, adds the grove entry, advances the tree number | Never; a second claim of the same tree is discarded with a notice |
| `legacy` | First launch after update, or first sign-in | Signed difference and missing grove entries that existed only on one phone (child stars only, not routine counts) | Always |

Entry states: `counted`, `held`, `discarded`. Client writes to the ledger are explicitly revoked; members can read it.

### Server functions

`record_run`, `set_run_excused`, `adjust_stars`, `redeem_tree`, `resolve_entry`, `get_household_snapshot`.

Each write function: checks membership; locks the household row; returns the stored state if the entry ID already exists; inserts the entry; recalculates the child and routine. `set_run_excused` is the exception to "already exists": the latest value wins, so undo works.

`get_household_snapshot` returns household data, held entries and the status of the entry IDs the phone asks about, in one consistent read.

### Rules

- **Counter guards:** ledger functions bypass the existing monotonic triggers with a transaction-local flag. `progress_revision` rises whenever a change is not a plain increase (total rising at least as much as on time), so older merge code does not inflate totals.
- **No hidden debt:** if a recalculation would go below zero, the opening balance is raised to cover it. Total is never below on time.
- **Tree identity:** each child has a server tree number, advanced by claims, including claims from older apps.
- **Run identity:** run ID plus result. The same run ID for a different child is refused. Saving a one-time run as daily on two phones counts once.
- **Online finishes:** submitted after the live-session publish resolves, using the server's result, so two phones do not disagree.
- **Times:** corrected to server time at upload, with a flag for uncalibrated phones. Touching end and start do not overlap. A finish more than five minutes in the future, or ending before it starts, is held.
- **Deleted routine:** the child still gets the star. **Deleted child:** refused when the child row is gone, shown once, not retried.
- **Delete then restore:** inserting a child or routine sets `opening = supplied counter − existing ledger sum`, so nothing counts twice.
- **Deleted household:** ledger rows go with it. **Deleted account** with other caregivers remaining: rows stay; that person's ID and name are cleared.

## Phone behavior

- Unsent changes wait in a per-household outbox in the browser.
- The screen shows server values plus unsent changes. The phone uploads no progress field: counters, revision, star history, grove, last result or per-child counts.
- Watching phones also submit the finish they saw.
- Sign-out keeps unsent changes for the next sign-in. Leaving a household sends them first and warns if it cannot.
- Signed-out use is unchanged. When a household is first uploaded, its stars become the opening balance.
- Backup format is unchanged. Import restores names and settings for an existing child or routine but not its stars; a new one gets the imported stars as its opening balance.

## Browser storage

This is a PWA, so unsent changes live in the browser only.

- **Where:** a separate IndexedDB database, `rootines_outbox_v1`, one record per entry ID with a sequence number. The existing vault database stays at version 1: upgrading it would stop older tabs and a rolled-back app from opening it, and they could then start from empty defaults.
- **Sending:** in sequence, under a cross-tab lock (Web Locks). A refused entry is set aside and does not block the rest.
- **No silent fallback:** the outbox does not use the vault's memory fallback. If a change cannot be saved, the app keeps trying to send it while open and warns the parent.
- **Eviction:** browsers may clear site storage, and Safari does so after seven days of browser use without a visit when the app is not on the Home Screen. The app requests persistent storage (`navigator.storage.persist()`) and recommends installing; neither is a guarantee.
- **No background sending:** Background Sync is not available on iPhone or Firefox, so the outbox is sent when the app opens, returns to the foreground or comes back online.
- **Old app files:** the service worker can serve the previous version until it updates, and waits while a timer is open. Parents Corner shows the app version so each phone can be checked.

## Behavior changes to approve

1. Stars that reached the server but not the parent's screen at tree-claim time carry over to the new tree (today the claim sets the count to zero).
2. An outdated app can no longer change stars after the final step.
3. Manual adjustments made offline add their difference instead of replacing the total, and never go below zero.
4. Importing a backup no longer changes the stars of a child or routine that already exists.
5. A second claim of the same tree is dropped with a notice, not offered for approval.

## Delivery

| Step | Contents | Safe alone because | Gate |
| :--- | :--- | :--- | :--- |
| 0 | Merge PR 29 (sync on wake, remote clear) | No schema change | Your merge |
| 1 | **PR A, server:** table, opening balances, functions, realtime, compatibility trigger (a direct counter write moves the opening balance) | Current app behaves as today | Backup, then your go-ahead to migrate Cloud |
| 2 | **PR B, app:** outbox, snapshot read, all star writes through functions, restore-after-delete fix, alert, warnings, app version | Server from step 1 already supports it; vault unchanged, so it can be rolled back | Your merge (deploys the PWA) |
| 3 | Open every family phone online and check its version. Resolve no conflicts until all are updated | | You confirm |
| 4 | **PR C, lockout:** reject direct changes to any progress field (inserting a new child or routine still allowed) | All phones updated | Your go-ahead to migrate Cloud |

Between steps 2 and 3, a run watched by both an old and a new phone can count twice, and an old phone can push replaced routine counts back up. Keep that window short.

Rollback:

- After PR A: disabling the compatibility trigger makes opening balances stale; rebase them before re-enabling.
- After PR B: unsent entries wait in the browser for the re-release.
- After PR C: rolling back the app alone would break star writes, so PR C ships a tested script that restores the compatibility trigger. An outdated app's name edits may also fail.

PR B is one release on purpose: once the app stops uploading counters, every star write must use the ledger. It is built in this order, tests first:

1. Domain: entry types, outbox overlay, merge takes server values.
2. Adapter and outbox: functions, snapshot read, separate database.
3. Store: runs, excused stars, adjustments, redemption, import, restore.
4. UI: alert card for held runs and `legacy` entries, Parent Gate, leave warning. An updated mock-up comes first and needs your approval.

Each PR also updates `docs/features/run-log.md`, `docs/STATUS.md` and, for PR B, `README.md`.

## Acceptance criteria

- **AC-RL1:** A run sent again, from any phone, including a watching phone or after a discard, changes nothing.
- **AC-RL2:** Two different non-overlapping offline runs both count, on child and routine totals, including two children on one routine.
- **AC-RL3:** An overlapping run of the same child and routine is held and changes no stars.
- **AC-RL4:** The same run with a different result is held. Two online phones finishing together raise no false alert.
- **AC-RL5:** Every member sees each held entry.
- **AC-RL6:** A parent decides once. Accepting a different result **replaces** the counted run; accepting an overlap or a `legacy` entry **adds**. Later decisions change nothing.
- **AC-RL7:** Sign-out keeps unsent changes. Leaving sends them, and warns if it cannot.
- **AC-RL8:** A newly joined phone shows the server's stars and held entries.
- **AC-RL9:** An offline adjustment or tree claim never erases another phone's run. A second claim of the same tree is discarded with a notice.
- **AC-RL10:** A change the server refuses stays visible until a parent dismisses it.
- **AC-RL11:** After lockout, an outdated app's star write fails with a visible error.
- **AC-RL12:** Running the migration changes no child or routine counter.
- **AC-RL13:** Unsent changes survive closing and reopening the app while offline, and two open tabs lose none. If the browser cannot save them, the parent is told.
- **AC-RL14:** Deleting and restoring a child or routine keeps its counts, once.
- **AC-RL15:** Excusing a star and undoing it can be repeated safely.
- **AC-RL16:** A claim that included a run later held or replaced leaves no hidden debt.
- **AC-RL17:** A change the server has accepted never shows twice on the phone that sent it.
- **AC-RL18:** While old and new apps are both in use, each counter still equals its opening balance plus counted entries.
- **AC-RL19:** The existing vault is intact after the update and after a rollback.
- **AC-RL20:** A direct write to the ledger by a member is refused.

## Verification

| What | How | Tier |
| :--- | :--- | :--- |
| Server rules, AC-RL1–6, 9, 11, 12, 14–16, 18, 20 | New invariants in `supabase/tests/verify_sync_invariants.sql` (PR CI; no Docker on this workstation) | V1 |
| Locking under simultaneous writes | CI test with two concurrent database sessions (a single SQL script cannot show it) | V1 |
| Phone behavior, AC-RL1, 5, 7, 8, 10, 13, 17, 19 | Red-first Vitest (fake IndexedDB) with a mock adapter | V1 |
| Alert accessibility | Playwright + axe, 4 themes, 360px, 200% text | V1 |
| Cloud migration | Export all counters before and after; they must be identical | V2, you confirm |
| Two real phones: one offline, then reconnect; clash; tree claim | Manual checklist | V2, you confirm |

## Build or adopt

No candidate provides the ledger rules; they would replace only the phone's queue and sync, which means rewriting the vault, merger and adapter. Scores are estimates from a brief web check, not a repository review.

| Candidate | License | Fit | Notes |
| :--- | :--- | :--- | :--- |
| Supabase functions + small outbox (recommended) | Already in use | Full | No new service |
| [PowerSync](https://docs.powersync.com/handling-writes/custom-conflict-resolution) | SDK Apache-2.0; service source-available (unverified) | Queue and sync only | Adds a sync service; conflict rules are still ours |
| [RxDB Supabase plugin](https://rxdb.info/replication-supabase.html) | Apache-2.0 (unverified) | Queue and sync only | Replaces the local store |
| [ElectricSQL](https://electric.ax/blog/2025/03/17/electricsql-1.0-released) | Apache-2.0 | Read sync only | Writes still need our own queue |

## Limits

- Changes on a phone that is lost, wiped or has its browser data cleared before sending are gone.
- A phone that was never calibrated and has a badly wrong clock can hide an overlap.
- Overlap detection covers runs, not two parents deliberately making the same manual adjustment.

## Not in this plan

Run history screens.
