# Plan: server-side star ledger

Status: **Proposed, awaiting approval.** Replaces the counter-increment design behind `docs/features/run-log.md`.

## Goal

Any phone can join or leave at any time and see the correct stars. Sending the same thing twice changes nothing. Two changes that cannot both be true are shown to a parent.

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
| `adjust` | Parents Corner, reset, backup import | Difference from what the parent saw | Result would be below zero |
| `redeem` | Tree claim | Removes the stars the parent saw, adds the grove entry | That tree was already claimed |
| `legacy` | First launch after update | Stars that existed only on one phone | Always |

Entry states: `counted`, `held`, `discarded`. Members can read the ledger; only server functions write it.

### Server functions

`record_run`, `set_run_excused`, `adjust_stars`, `redeem_tree`, `resolve_entry`, `get_household_snapshot`.

Each write function: checks membership; locks the household row; returns the stored state if the entry ID already exists; inserts as counted or held; recalculates the child and routine. `progress_revision` rises only when a count goes down.

### Rules

- **Run identity:** run ID plus result. The same run ID for a different child is refused. Saving a one-time run as daily on two phones counts once.
- **Times:** stored in server time, with a flag for phones whose clock was never calibrated. Touching end and start do not overlap. A finish dated in the future or ending before it starts is held.
- **Deleted routine:** the child still gets the star. **Deleted child:** refused, shown once, not retried.
- **Deleted household or account:** ledger rows are deleted with it.

## Phone behavior

- Unsent changes wait in a per-household outbox in the browser, in order (see Browser storage).
- The screen shows server counters plus unsent changes. The phone never uploads a counter.
- Watching phones also submit the finish they saw.
- Sign-out keeps unsent changes for the next sign-in. Leaving a household sends them first and warns if it cannot.
- Signed-out use is unchanged. When a household is first uploaded, its stars become the opening balance.
- Backup format is unchanged. Importing stars for an existing child records an `adjust` entry.

## Browser storage

This is a PWA, so unsent changes live in the browser only.

- **Where:** a new `outbox` object store in the app's IndexedDB database (database version bump), one record per entry ID. Two open tabs cannot overwrite each other's entries, and sending an entry twice is harmless.
- **No silent fallback:** the current vault falls back to `localStorage` and then to memory. The outbox does not use memory: if it cannot be saved and cannot be sent, the phone says so.
- **Eviction:** browsers may clear site storage, and Safari does so after seven days of browser use without a visit when the app is not on the Home Screen. The app requests persistent storage (`navigator.storage.persist()`) and recommends installing; neither is a guarantee.
- **No background sending:** Background Sync is not available on iPhone or Firefox, so the outbox is sent when the app opens, returns to the foreground or comes back online. A phone left closed holds its changes until then.
- **Old app files:** the service worker can serve the previous version until it updates, so step 3 means opening each phone online and letting it reload.

## Behavior changes to approve

1. Stars that reached the server but not the parent's screen at tree-claim time carry over to the new tree (today the claim sets the count to zero).
2. An outdated app can no longer change stars after the final step.
3. Manual adjustments made offline add their difference instead of replacing the total.

## Delivery

| Step | Contents | Safe alone because | Gate |
| :--- | :--- | :--- | :--- |
| 0 | Merge PR 29 (sync on wake, remote clear) | No schema change | Your merge |
| 1 | **PR A, server:** table, opening balances, functions, realtime, compatibility trigger (a direct counter write moves the opening balance) | Current app behaves as today | Backup, then your go-ahead to migrate Cloud |
| 2 | **PR B, app:** outbox, snapshot read, all star writes through functions, held-change alert, warnings | Server from step 1 already supports it | Your merge (deploys the PWA) |
| 3 | Open every family phone online once so it updates | | You confirm |
| 4 | **PR C, lockout:** reject direct counter changes (insert of a new child or routine still allowed) | All phones updated | Your go-ahead to migrate Cloud |

Between steps 2 and 3, a run watched by both an old and a new phone can count twice. Keep that window short.

PR B is one release on purpose: once the app stops uploading counters, every star write must use the ledger. It is built in this order, tests first:

1. Domain: entry types, outbox overlay, merge takes server counters.
2. Adapter and vault: functions, snapshot read, IndexedDB outbox.
3. Store: runs, excused stars, adjustments, redemption, import.
4. UI: alert card, Parent Gate, leave warning. Mock-up update for adjustment and tree-claim conflicts comes first and needs your approval.

Each PR also updates `docs/features/run-log.md`, `docs/STATUS.md` and, for PR B, `README.md`.

## Acceptance criteria

- **AC-RL1:** A run sent again, from any phone, including a watching phone or after a discard, changes nothing.
- **AC-RL2:** Two different non-overlapping offline runs both count, on child and routine totals, including two children on one routine.
- **AC-RL3:** An overlapping run of the same child and routine is held and changes no stars.
- **AC-RL4:** The same run with a different result is held. Two online phones finishing together raise no false alert.
- **AC-RL5:** Every member sees each held entry with both versions.
- **AC-RL6:** A parent decides once. For a different result, accepting **replaces** the counted one; for an overlap, accepting **adds**. Later decisions change nothing.
- **AC-RL7:** Sign-out keeps unsent changes. Leaving sends them, and warns if it cannot.
- **AC-RL8:** A newly joined phone shows the server's stars and held entries.
- **AC-RL9:** An offline adjustment or tree claim never erases another phone's run. A second claim of the same tree is held.
- **AC-RL10:** A change the server refuses stays visible until a parent dismisses it.
- **AC-RL11:** After lockout, an outdated app's star write fails with a visible error.
- **AC-RL12:** Running the migration changes no child or routine counter.
- **AC-RL13:** Unsent changes survive closing and reopening the app while offline, and two open tabs lose none. If the browser cannot save them, the parent is told.

## Verification

| What | How | Tier |
| :--- | :--- | :--- |
| Server rules, AC-RL1–6, 9, 11, 12 | New invariants in `supabase/tests/verify_sync_invariants.sql` (PR CI; no Docker on this workstation) | V1 |
| Phone behavior, AC-RL1, 5, 7, 8, 10, 13 | Red-first Vitest (fake IndexedDB) with a mock adapter | V1 |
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

Run history screens, and the possible restore-after-delete bug (restoring may not clear the server's delete record), which needs its own check.
