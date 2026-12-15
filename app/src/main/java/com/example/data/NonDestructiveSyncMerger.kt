package com.example.data

/**
 * Partial or full cloud snapshot arriving from Firestore listeners or `Sync Now` server reads.
 * Any `null` list means that collection was not part of this particular emission.
 */
data class CloudSnapshotBundle(
    val children: List<ChildProfile>? = null,
    val routines: List<Routine>? = null,
    val customIcons: List<CustomSketchIcon>? = null,
    val deleteRegister: List<CloudDeleteEntry>? = null
)

/**
 * Result of a non-destructive merge between the local durable vault and a cloud snapshot.
 */
data class NonDestructiveMergeResult(
    val mergedVault: CloudVaultSnapshot,
    val protectedMissingChildIds: List<String> = emptyList(),
    val protectedMissingRoutineIds: List<String> = emptyList(),
    val protectedMissingIconIds: List<String> = emptyList(),
    val childrenNeedingProgressPush: List<ChildProfile> = emptyList(),
    val routinesNeedingProgressPush: List<Routine> = emptyList(),
    val executedExplicitDeletes: List<String> = emptyList()
) {
    val totalProtectedItems: Int
        get() = protectedMissingChildIds.size + protectedMissingRoutineIds.size + protectedMissingIconIds.size
}

/**
 * Pure, deterministic non-destructive sync merge engine.
 *
 * Core safety invariants:
 * 1. **Non-destructive by default**: Items present locally that are missing from a cloud snapshot
 *    are NEVER deleted unless an explicit delete entry exists in the Cloud Delete Register
 *    (`/households/{hhId}/deleteRegister`) or was explicitly issued locally by the user.
 * 2. **Monotonic progress protection**: Child Growing Tree completions and routine completions
 *    (including per-child counts) NEVER decrease when merging a stale or reset cloud snapshot.
 * 3. **Drawing & content preservation**: Valid local custom drawings (`strokesData`) and pending
 *    local edits are never wiped or overwritten by empty/missing remote snapshots.
 */
object NonDestructiveSyncMerger {

    fun merge(
        localVault: CloudVaultSnapshot,
        cloudBundle: CloudSnapshotBundle,
        householdId: String? = null
    ): NonDestructiveMergeResult {
        val effectiveHouseholdId = householdId?.takeIf { it.isNotBlank() } ?: localVault.householdId
        val executedDeletes = mutableListOf<String>()

        // 1. Merge explicit tombstones from the Cloud Delete Register
        val mergedTombstones = localVault.tombstones.toMutableMap()
        val incomingCloudTombstones = cloudBundle.deleteRegister.orEmpty()
        for (entry in incomingCloudTombstones) {
            if (entry.entityType.isBlank() || entry.entityId.isBlank()) continue
            val key = CloudDeleteEntry.entryId(entry.entityType, entry.entityId)
            val isLocallyRevivedPending = when (entry.entityType) {
                CloudDeleteEntry.TYPE_CHILD -> entry.entityId in localVault.pendingChildUpserts
                CloudDeleteEntry.TYPE_ROUTINE -> entry.entityId in localVault.pendingRoutineUpserts
                CloudDeleteEntry.TYPE_ICON -> entry.entityId in localVault.pendingIconUpserts
                else -> false
            }
            if (isLocallyRevivedPending) {
                // Local user explicitly revived/re-imported this ID; do not let an older cloud tombstone delete it
                continue
            }
            val existing = mergedTombstones[key]
            mergedTombstones[key] = LocalTombstone(
                entityType = entry.entityType,
                entityId = entry.entityId,
                deletedAtEpochMillis = maxOf(existing?.deletedAtEpochMillis ?: 0L, entry.deletedAtEpochMillis),
                deletedByUid = entry.deletedByUid.ifBlank { existing?.deletedByUid.orEmpty() },
                pendingCloudSync = false
            )
        }

        // 2. Non-destructive merge for Children + Monotonic Growing Tree progress
        val protectedMissingChildIds = mutableListOf<String>()
        val childrenNeedingProgressPush = mutableListOf<ChildProfile>()
        val mergedChildren = mergeChildren(
            localChildren = localVault.children,
            cloudChildren = cloudBundle.children,
            tombstones = mergedTombstones,
            pendingUpserts = localVault.pendingChildUpserts,
            protectedMissingOut = protectedMissingChildIds,
            needingProgressPushOut = childrenNeedingProgressPush,
            executedDeletesOut = executedDeletes
        )

        // 3. Non-destructive merge for Routines + Monotonic routine completions
        val protectedMissingRoutineIds = mutableListOf<String>()
        val routinesNeedingProgressPush = mutableListOf<Routine>()
        val mergedRoutines = mergeRoutines(
            localRoutines = localVault.routines,
            cloudRoutines = cloudBundle.routines,
            tombstones = mergedTombstones,
            pendingUpserts = localVault.pendingRoutineUpserts,
            protectedMissingOut = protectedMissingRoutineIds,
            needingProgressPushOut = routinesNeedingProgressPush,
            executedDeletesOut = executedDeletes
        )

        // 4. Non-destructive merge for Custom Drawings / Icons
        val protectedMissingIconIds = mutableListOf<String>()
        val mergedIcons = mergeIcons(
            localIcons = localVault.customIcons,
            cloudIcons = cloudBundle.customIcons,
            tombstones = mergedTombstones,
            pendingUpserts = localVault.pendingIconUpserts,
            protectedMissingOut = protectedMissingIconIds,
            executedDeletesOut = executedDeletes
        )

        // Remove any pending upserts for items explicitly deleted via cloud register
        val nextPendingChildren = localVault.pendingChildUpserts.filterNot { id ->
            CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_CHILD, id) in mergedTombstones
        }.toSet()
        val nextPendingRoutines = localVault.pendingRoutineUpserts.filterNot { id ->
            CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ROUTINE, id) in mergedTombstones
        }.toSet()
        val nextPendingIcons = localVault.pendingIconUpserts.filterNot { id ->
            CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ICON, id) in mergedTombstones
        }.toSet()

        return NonDestructiveMergeResult(
            mergedVault = localVault.copy(
                householdId = effectiveHouseholdId,
                children = mergedChildren,
                routines = mergedRoutines,
                customIcons = mergedIcons,
                tombstones = mergedTombstones,
                pendingChildUpserts = nextPendingChildren,
                pendingRoutineUpserts = nextPendingRoutines,
                pendingIconUpserts = nextPendingIcons
            ),
            protectedMissingChildIds = protectedMissingChildIds,
            protectedMissingRoutineIds = protectedMissingRoutineIds,
            protectedMissingIconIds = protectedMissingIconIds,
            childrenNeedingProgressPush = childrenNeedingProgressPush,
            routinesNeedingProgressPush = routinesNeedingProgressPush,
            executedExplicitDeletes = executedDeletes
        )
    }

    /**
     * Non-destructively absorbs data created in Local-Only Mode into the Cloud Vault when a user
     * signs in (even into an existing cloud household), preserving local routines, drawings,
     * children, and Growing Tree progress while respecting any explicit cloud tombstones.
     */
    fun mergeLocalModeBundle(
        localVault: CloudVaultSnapshot,
        localBundle: RoutineBackupBundle
    ): CloudVaultSnapshot {
        val nextPendingChildren = localVault.pendingChildUpserts.toMutableSet()
        val nextPendingRoutines = localVault.pendingRoutineUpserts.toMutableSet()
        val nextPendingIcons = localVault.pendingIconUpserts.toMutableSet()

        // Children: merge monotonically, skipping untouched default placeholder if vault already has real children
        val childMap = localVault.children.associateBy { it.id }.toMutableMap()
        val hasRealVaultChildren = localVault.children.any { !BackupMergePlanner.isUntouchedDefaultChild(it) }
        for (localChild in localBundle.children) {
            if (localChild.id.isBlank()) continue
            val key = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_CHILD, localChild.id)
            if (key in localVault.tombstones) continue
            if (BackupMergePlanner.isUntouchedDefaultChild(localChild) && hasRealVaultChildren) continue

            val existing = childMap[localChild.id]
            if (existing == null) {
                childMap[localChild.id] = localChild
                nextPendingChildren.add(localChild.id)
            } else {
                val (merged, localWasAhead) = mergeChildProgressMonotonically(
                    local = localChild,
                    cloud = existing,
                    useLocalMetadata = BackupMergePlanner.isUntouchedDefaultChild(existing) &&
                        !BackupMergePlanner.isUntouchedDefaultChild(localChild)
                )
                childMap[localChild.id] = merged
                if (localWasAhead || merged != existing) {
                    nextPendingChildren.add(localChild.id)
                }
            }
        }

        // Routines: union by ID, preserving monotonic completions
        val routineMap = localVault.routines.associateBy { it.id }.toMutableMap()
        for (localRoutine in localBundle.routines) {
            if (localRoutine.id.isBlank() || localRoutine.title.isBlank() || localRoutine.segments.isEmpty()) continue
            val key = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ROUTINE, localRoutine.id)
            if (key in localVault.tombstones) continue

            val existing = routineMap[localRoutine.id]
            if (existing == null) {
                routineMap[localRoutine.id] = localRoutine
                nextPendingRoutines.add(localRoutine.id)
            } else {
                val (merged, localWasAhead) = mergeRoutineProgressMonotonically(
                    local = localRoutine,
                    cloud = existing,
                    useLocalMetadata = false
                )
                routineMap[localRoutine.id] = merged
                if (localWasAhead) {
                    nextPendingRoutines.add(localRoutine.id)
                }
            }
        }

        // Custom drawings: union by ID
        val iconMap = localVault.customIcons.associateBy { it.id }.toMutableMap()
        for (localIcon in localBundle.customIcons) {
            if (localIcon.id.isBlank() || localIcon.strokesData.isBlank()) continue
            val key = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ICON, localIcon.id)
            if (key in localVault.tombstones) continue
            if (localIcon.id !in iconMap) {
                iconMap[localIcon.id] = localIcon
                nextPendingIcons.add(localIcon.id)
            }
        }

        return localVault.copy(
            children = childMap.values.sortedWith(compareBy<ChildProfile> { it.sortOrder }.thenBy { it.name.lowercase() }),
            routines = routineMap.values.sortedWith(compareBy<Routine> { it.sortOrder }.thenBy { it.title.lowercase() }),
            customIcons = iconMap.values.toList(),
            pendingChildUpserts = nextPendingChildren,
            pendingRoutineUpserts = nextPendingRoutines,
            pendingIconUpserts = nextPendingIcons
        )
    }

    /**
     * Merges a local and cloud `ChildProfile` monotonically so progress NEVER decreases and
     * satisfies Firestore's monotonic update invariant:
     * `mergedTotal >= cloudTotal`, `mergedOnTime >= cloudOnTime`,
     * `(mergedTotal - cloudTotal) >= (mergedOnTime - cloudOnTime)`.
     *
     * Returns `Pair(mergedChild, cloudNeedsProgressUpdate)`.
     */
    fun mergeChildProgressMonotonically(
        local: ChildProfile,
        cloud: ChildProfile,
        useLocalMetadata: Boolean
    ): Pair<ChildProfile, Boolean> {
        val localOn = local.onTimeCompletions.coerceIn(0, 100000)
        val localTot = local.totalCompletions.coerceIn(localOn, 100000)
        val cloudOn = cloud.onTimeCompletions.coerceIn(0, 100000)
        val cloudTot = cloud.totalCompletions.coerceIn(cloudOn, 100000)
        val localRev = local.progressRevision.coerceIn(0L, 100_000_000L)
        val cloudRev = cloud.progressRevision.coerceIn(0L, 100_000_000L)

        val base = if (useLocalMetadata) {
            cloud.copy(
                name = local.name.ifBlank { cloud.name },
                avatarIconKey = local.avatarIconKey.ifBlank { cloud.avatarIconKey },
                colorKey = local.colorKey.ifBlank { cloud.colorKey },
                sortOrder = local.sortOrder
            )
        } else {
            cloud
        }

        // Explicit parent star adjustments carry a strictly higher progressRevision:
        // - Higher local progressRevision wins (even if lower than cloud) and flags cloud push.
        // - Higher cloud progressRevision wins (allowing partner decreases/resets to propagate).
        // - Equal progressRevision keeps 100% existing monotonic maxOf protection against stale clouds!
        if (localRev > cloudRev) {
            val mergedHistory = com.example.domain.StarAdjustmentCodec.mergeHistories(
                local = local.starAdjustmentHistory,
                cloud = cloud.starAdjustmentHistory
            )
            val merged = base.copy(
                onTimeCompletions = localOn,
                totalCompletions = localTot,
                progressRevision = localRev,
                starAdjustmentHistory = mergedHistory
            )
            return merged to true
        }
        if (cloudRev > localRev) {
            val mergedHistory = com.example.domain.StarAdjustmentCodec.mergeHistories(
                local = cloud.starAdjustmentHistory,
                cloud = local.starAdjustmentHistory
            )
            val merged = base.copy(
                onTimeCompletions = cloudOn,
                totalCompletions = cloudTot,
                progressRevision = cloudRev,
                starAdjustmentHistory = mergedHistory
            )
            return merged to false
        }

        val mergedOn = maxOf(localOn, cloudOn)
        val deltaOnFromCloud = (mergedOn - cloudOn).coerceAtLeast(0)
        val deltaOnFromLocal = (mergedOn - localOn).coerceAtLeast(0)
        val mergedTot = maxOf(
            localTot + deltaOnFromLocal,
            cloudTot + deltaOnFromCloud,
            mergedOn
        ).coerceIn(mergedOn, 100000)
        val mergedHistory = com.example.domain.StarAdjustmentCodec.mergeHistories(
            local = local.starAdjustmentHistory,
            cloud = cloud.starAdjustmentHistory
        )

        val merged = base.copy(
            onTimeCompletions = mergedOn,
            totalCompletions = mergedTot,
            progressRevision = localRev,
            starAdjustmentHistory = mergedHistory
        )
        val cloudBehind = mergedOn > cloudOn || mergedTot > cloudTot
        return merged to cloudBehind
    }

    /**
     * Merges a local and cloud `Routine` monotonically on both top-level completion counters and
     * per-child completion maps so progress NEVER decreases during sync.
     *
     * Returns `Pair(mergedRoutine, cloudNeedsProgressUpdate)`.
     */
    fun mergeRoutineProgressMonotonically(
        local: Routine,
        cloud: Routine,
        useLocalMetadata: Boolean
    ): Pair<Routine, Boolean> {
        val localOn = local.onTimeCompletions.coerceIn(0, 100000)
        val localTot = local.totalCompletions.coerceIn(localOn, 100000)
        val cloudOn = cloud.onTimeCompletions.coerceIn(0, 100000)
        val cloudTot = cloud.totalCompletions.coerceIn(cloudOn, 100000)

        val mergedOn = maxOf(localOn, cloudOn)
        val deltaOnFromCloud = (mergedOn - cloudOn).coerceAtLeast(0)
        val deltaOnFromLocal = (mergedOn - localOn).coerceAtLeast(0)
        val mergedTot = maxOf(
            localTot + deltaOnFromLocal,
            cloudTot + deltaOnFromCloud,
            mergedOn
        ).coerceIn(mergedOn, 100000)

        val allChildIds = (local.childTotalCounts.keys + cloud.childTotalCounts.keys +
            local.childOnTimeCounts.keys + cloud.childOnTimeCounts.keys).distinct().take(20)
        val mergedChildOn = linkedMapOf<String, Int>()
        val mergedChildTot = linkedMapOf<String, Int>()
        var childMapCloudBehind = false

        for (cid in allChildIds) {
            val lOn = (local.childOnTimeCounts[cid] ?: 0).coerceIn(0, 100000)
            val lTot = (local.childTotalCounts[cid] ?: 0).coerceIn(lOn, 100000)
            val cOn = (cloud.childOnTimeCounts[cid] ?: 0).coerceIn(0, 100000)
            val cTot = (cloud.childTotalCounts[cid] ?: 0).coerceIn(cOn, 100000)

            val mOn = maxOf(lOn, cOn)
            val mTot = maxOf(lTot + (mOn - lOn), cTot + (mOn - cOn), mOn).coerceIn(mOn, 100000)
            if (mOn > 0 || cid in cloud.childOnTimeCounts || cid in local.childOnTimeCounts) {
                mergedChildOn[cid] = mOn
            }
            if (mTot > 0 || cid in cloud.childTotalCounts || cid in local.childTotalCounts) {
                mergedChildTot[cid] = mTot
            }
            if (mOn > cOn || mTot > cTot) {
                childMapCloudBehind = true
            }
        }

        val lastCompletedOnTime = when {
            localTot > cloudTot -> local.lastCompletedOnTime
            cloudTot > localTot -> cloud.lastCompletedOnTime
            else -> local.lastCompletedOnTime || cloud.lastCompletedOnTime
        }

        val base = if (useLocalMetadata) {
            cloud.copy(
                title = local.title.ifBlank { cloud.title },
                iconKey = local.iconKey.ifBlank { cloud.iconKey },
                themeKey = local.themeKey.ifBlank { cloud.themeKey },
                targetTimeEnabled = local.targetTimeEnabled,
                targetHour = local.targetHour,
                targetMinute = local.targetMinute,
                targetDays = ScheduleDays.normalize(local.targetDays),
                startReminderEnabled = local.startReminderEnabled,
                startReminderMinutesBefore = local.startReminderMinutesBefore.coerceIn(
                    Routine.USE_DEFAULT_REMINDER_MINUTES,
                    120
                ),
                sortOrder = local.sortOrder,
                oneTime = local.oneTime,
                assignedChildIds = local.assignedChildIds,
                segments = local.segments.ifEmpty { cloud.segments }
            )
        } else {
            // Protect against corrupted/empty remote segments overwriting valid local steps
            if (cloud.segments.isEmpty() && local.segments.isNotEmpty()) {
                cloud.copy(segments = local.segments)
            } else {
                cloud
            }
        }

        val merged = base.copy(
            onTimeCompletions = mergedOn,
            totalCompletions = mergedTot,
            lastCompletedOnTime = lastCompletedOnTime,
            childOnTimeCounts = mergedChildOn,
            childTotalCounts = mergedChildTot
        )
        val cloudBehind = mergedOn > cloudOn || mergedTot > cloudTot || childMapCloudBehind
        return merged to cloudBehind
    }

    private fun mergeChildren(
        localChildren: List<ChildProfile>,
        cloudChildren: List<ChildProfile>?,
        tombstones: Map<String, LocalTombstone>,
        pendingUpserts: Set<String>,
        protectedMissingOut: MutableList<String>,
        needingProgressPushOut: MutableList<ChildProfile>,
        executedDeletesOut: MutableList<String>
    ): List<ChildProfile> {
        if (cloudChildren == null) {
            val out = mutableListOf<ChildProfile>()
            for (local in localChildren) {
                val key = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_CHILD, local.id)
                if (key in tombstones && local.id !in pendingUpserts) {
                    executedDeletesOut.add(key)
                } else {
                    out.add(local)
                }
            }
            return out.sortedWith(compareBy<ChildProfile> { it.sortOrder }.thenBy { it.name.lowercase() })
        }

        val cloudById = cloudChildren.filter { it.id.isNotBlank() }.associateBy { it.id }
        val mergedById = linkedMapOf<String, ChildProfile>()

        for (local in localChildren) {
            if (local.id.isBlank()) continue
            val key = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_CHILD, local.id)
            if (key in tombstones && local.id !in pendingUpserts) {
                executedDeletesOut.add(key)
                continue
            }
            val cloud = cloudById[local.id]
            if (cloud != null) {
                val (merged, cloudBehind) = mergeChildProgressMonotonically(
                    local = local,
                    cloud = cloud,
                    useLocalMetadata = local.id in pendingUpserts
                )
                mergedById[merged.id] = merged
                if (cloudBehind) {
                    needingProgressPushOut.add(merged)
                }
            } else {
                // Missing from cloud WITHOUT an explicit delete tombstone -> PRESERVE locally!
                // Exception: an untouched 0-star default "Kiddo" placeholder when cloud already has real children
                val skipUntouchedPlaceholder = BackupMergePlanner.isUntouchedDefaultChild(local) &&
                    cloudById.isNotEmpty() &&
                    local.id !in pendingUpserts
                if (!skipUntouchedPlaceholder) {
                    mergedById[local.id] = local
                    protectedMissingOut.add(local.id)
                }
            }
        }

        for (cloud in cloudChildren) {
            if (cloud.id.isBlank() || cloud.id in mergedById) continue
            val key = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_CHILD, cloud.id)
            if (key in tombstones) continue
            mergedById[cloud.id] = cloud
        }

        return mergedById.values
            .sortedWith(compareBy<ChildProfile> { it.sortOrder }.thenBy { it.name.lowercase() })
    }

    private fun mergeRoutines(
        localRoutines: List<Routine>,
        cloudRoutines: List<Routine>?,
        tombstones: Map<String, LocalTombstone>,
        pendingUpserts: Set<String>,
        protectedMissingOut: MutableList<String>,
        needingProgressPushOut: MutableList<Routine>,
        executedDeletesOut: MutableList<String>
    ): List<Routine> {
        if (cloudRoutines == null) {
            val out = mutableListOf<Routine>()
            for (local in localRoutines) {
                val key = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ROUTINE, local.id)
                if (key in tombstones && local.id !in pendingUpserts) {
                    executedDeletesOut.add(key)
                } else {
                    out.add(local)
                }
            }
            return out.sortedWith(compareBy<Routine> { it.sortOrder }.thenBy { it.title.lowercase() })
        }

        val cloudById = cloudRoutines.filter { it.id.isNotBlank() }.associateBy { it.id }
        val mergedById = linkedMapOf<String, Routine>()

        for (local in localRoutines) {
            if (local.id.isBlank()) continue
            val key = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ROUTINE, local.id)
            if (key in tombstones && local.id !in pendingUpserts) {
                executedDeletesOut.add(key)
                continue
            }
            val cloud = cloudById[local.id]
            if (cloud != null) {
                val (merged, cloudBehind) = mergeRoutineProgressMonotonically(
                    local = local,
                    cloud = cloud,
                    useLocalMetadata = local.id in pendingUpserts
                )
                mergedById[merged.id] = merged
                if (cloudBehind) {
                    needingProgressPushOut.add(merged)
                }
            } else {
                // Missing from cloud WITHOUT an explicit delete tombstone -> PRESERVE locally!
                mergedById[local.id] = local
                protectedMissingOut.add(local.id)
            }
        }

        for (cloud in cloudRoutines) {
            if (cloud.id.isBlank() || cloud.id in mergedById) continue
            val key = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ROUTINE, cloud.id)
            if (key in tombstones) continue
            if (cloud.title.isNotBlank() && cloud.segments.isNotEmpty()) {
                mergedById[cloud.id] = cloud
            }
        }

        return mergedById.values
            .sortedWith(compareBy<Routine> { it.sortOrder }.thenBy { it.title.lowercase() })
    }

    private fun mergeIcons(
        localIcons: List<CustomSketchIcon>,
        cloudIcons: List<CustomSketchIcon>?,
        tombstones: Map<String, LocalTombstone>,
        pendingUpserts: Set<String>,
        protectedMissingOut: MutableList<String>,
        executedDeletesOut: MutableList<String>
    ): List<CustomSketchIcon> {
        if (cloudIcons == null) {
            val out = mutableListOf<CustomSketchIcon>()
            for (local in localIcons) {
                val key = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ICON, local.id)
                if (key in tombstones && local.id !in pendingUpserts) {
                    executedDeletesOut.add(key)
                } else {
                    out.add(local)
                }
            }
            return out
        }

        val cloudById = cloudIcons.filter { it.id.isNotBlank() }.associateBy { it.id }
        val mergedById = linkedMapOf<String, CustomSketchIcon>()

        for (local in localIcons) {
            if (local.id.isBlank()) continue
            val key = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ICON, local.id)
            if (key in tombstones && local.id !in pendingUpserts) {
                executedDeletesOut.add(key)
                continue
            }
            val cloud = cloudById[local.id]
            if (cloud != null) {
                mergedById[local.id] = when {
                    local.id in pendingUpserts -> local
                    cloud.strokesData.isNotBlank() -> cloud
                    else -> local
                }
            } else {
                // Missing from cloud WITHOUT an explicit delete tombstone -> PRESERVE locally!
                mergedById[local.id] = local
                protectedMissingOut.add(local.id)
            }
        }

        for (cloud in cloudIcons) {
            if (cloud.id.isBlank() || cloud.id in mergedById) continue
            val key = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ICON, cloud.id)
            if (key in tombstones) continue
            if (cloud.strokesData.isNotBlank()) {
                mergedById[cloud.id] = cloud
            }
        }

        return mergedById.values.toList()
    }
}
