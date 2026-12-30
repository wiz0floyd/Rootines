# Sync and theme gotchas

Behavior that has caused bugs before.

## Supabase Realtime

- A filtered `postgres_changes` subscription **never receives DELETE events**. Deletes need their own unfiltered DELETE listener.
- A backgrounded phone misses events. The app re-syncs on `visibilitychange`, `pageshow`, and when a channel reports `SUBSCRIBED`; keep that for any new synced data.

## Stars

- Star counters change only through the ledger database functions. Direct counter writes from the app are refused. Design: [`docs/plans/star-ledger.md`](../plans/star-ledger.md).
- The browser queues star writes in an IndexedDB outbox (`rootines_outbox_v1`).
- An app older than the ledger can double count a watched run. Check the version at the bottom of Parents Corner on every phone before resolving "Check stars" items.
- Rollback of the lockout: `supabase/scripts/rollback_ledger_lockout.sql`.

## Dark theme surfaces

- Every background layer is a whole-layer token in `web/src/styles/tokens.css` (`--page-gradient`, `--card-sheen`, `--tree-wash`, `--drawing-wash`, `--paper-tooth`, and others), set to `none` where unused.
- Never hard-code a white overlay on a card: it is invisible on cream and shines on dark.
- Findings: [`docs/plans/dark-paper-surfaces.md`](../plans/dark-paper-surfaces.md).
