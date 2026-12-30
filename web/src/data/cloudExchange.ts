import {
  BackupMergePlanner,
  CloudDeleteEntry,
  NonDestructiveSyncMerger,
  StarLedger,
  type ChildProfile,
  type CloudDeleteEntityType,
  type CloudVaultSnapshot,
  type OutboxEntry,
  type Routine
} from "@rootines/domain";
import type { Outbox } from "./outbox";
import {
  LedgerRefusedError,
  type HouseholdSnapshotPayload,
  type ServerClock,
  type SupabaseAdapter
} from "./supabaseAdapter";

const UUID_REGEX = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const MAX_SETTLED_IDS = 200;

export interface CloudExchangeOptions {
  adapter: SupabaseAdapter;
  outbox: Outbox;
  scope: string;
  householdId: string;
  userId: string;
  deviceId: string;
  clock: ServerClock;
  local: CloudVaultSnapshot;
  /** True on the first sync after signing in with data made while signed out. */
  seedingFromLocal: boolean;
  /** Unsent changes, once their final values are known. */
  readUnsent: () => Promise<OutboxEntry[]>;
  /** Called right before each read, so newer live sessions can be told apart from it. */
  onBeforePull: () => void;
}

export interface CloudExchangeResult {
  remote: HouseholdSnapshotPayload;
  settledEntryIds: string[];
  /** Items that could not be saved. The rest of the sync still went through. */
  errors: string[];
  protectedItemCount: number;
  /** Builds the new local state. `latest` may hold edits made while this was running. */
  finish: (latest: CloudVaultSnapshot) => CloudVaultSnapshot;
}

function isUntouchedSeededRoutine(routine: Routine): boolean {
  return (
    (routine.id === "default_morning_preschool" || routine.id === "default_bedtime_routine") &&
    routine.onTimeCompletions === 0 &&
    routine.totalCompletions === 0 &&
    !routine.lastCompletedOnTime &&
    Object.keys(routine.childOnTimeCounts).length === 0 &&
    Object.keys(routine.childTotalCounts).length === 0
  );
}

/**
 * One round trip with the household: deletes, then new and edited items, then star changes in the
 * order they were made, then a fresh read.
 *
 * Throws if any star change could not be delivered. The caller then keeps its old counters: it
 * cannot know whether the server already counted that change, so taking new ones might show it twice.
 */
export async function exchangeWithCloud(
  options: CloudExchangeOptions
): Promise<CloudExchangeResult> {
  const { adapter, outbox, scope, householdId, local } = options;
  const errors: string[] = [];
  const noteError = (err: unknown, fallback: string) =>
    errors.push(err instanceof Error ? err.message : fallback);
  const pull = () => {
    options.onBeforePull();
    return adapter.pullHouseholdSnapshot(householdId);
  };

  // 1. Deletes
  const tombstones = { ...local.tombstones };
  for (const [key, tombstone] of Object.entries(tombstones)) {
    if (!tombstone.pendingCloudSync) continue;
    try {
      await adapter.deleteEntityWithTombstone(
        householdId,
        tombstone.entityType as CloudDeleteEntityType,
        tombstone.entityId
      );
      tombstones[key] = { ...tombstone, pendingCloudSync: false };
    } catch (err) {
      noteError(err, `Failed to delete ${key}.`);
    }
  }

  let remote = await pull();
  const firstRemote = remote;

  // Starter items nobody used do not belong in a household that already has its own
  const hasUnsentStars = new Set(
    (await outbox.list(scope)).flatMap((e) => ("routineId" in e ? [e.childId, e.routineId] : [e.childId]))
  );
  const withoutPlaceholders = (vault: CloudVaultSnapshot): CloudVaultSnapshot => {
    if (!options.seedingFromLocal) return vault;
    const children = vault.children.filter(
      (c) =>
        firstRemote.children.length === 0 ||
        hasUnsentStars.has(c.id) ||
        !BackupMergePlanner.isUntouchedDefaultChild(c)
    );
    const routines = vault.routines.filter(
      (r) =>
        firstRemote.routines.length === 0 ||
        hasUnsentStars.has(r.id) ||
        !isUntouchedSeededRoutine(r)
    );
    // The merge drops an unused starter child too, unless it is marked for upload
    const pendingChildUpserts = new Set([
      ...vault.pendingChildUpserts,
      ...children.filter((c) => hasUnsentStars.has(c.id)).map((c) => c.id)
    ]);
    return { ...vault, children, routines, pendingChildUpserts };
  };
  const start = withoutPlaceholders({ ...local, householdId, tombstones });

  // 2. Stars an older app version (or signed-out use) left only on this phone go to a parent
  if (!local.ledger) {
    for (const child of start.children) {
      const onServer = remote.children.find((c) => c.id === child.id);
      const difference = onServer && StarLedger.findLegacyDifference(child, onServer);
      if (!difference) continue;
      // Built from this phone's own numbers, so a repeated attempt reuses the same ID
      const fingerprint = [
        child.onTimeCompletions,
        child.totalCompletions,
        child.progressRevision,
        child.treeGroveHistory?.length ?? 0
      ].join("-");
      await outbox.add(scope, {
        id: `legacy:${options.deviceId}:${child.id}:${fingerprint}`,
        state: "pending",
        kind: "legacy",
        childId: child.id,
        childName: child.name,
        ...difference
      });
    }
  }

  // 3. New and edited items. Stars travel only with an item the server has never seen.
  const first = NonDestructiveSyncMerger.merge(start, remote, householdId);
  const deletedOnServer = new Set(
    remote.deleteRegister.map((d) => CloudDeleteEntry.entryId(d.entityType, d.entityId))
  );
  async function push<T extends { id: string }>(
    type: CloudDeleteEntityType,
    ids: Iterable<string>,
    items: readonly T[],
    remoteItems: readonly { id: string }[],
    save: (item: T, isNew: boolean) => Promise<unknown>
  ) {
    const saved = new Set<string>();
    const failed = new Set<string>();
    const onServer = new Set(remoteItems.map((i) => i.id));
    for (const id of new Set(ids)) {
      const item = items.find((i) => i.id === id);
      if (!item) continue;
      try {
        if (deletedOnServer.has(CloudDeleteEntry.entryId(type, id))) {
          await adapter.clearEntityTombstone(householdId, type, id);
        }
        await save(item, !onServer.has(id));
        saved.add(id);
      } catch (err) {
        failed.add(id);
        noteError(err, `Failed to sync ${type} ${id}.`);
      }
    }
    return { saved, failed };
  }
  const ownedByUs = <T extends { createdByUserId: string }>(item: T) => ({
    ...item,
    householdId,
    createdByUserId: UUID_REGEX.test(item.createdByUserId.trim())
      ? item.createdByUserId.trim()
      : options.userId
  });

  const mergedItems = first.mergedVault;
  const children = await push(
    "child",
    [...first.protectedMissingChildIds, ...mergedItems.pendingChildUpserts],
    mergedItems.children,
    remote.children,
    (child, isNew) => adapter.upsertChild({ ...child, householdId }, { isNew })
  );
  const routines = await push(
    "routine",
    [...first.protectedMissingRoutineIds, ...mergedItems.pendingRoutineUpserts],
    mergedItems.routines,
    remote.routines,
    (routine, isNew) => adapter.upsertRoutine(ownedByUs(routine), { isNew })
  );
  const icons = await push(
    "icon",
    [...first.protectedMissingIconIds, ...mergedItems.pendingIconUpserts],
    mergedItems.customIcons,
    remote.customIcons,
    (icon) => adapter.upsertCustomIcon(ownedByUs(icon))
  );

  // 4. Star changes
  const settledEntryIds: string[] = [];
  const claimedChildIds = new Set<string>();
  let sentAny = false;
  for (const entry of await options.readUnsent()) {
    if (entry.state !== "pending") continue;
    // Its child or routine is not on the server yet. A routine added after its own run would start
    // from a balance that cancels the run, so the star waits here.
    if (children.failed.has(entry.childId)) continue;
    if ("routineId" in entry && routines.failed.has(entry.routineId)) continue;
    sentAny = true;
    try {
      const state = await adapter.submitOutboxEntry(householdId, entry, options.clock);
      if (entry.kind === "redeem" && state === "discarded") {
        await outbox.update(scope, { ...entry, state: "discarded" });
      } else {
        settledEntryIds.push(entry.id);
        if (entry.kind === "redeem" && !entry.keepIncentive) claimedChildIds.add(entry.childId);
      }
    } catch (err) {
      if (!(err instanceof LedgerRefusedError)) throw err;
      await outbox.update(scope, { ...entry, state: "refused", error: err.message });
    }
  }

  // 5. Read again, so the counters include exactly what was just sent
  if (sentAny) remote = await pull();

  return {
    remote,
    settledEntryIds,
    errors,
    protectedItemCount: first.totalProtectedItems,
    finish(latest) {
      const unchanged = latest === local;
      const nextTombstones = unchanged ? tombstones : { ...latest.tombstones };
      if (!unchanged) {
        for (const [key, synced] of Object.entries(tombstones)) {
          if (nextTombstones[key]?.deletedAtEpochMillis === synced.deletedAtEpochMillis) {
            nextTombstones[key] = synced;
          }
        }
      }
      const base = unchanged ? start : withoutPlaceholders(latest);
      const rewardOf = (list: readonly ChildProfile[], id: string) =>
        list.find((c) => c.id === id)?.treeIncentiveTitle;
      const { mergedVault } = NonDestructiveSyncMerger.merge(
        {
          ...base,
          tombstones: nextTombstones,
          // The claim cleared its reward on the server. Only a reward set since then replaces that.
          children: base.children.map((c) =>
            claimedChildIds.has(c.id) && c.treeIncentiveTitle === rewardOf(local.children, c.id)
              ? { ...c, treeIncentiveTitle: rewardOf(remote.children, c.id) }
              : c
          )
        },
        remote,
        householdId
      );
      // An item edited again meanwhile stays pending and goes out with the next sync. An ID whose
      // item is gone has nothing to send, and would otherwise keep the phone syncing forever.
      const stillPending = (
        pending: Set<string>,
        { saved, failed }: { saved: Set<string>; failed: Set<string> },
        items: readonly { id: string }[]
      ) => {
        const existing = new Set(items.map((i) => i.id));
        const waiting = [...pending].filter((id) => !unchanged || !saved.has(id));
        return new Set([...waiting, ...failed].filter((id) => existing.has(id)));
      };
      return {
        ...mergedVault,
        householdId,
        pendingChildUpserts: stillPending(
          mergedVault.pendingChildUpserts,
          children,
          mergedVault.children
        ),
        pendingRoutineUpserts: stillPending(
          mergedVault.pendingRoutineUpserts,
          routines,
          mergedVault.routines
        ),
        pendingIconUpserts: stillPending(
          mergedVault.pendingIconUpserts,
          icons,
          mergedVault.customIcons
        ),
        ledger: {
          settledEntryIds: [
            ...settledEntryIds,
            ...(latest.ledger?.settledEntryIds ?? [])
          ].slice(0, MAX_SETTLED_IDS)
        }
      };
    }
  };
}
