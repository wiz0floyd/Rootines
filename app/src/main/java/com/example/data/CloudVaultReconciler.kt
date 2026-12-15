package com.example.data

import android.content.Context
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

internal data class VaultReconcileResult(
    val updatedVault: CloudVaultSnapshot,
    val protectedMissingCount: Int,
    val healedItemCount: Int,
    val pushedProgressCount: Int,
    val replayedDeleteCount: Int,
    val executedCloudDeleteCount: Int,
    val hadProgressPushFailures: Boolean = false
)

/**
 * Reconciles the durable on-device `CloudLocalVault` with authoritative Cloud Firestore state
 * strictly non-destructively:
 * - Applies explicit deletes ONLY when present in `/households/{hhId}/deleteRegister`.
 * - Replays pending local explicit deletes to the Cloud Delete Register.
 * - Heals/re-uploads locally preserved children, routines, drawings, and higher monotonic progress
 *   that are missing from the cloud without an explicit delete tombstone.
 */
internal class CloudVaultReconciler(
    private val db: FirebaseFirestore,
    private val appContext: Context?
) {

    private val prefs by lazy {
        appContext?.applicationContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    /**
     * Absorbs data created in Local-Only Mode whenever `rootines_local_data.json` was modified
     * since this account last imported it, ensuring switching from Local Mode to an existing
     * cloud household never drops local routines, drawings, or Growing Tree stars.
     */
    fun absorbLocalModeDataIfModified(
        uid: String,
        currentVault: CloudVaultSnapshot
    ): Pair<CloudVaultSnapshot, Boolean> {
        val ctx = appContext ?: return currentVault to false
        val signature = LocalRoutineRepository.getLocalFileSignature(ctx) ?: return currentVault to false
        val lastMergedSig = prefs?.getString("$KEY_LOCAL_FILE_SIG_PREFIX$uid", null)
        if (lastMergedSig == signature) {
            return currentVault to false
        }
        val localBundle = LocalRoutineRepository.readLocalDataIfPresent(ctx) ?: return currentVault to false
        val merged = NonDestructiveSyncMerger.mergeLocalModeBundle(currentVault, localBundle)
        prefs?.edit()?.putString("$KEY_LOCAL_FILE_SIG_PREFIX$uid", signature)?.apply()
        SyncDiagnosticsLogger.info(
            category = SyncLogCategory.BOOTSTRAP,
            action = "local_mode_absorbed",
            message = "Non-destructively absorbed local-mode data (children=${localBundle.children.size}, routines=${localBundle.routines.size}, icons=${localBundle.customIcons.size})"
        )
        return merged to true
    }

    suspend fun reconcileWithServer(
        uid: String,
        householdId: String,
        members: List<String>,
        currentVault: CloudVaultSnapshot,
        serverChildren: List<ChildProfile>,
        serverRoutines: List<Routine>,
        serverIcons: List<CustomSketchIcon>,
        serverDeleteRegister: List<CloudDeleteEntry>,
        knownIconIds: MutableSet<String>,
        knownDeleteRegisterIds: MutableSet<String>
    ): VaultReconcileResult {
        val hhRef = db.collection("households").document(householdId)
        val serverDeleteById = serverDeleteRegister.associateBy { entry ->
            entry.id.ifBlank { CloudDeleteEntry.entryId(entry.entityType, entry.entityId) }
        }
        knownDeleteRegisterIds.clear()
        knownDeleteRegisterIds.addAll(serverDeleteById.keys)

        val serverChildIds = serverChildren.map { it.id }.filter { it.isNotBlank() }.toSet()
        val serverRoutineIds = serverRoutines.map { it.id }.filter { it.isNotBlank() }.toSet()
        val serverIconIds = serverIcons.map { it.id }.filter { it.isNotBlank() }.toSet()

        // 1. Perform pure non-destructive merge with authoritative cloud deleteRegister first
        val mergeResult = NonDestructiveSyncMerger.merge(
            localVault = currentVault,
            cloudBundle = CloudSnapshotBundle(
                children = serverChildren,
                routines = serverRoutines,
                customIcons = serverIcons,
                deleteRegister = serverDeleteRegister
            ),
            householdId = householdId
        )

        var workingVault = mergeResult.mergedVault
        val safeMembers = (members + uid).distinct().take(10)
        var replayedDeleteCount = 0
        var healedItemCount = 0
        var pushedProgressCount = 0
        var progressPushFailures = 0

        // 2. Replay any pending local explicit deletes to the Cloud Delete Register
        val updatedTombstones = workingVault.tombstones.toMutableMap()
        for ((entryId, tombstone) in workingVault.tombstones) {
            if (!tombstone.pendingCloudSync) continue
            try {
                val batch = db.batch()
                val regRef = hhRef.collection("deleteRegister").document(entryId)
                val existingEntry = serverDeleteById[entryId]
                if (existingEntry != null) {
                    val needsMemberSync = existingEntry.memberUids.toSet() != safeMembers.toSet()
                    batch.update(
                        regRef,
                        FirestorePayloadCodec.buildDeleteRegisterUpdatePayload(
                            deletedByUid = tombstone.deletedByUid.ifBlank { uid },
                            deletedAtEpochMillis = maxOf(tombstone.deletedAtEpochMillis, existingEntry.deletedAtEpochMillis),
                            memberUids = if (needsMemberSync) safeMembers else null
                        )
                    )
                } else {
                    batch.set(
                        regRef,
                        FirestorePayloadCodec.buildDeleteRegisterCreatePayload(
                            householdId = householdId,
                            memberUids = safeMembers,
                            entityType = tombstone.entityType,
                            entityId = tombstone.entityId,
                            deletedByUid = tombstone.deletedByUid.ifBlank { uid },
                            deletedAtEpochMillis = tombstone.deletedAtEpochMillis
                        )
                    )
                }
                when (tombstone.entityType) {
                    CloudDeleteEntry.TYPE_CHILD -> {
                        if (tombstone.entityId in serverChildIds) {
                            batch.delete(hhRef.collection("children").document(tombstone.entityId))
                        }
                        batch.update(
                            hhRef,
                            mapOf(
                                "childIds" to FieldValue.arrayRemove(tombstone.entityId),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                    CloudDeleteEntry.TYPE_ROUTINE -> {
                        if (tombstone.entityId in serverRoutineIds) {
                            batch.delete(hhRef.collection("routines").document(tombstone.entityId))
                        }
                        batch.update(
                            hhRef,
                            mapOf(
                                "routineIds" to FieldValue.arrayRemove(tombstone.entityId),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                    CloudDeleteEntry.TYPE_ICON -> {
                        if (tombstone.entityId in serverIconIds) {
                            batch.delete(hhRef.collection("customIcons").document(tombstone.entityId))
                        }
                        batch.update(
                            hhRef,
                            mapOf(
                                "iconIds" to FieldValue.arrayRemove(tombstone.entityId),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                }
                batch.commit().await()
                updatedTombstones[entryId] = tombstone.copy(pendingCloudSync = false)
                knownDeleteRegisterIds.add(entryId)
                replayedDeleteCount++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SyncDiagnosticsLogger.warn(
                    category = SyncLogCategory.SYNC,
                    action = "replay_delete_deferred",
                    message = "Deferred explicit delete replay for $entryId: ${e.message}",
                    path = "${hhRef.path}/deleteRegister/$entryId"
                )
            }
        }
        workingVault = workingVault.copy(tombstones = updatedTombstones)

        val remainingPendingChildren = workingVault.pendingChildUpserts.toMutableSet()
        val remainingPendingRoutines = workingVault.pendingRoutineUpserts.toMutableSet()
        val remainingPendingIcons = workingVault.pendingIconUpserts.toMutableSet()

        // 3. Heal missing local Children (no explicit delete in Cloud Delete Register) & push higher progress
        val childrenById = workingVault.children.associateBy { it.id }
        val childIdsToHeal = mergeResult.protectedMissingChildIds.filter { it in childrenById }
        for (childId in childIdsToHeal) {
            val child = childrenById.getValue(childId)
            val validId = isValidDocId(child.id, maxLen = 64)
            if (!validId) continue
            try {
                val entryId = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_CHILD, child.id)
                val batch = db.batch()
                batch.set(
                    hhRef.collection("children").document(child.id),
                    FirestorePayloadCodec.buildChildCreatePayload(householdId, safeMembers, child)
                )
                batch.update(
                    hhRef,
                    mapOf(
                        "childIds" to FieldValue.arrayUnion(child.id),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                if (entryId in serverDeleteById && child.id in remainingPendingChildren) {
                    batch.delete(hhRef.collection("deleteRegister").document(entryId))
                    knownDeleteRegisterIds.remove(entryId)
                }
                batch.commit().await()
                remainingPendingChildren.remove(child.id)
                healedItemCount++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SyncDiagnosticsLogger.warn(
                    category = SyncLogCategory.SYNC,
                    action = "heal_child_deferred",
                    message = "Could not heal child ${child.id} to cloud yet (still safe locally): ${e.message}",
                    path = "${hhRef.path}/children/${child.id}"
                )
            }
        }

        val serverChildrenById = serverChildren.associateBy { it.id }
        val childProgressIds = mergeResult.childrenNeedingProgressPush.map { it.id }.toSet()
        val existingChildrenToPush = (childProgressIds + remainingPendingChildren)
            .filter { it in serverChildIds && it in childrenById }
        for (childId in existingChildrenToPush) {
            val child = childrenById.getValue(childId)
            val serverRev = serverChildrenById[childId]?.progressRevision ?: 0L
            val payload = if (child.progressRevision > serverRev) {
                FirestorePayloadCodec.buildChildAdjustmentPayload(child)
            } else {
                FirestorePayloadCodec.buildChildRestorePayload(child)
            }
            try {
                hhRef.collection("children").document(childId)
                    .update(payload)
                    .await()
                remainingPendingChildren.remove(childId)
                pushedProgressCount++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                progressPushFailures++
                SyncDiagnosticsLogger.warn(
                    category = SyncLogCategory.SYNC,
                    action = "push_child_progress_deferred",
                    message = "Could not reconcile child $childId progress yet (safe locally): ${e.message}",
                    path = "${hhRef.path}/children/$childId"
                )
            }
        }

        // 4. Heal missing local Routines (no explicit delete in Cloud Delete Register) & push edits/progress
        val routinesById = workingVault.routines.associateBy { it.id }
        val routineIdsToHeal = mergeResult.protectedMissingRoutineIds.filter { it in routinesById }
        for (routineId in routineIdsToHeal) {
            val routine = routinesById.getValue(routineId)
            if (!isValidDocId(routine.id, maxLen = 128) || routine.title.isBlank() || routine.segments.isEmpty()) {
                continue
            }
            try {
                val entryId = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ROUTINE, routine.id)
                val batch = db.batch()
                batch.set(
                    hhRef.collection("routines").document(routine.id),
                    FirestorePayloadCodec.buildRoutineCreatePayload(
                        householdId = householdId,
                        memberUids = safeMembers,
                        uid = uid,
                        routine = routine,
                        preserveCompletions = true
                    )
                )
                batch.update(
                    hhRef,
                    mapOf(
                        "routineIds" to FieldValue.arrayUnion(routine.id),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                if (entryId in serverDeleteById && routine.id in remainingPendingRoutines) {
                    batch.delete(hhRef.collection("deleteRegister").document(entryId))
                    knownDeleteRegisterIds.remove(entryId)
                }
                batch.commit().await()
                remainingPendingRoutines.remove(routine.id)
                healedItemCount++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SyncDiagnosticsLogger.warn(
                    category = SyncLogCategory.SYNC,
                    action = "heal_routine_deferred",
                    message = "Could not heal routine ${routine.id} to cloud yet (still safe locally): ${e.message}",
                    path = "${hhRef.path}/routines/${routine.id}"
                )
            }
        }

        // Push pending definition edits for routines already on server
        for (routineId in remainingPendingRoutines.toList()) {
            if (routineId !in serverRoutineIds) continue
            val routine = routinesById[routineId] ?: continue
            if (routine.title.isBlank() || routine.segments.isEmpty()) continue
            try {
                hhRef.collection("routines").document(routineId)
                    .update(FirestorePayloadCodec.buildRoutineUpdatePayload(routine))
                    .await()
                remainingPendingRoutines.remove(routineId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SyncDiagnosticsLogger.warn(
                    category = SyncLogCategory.SYNC,
                    action = "push_routine_edit_deferred",
                    message = "Could not push pending edit for routine $routineId: ${e.message}",
                    path = "${hhRef.path}/routines/$routineId"
                )
            }
        }

        // Push monotonic routine completions where local progress exceeds cloud progress
        for (routine in mergeResult.routinesNeedingProgressPush) {
            if (routine.id !in serverRoutineIds) continue
            try {
                hhRef.collection("routines").document(routine.id)
                    .update(FirestorePayloadCodec.buildRoutineProgressRestorePayload(routine))
                    .await()
                pushedProgressCount++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                progressPushFailures++
                SyncDiagnosticsLogger.warn(
                    category = SyncLogCategory.SYNC,
                    action = "push_routine_progress_deferred",
                    message = "Could not reconcile routine ${routine.id} completions yet (safe locally): ${e.message}",
                    path = "${hhRef.path}/routines/${routine.id}"
                )
            }
        }

        // 5. Heal missing local Custom Drawings (no explicit delete in Cloud Delete Register) & push pending edits
        val iconsById = workingVault.customIcons.associateBy { it.id }
        val iconIdsToHeal = mergeResult.protectedMissingIconIds.filter { it in iconsById }
        for (iconId in iconIdsToHeal) {
            val icon = iconsById.getValue(iconId)
            if (!isValidDocId(icon.id, maxLen = 30) || icon.strokesData.isBlank()) continue
            try {
                val entryId = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ICON, icon.id)
                val batch = db.batch()
                batch.set(
                    hhRef.collection("customIcons").document(icon.id),
                    mapOf(
                        "householdId" to householdId,
                        "memberUids" to safeMembers,
                        "userId" to uid,
                        "label" to icon.label.trim().ifBlank { "My Drawing" }.take(30),
                        "strokesData" to icon.strokesData.take(SketchStrokeCodec.MAX_ENCODED_LENGTH),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.update(
                    hhRef,
                    mapOf(
                        "iconIds" to FieldValue.arrayUnion(icon.id),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                if (entryId in serverDeleteById && icon.id in remainingPendingIcons) {
                    batch.delete(hhRef.collection("deleteRegister").document(entryId))
                    knownDeleteRegisterIds.remove(entryId)
                }
                batch.commit().await()
                knownIconIds.add(icon.id)
                remainingPendingIcons.remove(icon.id)
                healedItemCount++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SyncDiagnosticsLogger.warn(
                    category = SyncLogCategory.SYNC,
                    action = "heal_icon_deferred",
                    message = "Could not heal drawing ${icon.id} to cloud yet (still safe locally): ${e.message}",
                    path = "${hhRef.path}/customIcons/${icon.id}"
                )
            }
        }

        for (iconId in remainingPendingIcons.toList()) {
            if (iconId !in serverIconIds) continue
            val icon = iconsById[iconId] ?: continue
            if (icon.strokesData.isBlank()) continue
            try {
                hhRef.collection("customIcons").document(iconId)
                    .update(
                        mapOf(
                            "label" to icon.label.trim().ifBlank { "My Drawing" }.take(30),
                            "strokesData" to icon.strokesData.take(SketchStrokeCodec.MAX_ENCODED_LENGTH),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    .await()
                remainingPendingIcons.remove(iconId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SyncDiagnosticsLogger.warn(
                    category = SyncLogCategory.SYNC,
                    action = "push_icon_edit_deferred",
                    message = "Could not push drawing $iconId edit: ${e.message}",
                    path = "${hhRef.path}/customIcons/$iconId"
                )
            }
        }

        val finalVault = workingVault.copy(
            pendingChildUpserts = remainingPendingChildren,
            pendingRoutineUpserts = remainingPendingRoutines,
            pendingIconUpserts = remainingPendingIcons
        )

        val unresolvedProtected = (mergeResult.totalProtectedItems - healedItemCount).coerceAtLeast(0)
        if (healedItemCount > 0 || pushedProgressCount > 0 || replayedDeleteCount > 0 || mergeResult.executedExplicitDeletes.isNotEmpty()) {
            SyncDiagnosticsLogger.info(
                category = SyncLogCategory.SYNC,
                action = "non_destructive_reconcile_done",
                message = "Reconciled vault (healed=$healedItemCount, progressPushed=$pushedProgressCount, replayedDeletes=$replayedDeleteCount, cloudDeletesApplied=${mergeResult.executedExplicitDeletes.size}, protectedLocal=$unresolvedProtected)",
                path = hhRef.path
            )
        }

        return VaultReconcileResult(
            updatedVault = finalVault,
            protectedMissingCount = unresolvedProtected,
            healedItemCount = healedItemCount,
            pushedProgressCount = pushedProgressCount,
            replayedDeleteCount = replayedDeleteCount,
            executedCloudDeleteCount = mergeResult.executedExplicitDeletes.size,
            hadProgressPushFailures = progressPushFailures > 0
        )
    }

    private fun isValidDocId(id: String, maxLen: Int): Boolean =
        id.length in 1..maxLen && id.matches(VALID_ID_REGEX)

    private companion object {
        const val PREFS_NAME = "rootines_cloud_sync_meta"
        const val KEY_LOCAL_FILE_SIG_PREFIX = "local_file_sig_"
        val VALID_ID_REGEX = Regex("^[a-zA-Z0-9_\\-]+$")
    }
}
