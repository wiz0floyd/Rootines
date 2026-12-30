import { BackupMergePlanner, type RoutineBackupBundle } from "./backupCodec.js";
import {
  ScheduleDays,
  USE_DEFAULT_REMINDER_MINUTES,
  type ChildProfile,
  type CustomSketchIcon,
  type LiveRoutineSession,
  type Routine
} from "./models.js";
import { StarAdjustmentCodec, StarAdjustmentMath } from "./starAdjustment.js";
import { StarLedger } from "./starLedger.js";
import { DEFAULT_TREE_INCENTIVE_TARGET_STARS, TreeGroveCodec } from "./treeGrove.js";

export type CloudDeleteEntityType = "child" | "routine" | "icon";

export interface CloudDeleteEntry {
  entityType: CloudDeleteEntityType | string;
  entityId: string;
  deletedAtEpochMillis: number;
  deletedByUid?: string;
}

export const CloudDeleteEntry = {
  TYPE_CHILD: "child" as const,
  TYPE_ROUTINE: "routine" as const,
  TYPE_ICON: "icon" as const,

  entryId(entityType: string, entityId: string): string {
    return `${entityType}_${entityId}`.slice(0, 128);
  }
} as const;

export interface LocalTombstone {
  entityType: string;
  entityId: string;
  deletedAtEpochMillis: number;
  deletedByUid?: string;
  pendingCloudSync?: boolean;
}

export interface CloudVaultSnapshot {
  householdId: string;
  children: ChildProfile[];
  routines: Routine[];
  customIcons: CustomSketchIcon[];
  tombstones: Record<string, LocalTombstone>;
  pendingChildUpserts: Set<string>;
  pendingRoutineUpserts: Set<string>;
  pendingIconUpserts: Set<string>;
  updatedAtMillis: number;
  /**
   * Present once stars here are plain server values (star ledger). Older apps drop this field, so
   * its absence means the counters may include changes that were never sent.
   */
  ledger?: {
    /** Outbox entries already included in these counters. */
    settledEntryIds: string[];
  };
}

export interface CloudSnapshotBundle {
  children?: readonly ChildProfile[] | null;
  routines?: readonly Routine[] | null;
  customIcons?: readonly CustomSketchIcon[] | null;
  deleteRegister?: readonly CloudDeleteEntry[] | null;
}

export interface NonDestructiveMergeResult {
  mergedVault: CloudVaultSnapshot;
  protectedMissingChildIds: string[];
  protectedMissingRoutineIds: string[];
  protectedMissingIconIds: string[];
  executedExplicitDeletes: string[];
  totalProtectedItems: number;
}

const MAX_PROGRESS_REVISION = 100_000_000;

function clampInt(value: number, minVal: number, maxVal: number): number {
  const truncated = Number.isFinite(value) ? Math.trunc(value) : minVal;
  return Math.min(Math.max(truncated, minVal), maxVal);
}

function compareStrings(a: string, b: string): number {
  if (a < b) return -1;
  if (a > b) return 1;
  return 0;
}

function hasValidIconPayload(icon: CustomSketchIcon): boolean {
  const hasStrokes = (icon.strokesData ?? "").trim().length > 0;
  const hasStoragePath = (icon.storagePath ?? "").trim().length > 0;
  return hasStrokes || hasStoragePath;
}

function sortChildren(list: readonly ChildProfile[]): ChildProfile[] {
  return [...list].sort(
    (a, b) =>
      a.sortOrder - b.sortOrder ||
      compareStrings(a.name.toLowerCase(), b.name.toLowerCase())
  );
}

function sortRoutines(list: readonly Routine[]): Routine[] {
  return [...list].sort(
    (a, b) =>
      a.sortOrder - b.sortOrder ||
      compareStrings(a.title.toLowerCase(), b.title.toLowerCase())
  );
}

function childChanged(a: ChildProfile, b: ChildProfile): boolean {
  return (
    a.onTimeCompletions !== b.onTimeCompletions ||
    a.totalCompletions !== b.totalCompletions ||
    a.progressRevision !== b.progressRevision ||
    a.name !== b.name ||
    a.avatarIconKey !== b.avatarIconKey ||
    a.colorKey !== b.colorKey ||
    a.sortOrder !== b.sortOrder ||
    a.starAdjustmentHistory.join("\n") !== b.starAdjustmentHistory.join("\n") ||
    TreeGroveCodec.sanitizeIncentiveTitle(a.treeIncentiveTitle) !==
      TreeGroveCodec.sanitizeIncentiveTitle(b.treeIncentiveTitle) ||
    TreeGroveCodec.clampTargetStars(a.treeIncentiveTargetStars) !==
      TreeGroveCodec.clampTargetStars(b.treeIncentiveTargetStars) ||
    (a.treeGroveHistory ?? []).join("\n") !== (b.treeGroveHistory ?? []).join("\n")
  );
}

function generateHex16(): string {
  const cryptoObj = globalThis.crypto;
  if (cryptoObj && typeof cryptoObj.randomUUID === "function") {
    return cryptoObj.randomUUID().replace(/-/g, "").slice(0, 16).toLowerCase();
  }
  if (cryptoObj && typeof cryptoObj.getRandomValues === "function") {
    const bytes = new Uint8Array(8);
    cryptoObj.getRandomValues(bytes);
    return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
  }
  return Array.from({ length: 16 }, () => Math.floor(Math.random() * 16).toString(16)).join("");
}

function mergeChildren(
  localChildren: readonly ChildProfile[],
  cloudChildren: readonly ChildProfile[] | null | undefined,
  tombstones: Record<string, LocalTombstone>,
  pendingUpserts: ReadonlySet<string>,
  protectedMissingOut: string[],
  executedDeletesOut: string[]
): ChildProfile[] {
  if (!cloudChildren) {
    const out: ChildProfile[] = [];
    for (const local of localChildren) {
      const key = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_CHILD, local.id);
      if (key in tombstones && !pendingUpserts.has(local.id)) {
        executedDeletesOut.push(key);
      } else {
        out.push(local);
      }
    }
    return sortChildren(out);
  }

  const cloudById = new Map<string, ChildProfile>();
  for (const cloud of cloudChildren) {
    if (cloud.id.trim().length > 0) cloudById.set(cloud.id, cloud);
  }

  const mergedById = new Map<string, ChildProfile>();
  for (const local of localChildren) {
    if (local.id.trim().length === 0) continue;
    const key = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_CHILD, local.id);
    if (key in tombstones && !pendingUpserts.has(local.id)) {
      executedDeletesOut.push(key);
      continue;
    }
    const cloud = cloudById.get(local.id);
    if (cloud) {
      const { merged } = NonDestructiveSyncMerger.mergeChildProgressMonotonically(
        local,
        cloud,
        pendingUpserts.has(local.id)
      );
      mergedById.set(merged.id, StarLedger.keepChildProgress(merged, cloud));
    } else {
      const skipUntouchedPlaceholder =
        BackupMergePlanner.isUntouchedDefaultChild(local) &&
        cloudById.size > 0 &&
        !pendingUpserts.has(local.id);
      if (!skipUntouchedPlaceholder) {
        mergedById.set(local.id, local);
        protectedMissingOut.push(local.id);
      }
    }
  }

  for (const cloud of cloudChildren) {
    if (cloud.id.trim().length === 0 || mergedById.has(cloud.id)) continue;
    const key = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_CHILD, cloud.id);
    if (key in tombstones) continue;
    mergedById.set(cloud.id, cloud);
  }

  return sortChildren(Array.from(mergedById.values()));
}

function mergeRoutines(
  localRoutines: readonly Routine[],
  cloudRoutines: readonly Routine[] | null | undefined,
  tombstones: Record<string, LocalTombstone>,
  pendingUpserts: ReadonlySet<string>,
  protectedMissingOut: string[],
  executedDeletesOut: string[]
): Routine[] {
  if (!cloudRoutines) {
    const out: Routine[] = [];
    for (const local of localRoutines) {
      const key = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ROUTINE, local.id);
      if (key in tombstones && !pendingUpserts.has(local.id)) {
        executedDeletesOut.push(key);
      } else {
        out.push(local);
      }
    }
    return sortRoutines(out);
  }

  const cloudById = new Map<string, Routine>();
  for (const cloud of cloudRoutines) {
    if (cloud.id.trim().length > 0) cloudById.set(cloud.id, cloud);
  }

  const mergedById = new Map<string, Routine>();
  for (const local of localRoutines) {
    if (local.id.trim().length === 0) continue;
    const key = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ROUTINE, local.id);
    if (key in tombstones && !pendingUpserts.has(local.id)) {
      executedDeletesOut.push(key);
      continue;
    }
    const cloud = cloudById.get(local.id);
    if (cloud) {
      const { merged } = NonDestructiveSyncMerger.mergeRoutineProgressMonotonically(
        local,
        cloud,
        pendingUpserts.has(local.id)
      );
      mergedById.set(merged.id, StarLedger.keepRoutineProgress(merged, cloud));
    } else {
      mergedById.set(local.id, local);
      protectedMissingOut.push(local.id);
    }
  }

  for (const cloud of cloudRoutines) {
    if (cloud.id.trim().length === 0 || mergedById.has(cloud.id)) continue;
    const key = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ROUTINE, cloud.id);
    if (key in tombstones) continue;
    if (cloud.title.trim().length > 0 && cloud.segments.length > 0) {
      mergedById.set(cloud.id, cloud);
    }
  }

  return sortRoutines(Array.from(mergedById.values()));
}

function mergeIcons(
  localIcons: readonly CustomSketchIcon[],
  cloudIcons: readonly CustomSketchIcon[] | null | undefined,
  tombstones: Record<string, LocalTombstone>,
  pendingUpserts: ReadonlySet<string>,
  protectedMissingOut: string[],
  executedDeletesOut: string[]
): CustomSketchIcon[] {
  if (!cloudIcons) {
    const out: CustomSketchIcon[] = [];
    for (const local of localIcons) {
      const key = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ICON, local.id);
      if (key in tombstones && !pendingUpserts.has(local.id)) {
        executedDeletesOut.push(key);
      } else {
        out.push(local);
      }
    }
    return out;
  }

  const cloudById = new Map<string, CustomSketchIcon>();
  for (const cloud of cloudIcons) {
    if (cloud.id.trim().length > 0) cloudById.set(cloud.id, cloud);
  }

  const mergedById = new Map<string, CustomSketchIcon>();
  for (const local of localIcons) {
    if (local.id.trim().length === 0) continue;
    const key = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ICON, local.id);
    if (key in tombstones && !pendingUpserts.has(local.id)) {
      executedDeletesOut.push(key);
      continue;
    }
    const cloud = cloudById.get(local.id);
    if (cloud) {
      if (pendingUpserts.has(local.id)) {
        mergedById.set(local.id, local);
      } else if (hasValidIconPayload(cloud)) {
        mergedById.set(local.id, cloud);
      } else {
        mergedById.set(local.id, local);
      }
    } else {
      mergedById.set(local.id, local);
      protectedMissingOut.push(local.id);
    }
  }

  for (const cloud of cloudIcons) {
    if (cloud.id.trim().length === 0 || mergedById.has(cloud.id)) continue;
    const key = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ICON, cloud.id);
    if (key in tombstones) continue;
    if (hasValidIconPayload(cloud)) {
      mergedById.set(cloud.id, cloud);
    }
  }

  return Array.from(mergedById.values());
}

/**
 * Pure, deterministic non-destructive sync merge engine shared across IndexedDB vault and Supabase sync.
 */
export const NonDestructiveSyncMerger = {
  mergeChildProgressMonotonically(
    local: ChildProfile,
    cloud: ChildProfile,
    useLocalMetadata: boolean
  ): { merged: ChildProfile; cloudNeedsProgressUpdate: boolean } {
    const localOn = clampInt(local.onTimeCompletions, 0, StarAdjustmentMath.MAX_STARS);
    const localTot = clampInt(local.totalCompletions, localOn, StarAdjustmentMath.MAX_STARS);
    const cloudOn = clampInt(cloud.onTimeCompletions, 0, StarAdjustmentMath.MAX_STARS);
    const cloudTot = clampInt(cloud.totalCompletions, cloudOn, StarAdjustmentMath.MAX_STARS);
    const localRev = clampInt(local.progressRevision, 0, MAX_PROGRESS_REVISION);
    const cloudRev = clampInt(cloud.progressRevision, 0, MAX_PROGRESS_REVISION);

    const base: ChildProfile = useLocalMetadata
      ? {
          ...cloud,
          name: local.name.trim().length > 0 ? local.name : cloud.name,
          avatarIconKey:
            local.avatarIconKey.trim().length > 0 ? local.avatarIconKey : cloud.avatarIconKey,
          colorKey: local.colorKey.trim().length > 0 ? local.colorKey : cloud.colorKey,
          sortOrder: local.sortOrder,
          treeIncentiveTitle: TreeGroveCodec.sanitizeIncentiveTitle(local.treeIncentiveTitle),
          treeIncentiveTargetStars: TreeGroveCodec.clampTargetStars(
            local.treeIncentiveTargetStars ?? DEFAULT_TREE_INCENTIVE_TARGET_STARS
          )
        }
      : {
          ...cloud,
          treeIncentiveTitle: TreeGroveCodec.sanitizeIncentiveTitle(cloud.treeIncentiveTitle),
          treeIncentiveTargetStars: TreeGroveCodec.clampTargetStars(
            cloud.treeIncentiveTargetStars ?? DEFAULT_TREE_INCENTIVE_TARGET_STARS
          )
        };

    const mergedGrove = TreeGroveCodec.mergeHistories(
      local.treeGroveHistory,
      cloud.treeGroveHistory
    );
    const cloudGroveNormalized = TreeGroveCodec.sanitizeHistoryList(cloud.treeGroveHistory);
    const groveNeedsPush = mergedGrove.join("\n") !== cloudGroveNormalized.join("\n");

    if (localRev > cloudRev) {
      return {
        merged: {
          ...base,
          onTimeCompletions: localOn,
          totalCompletions: localTot,
          progressRevision: localRev,
          starAdjustmentHistory: StarAdjustmentCodec.mergeHistories(
            local.starAdjustmentHistory,
            cloud.starAdjustmentHistory
          ),
          treeGroveHistory: mergedGrove
        },
        cloudNeedsProgressUpdate: true
      };
    }

    if (cloudRev > localRev) {
      return {
        merged: {
          ...base,
          onTimeCompletions: cloudOn,
          totalCompletions: cloudTot,
          progressRevision: cloudRev,
          starAdjustmentHistory: StarAdjustmentCodec.mergeHistories(
            cloud.starAdjustmentHistory,
            local.starAdjustmentHistory
          ),
          treeGroveHistory: mergedGrove
        },
        cloudNeedsProgressUpdate: groveNeedsPush
      };
    }

    const mergedOn = Math.max(localOn, cloudOn);
    const deltaOnFromCloud = Math.max(0, mergedOn - cloudOn);
    const deltaOnFromLocal = Math.max(0, mergedOn - localOn);
    const mergedTot = clampInt(
      Math.max(localTot + deltaOnFromLocal, cloudTot + deltaOnFromCloud, mergedOn),
      mergedOn,
      StarAdjustmentMath.MAX_STARS
    );

    return {
      merged: {
        ...base,
        onTimeCompletions: mergedOn,
        totalCompletions: mergedTot,
        progressRevision: localRev,
        starAdjustmentHistory: StarAdjustmentCodec.mergeHistories(
          local.starAdjustmentHistory,
          cloud.starAdjustmentHistory
        ),
        treeGroveHistory: mergedGrove
      },
      cloudNeedsProgressUpdate: mergedOn > cloudOn || mergedTot > cloudTot || groveNeedsPush
    };
  },

  mergeRoutineProgressMonotonically(
    local: Routine,
    cloud: Routine,
    useLocalMetadata: boolean
  ): { merged: Routine; cloudNeedsProgressUpdate: boolean } {
    const localOn = clampInt(local.onTimeCompletions, 0, StarAdjustmentMath.MAX_STARS);
    const localTot = clampInt(local.totalCompletions, localOn, StarAdjustmentMath.MAX_STARS);
    const cloudOn = clampInt(cloud.onTimeCompletions, 0, StarAdjustmentMath.MAX_STARS);
    const cloudTot = clampInt(cloud.totalCompletions, cloudOn, StarAdjustmentMath.MAX_STARS);

    const mergedOn = Math.max(localOn, cloudOn);
    const deltaOnFromCloud = Math.max(0, mergedOn - cloudOn);
    const deltaOnFromLocal = Math.max(0, mergedOn - localOn);
    const mergedTot = clampInt(
      Math.max(localTot + deltaOnFromLocal, cloudTot + deltaOnFromCloud, mergedOn),
      mergedOn,
      StarAdjustmentMath.MAX_STARS
    );

    const allChildIds = Array.from(
      new Set([
        ...Object.keys(local.childTotalCounts),
        ...Object.keys(cloud.childTotalCounts),
        ...Object.keys(local.childOnTimeCounts),
        ...Object.keys(cloud.childOnTimeCounts)
      ])
    ).slice(0, 20);

    const mergedChildOn: Record<string, number> = {};
    const mergedChildTot: Record<string, number> = {};
    let childMapCloudBehind = false;

    for (const cid of allChildIds) {
      const lOn = clampInt(local.childOnTimeCounts[cid] ?? 0, 0, StarAdjustmentMath.MAX_STARS);
      const lTot = clampInt(local.childTotalCounts[cid] ?? 0, lOn, StarAdjustmentMath.MAX_STARS);
      const cOn = clampInt(cloud.childOnTimeCounts[cid] ?? 0, 0, StarAdjustmentMath.MAX_STARS);
      const cTot = clampInt(cloud.childTotalCounts[cid] ?? 0, cOn, StarAdjustmentMath.MAX_STARS);

      const mOn = Math.max(lOn, cOn);
      const mTot = clampInt(
        Math.max(lTot + (mOn - lOn), cTot + (mOn - cOn), mOn),
        mOn,
        StarAdjustmentMath.MAX_STARS
      );

      if (mOn > 0 || cid in cloud.childOnTimeCounts || cid in local.childOnTimeCounts) {
        mergedChildOn[cid] = mOn;
      }
      if (mTot > 0 || cid in cloud.childTotalCounts || cid in local.childTotalCounts) {
        mergedChildTot[cid] = mTot;
      }
      if (mOn > cOn || mTot > cTot) {
        childMapCloudBehind = true;
      }
    }

    const lastCompletedOnTime =
      localTot > cloudTot
        ? local.lastCompletedOnTime
        : cloudTot > localTot
          ? cloud.lastCompletedOnTime
          : local.lastCompletedOnTime || cloud.lastCompletedOnTime;

    const base: Routine = useLocalMetadata
      ? {
          ...cloud,
          title: local.title.trim().length > 0 ? local.title : cloud.title,
          iconKey: local.iconKey.trim().length > 0 ? local.iconKey : cloud.iconKey,
          themeKey: local.themeKey || cloud.themeKey,
          targetTimeEnabled: local.targetTimeEnabled,
          targetHour: local.targetHour,
          targetMinute: local.targetMinute,
          targetDays: ScheduleDays.normalize(local.targetDays),
          startReminderEnabled: local.startReminderEnabled,
          startReminderMinutesBefore: clampInt(
            local.startReminderMinutesBefore,
            USE_DEFAULT_REMINDER_MINUTES,
            120
          ),
          sortOrder: local.sortOrder,
          oneTime: local.oneTime,
          assignedChildIds: local.assignedChildIds,
          segments: local.segments.length > 0 ? local.segments : cloud.segments
        }
      : cloud.segments.length === 0 && local.segments.length > 0
        ? { ...cloud, segments: local.segments }
        : cloud;

    return {
      merged: {
        ...base,
        onTimeCompletions: mergedOn,
        totalCompletions: mergedTot,
        lastCompletedOnTime,
        childOnTimeCounts: mergedChildOn,
        childTotalCounts: mergedChildTot
      },
      cloudNeedsProgressUpdate:
        mergedOn > cloudOn || mergedTot > cloudTot || childMapCloudBehind
    };
  },

  merge(
    localVault: CloudVaultSnapshot,
    cloudBundle: CloudSnapshotBundle,
    householdId?: string
  ): NonDestructiveMergeResult {
    const effectiveHouseholdId =
      householdId && householdId.trim().length > 0 ? householdId : localVault.householdId;
    const executedExplicitDeletes: string[] = [];

    const mergedTombstones: Record<string, LocalTombstone> = { ...localVault.tombstones };
    for (const entry of cloudBundle.deleteRegister ?? []) {
      if (!entry.entityType.trim() || !entry.entityId.trim()) continue;
      const key = CloudDeleteEntry.entryId(entry.entityType, entry.entityId);
      const isLocallyRevivedPending =
        entry.entityType === CloudDeleteEntry.TYPE_CHILD
          ? localVault.pendingChildUpserts.has(entry.entityId)
          : entry.entityType === CloudDeleteEntry.TYPE_ROUTINE
            ? localVault.pendingRoutineUpserts.has(entry.entityId)
            : entry.entityType === CloudDeleteEntry.TYPE_ICON
              ? localVault.pendingIconUpserts.has(entry.entityId)
              : false;
      if (isLocallyRevivedPending) continue;

      const existing = mergedTombstones[key];
      mergedTombstones[key] = {
        entityType: entry.entityType,
        entityId: entry.entityId,
        deletedAtEpochMillis: Math.max(
          existing?.deletedAtEpochMillis ?? 0,
          entry.deletedAtEpochMillis
        ),
        deletedByUid: entry.deletedByUid || existing?.deletedByUid || "",
        pendingCloudSync: false
      };
    }

    // Restored on another phone: the server dropped the tombstone and has the item again
    if (cloudBundle.deleteRegister) {
      const registered = new Set(
        cloudBundle.deleteRegister.map((e) => CloudDeleteEntry.entryId(e.entityType, e.entityId))
      );
      const inCloud = new Set([
        ...(cloudBundle.children ?? []).map((c) =>
          CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_CHILD, c.id)
        ),
        ...(cloudBundle.routines ?? []).map((r) =>
          CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ROUTINE, r.id)
        ),
        ...(cloudBundle.customIcons ?? []).map((i) =>
          CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ICON, i.id)
        )
      ]);
      for (const [key, tombstone] of Object.entries(mergedTombstones)) {
        if (tombstone.pendingCloudSync !== true && !registered.has(key) && inCloud.has(key)) {
          delete mergedTombstones[key];
        }
      }
    }

    const protectedMissingChildIds: string[] = [];
    const mergedChildren = mergeChildren(
      localVault.children,
      cloudBundle.children,
      mergedTombstones,
      localVault.pendingChildUpserts,
      protectedMissingChildIds,
      executedExplicitDeletes
    );

    const protectedMissingRoutineIds: string[] = [];
    const mergedRoutines = mergeRoutines(
      localVault.routines,
      cloudBundle.routines,
      mergedTombstones,
      localVault.pendingRoutineUpserts,
      protectedMissingRoutineIds,
      executedExplicitDeletes
    );

    const protectedMissingIconIds: string[] = [];
    const mergedIcons = mergeIcons(
      localVault.customIcons,
      cloudBundle.customIcons,
      mergedTombstones,
      localVault.pendingIconUpserts,
      protectedMissingIconIds,
      executedExplicitDeletes
    );

    const nextPendingChildren = new Set(
      Array.from(localVault.pendingChildUpserts).filter(
        (id) => !(CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_CHILD, id) in mergedTombstones)
      )
    );
    const nextPendingRoutines = new Set(
      Array.from(localVault.pendingRoutineUpserts).filter(
        (id) => !(CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ROUTINE, id) in mergedTombstones)
      )
    );
    const nextPendingIcons = new Set(
      Array.from(localVault.pendingIconUpserts).filter(
        (id) => !(CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ICON, id) in mergedTombstones)
      )
    );

    return {
      mergedVault: {
        ...localVault,
        householdId: effectiveHouseholdId,
        children: mergedChildren,
        routines: mergedRoutines,
        customIcons: mergedIcons,
        tombstones: mergedTombstones,
        pendingChildUpserts: nextPendingChildren,
        pendingRoutineUpserts: nextPendingRoutines,
        pendingIconUpserts: nextPendingIcons
      },
      protectedMissingChildIds,
      protectedMissingRoutineIds,
      protectedMissingIconIds,
      executedExplicitDeletes,
      totalProtectedItems:
        protectedMissingChildIds.length +
        protectedMissingRoutineIds.length +
        protectedMissingIconIds.length
    };
  },

  mergeLocalModeBundle(
    localVault: CloudVaultSnapshot,
    localBundle: RoutineBackupBundle,
    options?: {
      reviveTombstones?: boolean;
      preferImportedMetadata?: boolean;
    }
  ): CloudVaultSnapshot {
    const reviveTombstones = options?.reviveTombstones ?? false;
    const preferImportedMetadata = options?.preferImportedMetadata ?? false;

    const nextPendingChildren = new Set(localVault.pendingChildUpserts);
    const nextPendingRoutines = new Set(localVault.pendingRoutineUpserts);
    const nextPendingIcons = new Set(localVault.pendingIconUpserts);
    const nextTombstones = reviveTombstones
      ? { ...localVault.tombstones }
      : localVault.tombstones;

    const childMap = new Map(localVault.children.map((c) => [c.id, c]));
    const hasRealVaultChildren = localVault.children.some(
      (c) => !BackupMergePlanner.isUntouchedDefaultChild(c)
    );
    for (const localChild of localBundle.children) {
      if (localChild.id.trim().length === 0) continue;
      const key = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_CHILD, localChild.id);
      if (key in nextTombstones) {
        if (!reviveTombstones) continue;
        delete nextTombstones[key];
      }
      if (BackupMergePlanner.isUntouchedDefaultChild(localChild) && hasRealVaultChildren) continue;

      const existing = childMap.get(localChild.id);
      if (!existing) {
        childMap.set(localChild.id, localChild);
        nextPendingChildren.add(localChild.id);
      } else {
        const useImportedMeta =
          preferImportedMetadata ||
          (BackupMergePlanner.isUntouchedDefaultChild(existing) &&
            !BackupMergePlanner.isUntouchedDefaultChild(localChild));
        const { merged, cloudNeedsProgressUpdate } =
          NonDestructiveSyncMerger.mergeChildProgressMonotonically(
            localChild,
            existing,
            useImportedMeta
          );
        childMap.set(localChild.id, merged);
        if (cloudNeedsProgressUpdate || childChanged(merged, existing)) {
          nextPendingChildren.add(localChild.id);
        }
      }
    }

    const routineMap = new Map(localVault.routines.map((r) => [r.id, r]));
    for (const localRoutine of localBundle.routines) {
      if (
        localRoutine.id.trim().length === 0 ||
        localRoutine.title.trim().length === 0 ||
        localRoutine.segments.length === 0
      ) {
        continue;
      }
      const key = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ROUTINE, localRoutine.id);
      if (key in nextTombstones) {
        if (!reviveTombstones) continue;
        delete nextTombstones[key];
      }

      const existing = routineMap.get(localRoutine.id);
      if (!existing) {
        routineMap.set(localRoutine.id, localRoutine);
        nextPendingRoutines.add(localRoutine.id);
      } else {
        const { merged, cloudNeedsProgressUpdate } =
          NonDestructiveSyncMerger.mergeRoutineProgressMonotonically(
            localRoutine,
            existing,
            preferImportedMetadata
          );
        routineMap.set(localRoutine.id, merged);
        if (cloudNeedsProgressUpdate || preferImportedMetadata) {
          nextPendingRoutines.add(localRoutine.id);
        }
      }
    }

    const iconMap = new Map(localVault.customIcons.map((i) => [i.id, i]));
    for (const localIcon of localBundle.customIcons) {
      if (localIcon.id.trim().length === 0 || !hasValidIconPayload(localIcon)) continue;
      const key = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ICON, localIcon.id);
      if (key in nextTombstones) {
        if (!reviveTombstones) continue;
        delete nextTombstones[key];
      }
      const existingIcon = iconMap.get(localIcon.id);
      if (!existingIcon) {
        iconMap.set(localIcon.id, localIcon);
        nextPendingIcons.add(localIcon.id);
      } else if (
        preferImportedMetadata &&
        (existingIcon.label !== localIcon.label ||
          existingIcon.strokesData !== localIcon.strokesData ||
          existingIcon.iconType !== localIcon.iconType ||
          existingIcon.storagePath !== localIcon.storagePath)
      ) {
        iconMap.set(localIcon.id, localIcon);
        nextPendingIcons.add(localIcon.id);
      }
    }

    return {
      ...localVault,
      children: sortChildren(Array.from(childMap.values())),
      routines: sortRoutines(Array.from(routineMap.values())),
      customIcons: Array.from(iconMap.values()),
      tombstones: nextTombstones,
      pendingChildUpserts: nextPendingChildren,
      pendingRoutineUpserts: nextPendingRoutines,
      pendingIconUpserts: nextPendingIcons
    };
  }
} as const;

/**
 * Pure synchronization policy for multi-device Live Routine Sync:
 * - Server-anchored epoch conversion (eliminating client wall-clock skew)
 * - Strictly monotonic epoch watermark & runId causal comparison
 * - Terminal lock & non-clobbering conflict resolution
 */
export const LiveTimerSyncPolicy = {
  MAX_ACCEPTABLE_CALIBRATION_RTT_MS: 5_000,
  CLOCK_CALIBRATION_STALE_MS: 5 * 60_000,

  createRunId(): string {
    return `run_${generateHex16()}`;
  },

  computeNextWatermark(serverNowMillis: number, previousWatermark: number): number {
    return Math.max(Math.trunc(serverNowMillis), Math.trunc(previousWatermark) + 1, 1);
  },

  computeClockOffsetFromRtt(
    beforeLocalMs: number,
    afterLocalMs: number,
    serverTimestampMs: number,
    rttMs: number
  ): number | null {
    if (serverTimestampMs <= 0) return null;
    if (rttMs < 0 || rttMs > LiveTimerSyncPolicy.MAX_ACCEPTABLE_CALIBRATION_RTT_MS) return null;
    const midpointLocalMs = beforeLocalMs + Math.trunc((afterLocalMs - beforeLocalMs) / 2);
    return serverTimestampMs - midpointLocalMs;
  },

  /**
   * Returns positive if `a` wins, negative if `b` wins, 0 if identical.
   */
  compareSessions(a: LiveRoutineSession, b: LiveRoutineSession): number {
    const bothHaveWatermark = a.watermarkEpochMillis > 0 && b.watermarkEpochMillis > 0;
    const differentKnownRuns =
      a.runId.trim().length > 0 && b.runId.trim().length > 0 && a.runId !== b.runId;

    if (bothHaveWatermark) {
      const wmCmp = a.watermarkEpochMillis - b.watermarkEpochMillis;
      if (wmCmp !== 0) return wmCmp;
      if (differentKnownRuns) {
        const startCmp = a.routineStartEpochMillis - b.routineStartEpochMillis;
        if (startCmp !== 0) return startCmp;
      }
      const revCmp = a.revision - b.revision;
      if (revCmp !== 0) return revCmp;
      const updCmp = (a.serverUpdatedAtMillis ?? 0) - (b.serverUpdatedAtMillis ?? 0);
      if (updCmp !== 0) return updCmp;
      return compareStrings(a.updatedByDeviceId, b.updatedByDeviceId);
    }

    if (
      a.routineStartEpochMillis !== b.routineStartEpochMillis &&
      a.routineStartEpochMillis > 0 &&
      b.routineStartEpochMillis > 0 &&
      (differentKnownRuns || a.routineStartEpochMillis > b.routineStartEpochMillis)
    ) {
      return a.routineStartEpochMillis - b.routineStartEpochMillis;
    }

    const revCmp = a.revision - b.revision;
    if (revCmp !== 0) return revCmp;
    const updCmp = (a.serverUpdatedAtMillis ?? 0) - (b.serverUpdatedAtMillis ?? 0);
    if (updCmp !== 0) return updCmp;
    return compareStrings(a.updatedByDeviceId, b.updatedByDeviceId);
  },

  shouldAdoptRemoteSession(
    local: LiveRoutineSession | null | undefined,
    remote: LiveRoutineSession | null | undefined
  ): boolean {
    if (!remote) return false;
    if (!local) return true;
    return LiveTimerSyncPolicy.compareSessions(remote, local) > 0;
  },

  shouldDropStaleWriteOnConflict(
    localSession: LiveRoutineSession,
    serverSession: LiveRoutineSession
  ): boolean {
    if (serverSession.status === "finished") {
      const isNewRun =
        localSession.status !== "running"
          ? false
          : localSession.runId.trim().length > 0 && serverSession.runId.trim().length > 0
            ? localSession.runId !== serverSession.runId &&
              (localSession.watermarkEpochMillis === 0 ||
                serverSession.watermarkEpochMillis === 0 ||
                localSession.watermarkEpochMillis > serverSession.watermarkEpochMillis)
            : localSession.routineStartEpochMillis > serverSession.routineStartEpochMillis;
      if (!isNewRun) return true;
    }

    if (localSession.watermarkEpochMillis > 0 && serverSession.watermarkEpochMillis > 0) {
      return LiveTimerSyncPolicy.compareSessions(localSession, serverSession) <= 0;
    }

    const sameOrOlderRun =
      localSession.routineStartEpochMillis <= serverSession.routineStartEpochMillis;
    return sameOrOlderRun && localSession.revision < serverSession.revision;
  },

  /**
   * Resolves a running session's segment end timestamp into this receiver's local clock.
   * `localClockOffsetMillis` follows `T_server - T_local`.
   */
  resolveLocalSegmentEndEpochMillis(
    session: LiveRoutineSession,
    localClockOffsetMillis: number
  ): number {
    const rawEnd = session.segmentEndEpochMillis;
    if (rawEnd <= 0) return rawEnd;

    if (session.serverClockCalibrated) {
      return rawEnd - localClockOffsetMillis;
    }

    const publishedAt = session.publishedAtClientEpochMillis ?? 0;
    const serverUpdatedAt = session.serverUpdatedAtMillis ?? 0;
    if (publishedAt > 0 && serverUpdatedAt > 0) {
      const durationFromPublishMs = rawEnd - publishedAt;
      const derivedServerEnd = serverUpdatedAt + durationFromPublishMs;
      return derivedServerEnd - localClockOffsetMillis;
    }

    return rawEnd;
  },

  resolveLocalTargetEpochMillis(
    session: LiveRoutineSession,
    localClockOffsetMillis: number
  ): number | null {
    const rawTarget = session.effectiveTargetEpochMillis;
    if (rawTarget <= 0) return null;

    if (session.serverClockCalibrated) {
      return rawTarget - localClockOffsetMillis;
    }

    const publishedAt = session.publishedAtClientEpochMillis ?? 0;
    const serverUpdatedAt = session.serverUpdatedAtMillis ?? 0;
    if (publishedAt > 0 && serverUpdatedAt > 0) {
      const deltaFromPublish = rawTarget - publishedAt;
      const derivedServerTarget = serverUpdatedAt + deltaFromPublish;
      return derivedServerTarget - localClockOffsetMillis;
    }

    return rawTarget;
  }
} as const;
