package com.example.timer

import android.content.Context
import com.example.data.ChildProfile
import com.example.data.LiveRoutineSession
import com.example.data.LiveSavedStepProgress
import com.example.data.Routine
import com.example.domain.TreeGrowthEngine
import com.example.viewmodel.ActiveTimerUiState
import com.example.viewmodel.SavedStepProgress
import java.util.UUID

/**
 * Per-child timer runtime slot stored inside ActiveTimerController so multiple children
 * can run independent routines simultaneously and sync via Pro Live Routine Sync.
 */
internal data class ChildTimerSlot(
    val childId: String,
    var childName: String,
    var childColorKey: String,
    var uiState: ActiveTimerUiState,
    var segmentEndEpochMillis: Long,
    var warningPlayedSegmentId: String?,
    var overtimeChimePlayedSegmentId: String?,
    var routineStartEpochMillis: Long,
    var pauseStartedEpochMillis: Long?,
    var totalPausedMillis: Long,
    var plannedRoutineMillis: Long,
    var revision: Long = 1L,
    var lastUpdatedByDeviceId: String = "",
    var lastRemoteUpdatedAtMillis: Long = 0L
)

/**
 * Converts between local ChildTimerSlot state and Firestore LiveRoutineSession documents
 * and manages a stable per-install device ID to prevent echo loops during Pro Live Sync.
 */
internal object LiveTimerSyncBridge {

    private const val PREFS_NAME = "rootines_live_sync_device"
    private const val KEY_DEVICE_ID = "device_id"

    fun getOrCreateDeviceId(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_DEVICE_ID, null)
        if (!existing.isNullOrBlank()) return existing
        val created = "dev_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        prefs.edit().putString(KEY_DEVICE_ID, created).apply()
        return created
    }

    fun toLiveSession(
        slot: ChildTimerSlot,
        deviceId: String,
        caregiverName: String
    ): LiveRoutineSession? {
        val routine = slot.uiState.routine ?: return null
        if (routine.segments.isEmpty()) return null
        val status = when {
            slot.uiState.isFinished -> LiveRoutineSession.STATUS_FINISHED
            slot.uiState.isRunning -> LiveRoutineSession.STATUS_RUNNING
            else -> LiveRoutineSession.STATUS_PAUSED
        }
        return LiveRoutineSession(
            id = slot.childId,
            childId = slot.childId,
            childName = slot.childName.ifBlank { "Kiddo" },
            routine = routine,
            status = status,
            currentSegmentIndex = slot.uiState.currentSegmentIndex.coerceIn(0, routine.segments.lastIndex),
            currentSegmentActiveItemCount = slot.uiState.currentSegmentActiveItemCount.coerceIn(1, 12),
            totalMillisInSegment = slot.uiState.totalMillisInSegment.coerceIn(1_000L, 14_400_000L),
            segmentEndEpochMillis = slot.segmentEndEpochMillis.coerceAtLeast(0L),
            pausedRemainingMillis = slot.uiState.remainingMillisInSegment.coerceAtLeast(0L),
            pausedOvertimeMillis = slot.uiState.overtimeMillisInSegment.coerceAtLeast(0L),
            routineStartEpochMillis = slot.routineStartEpochMillis.coerceAtLeast(0L),
            totalPausedMillis = slot.totalPausedMillis.coerceAtLeast(0L),
            effectiveTargetEpochMillis = (slot.uiState.effectiveTargetEpochMillis ?: 0L).coerceAtLeast(0L),
            completedSegmentIds = slot.uiState.completedSegmentIds.toList(),
            skippedSegmentIds = slot.uiState.skippedSegmentIds.toList(),
            savedProgressBySegmentId = slot.uiState.savedProgressBySegmentId.mapValues { (_, p) ->
                LiveSavedStepProgress(
                    remainingMillis = p.remainingMillis.coerceAtLeast(0L),
                    overtimeMillis = p.overtimeMillis.coerceAtLeast(0L),
                    totalMillis = p.totalMillis.coerceAtLeast(1_000L)
                )
            },
            segmentOvertimeMillisById = slot.uiState.segmentOvertimeMillisById,
            finishedOnTime = slot.uiState.finishedOnTime,
            hasLiveRoutineChanges = slot.uiState.hasLiveRoutineChanges,
            updatedByDeviceId = deviceId,
            updatedByName = caregiverName.ifBlank { "Caregiver" }.take(40),
            revision = slot.revision.coerceAtLeast(1L)
        )
    }

    fun fromLiveSession(
        remote: LiveRoutineSession,
        existingSlot: ChildTimerSlot?,
        childColorKey: String,
        isMuted: Boolean,
        nowEpoch: Long = System.currentTimeMillis(),
        hydratedChild: ChildProfile? = null,
        hydratedRoutine: Routine? = null
    ): ChildTimerSlot {
        val isRunning = remote.status == LiveRoutineSession.STATUS_RUNNING
        val isFinished = remote.status == LiveRoutineSession.STATUS_FINISHED

        val remainingMs: Long
        val overtimeMs: Long
        val segEndEpoch: Long
        when {
            isFinished -> {
                remainingMs = 0L
                overtimeMs = 0L
                segEndEpoch = nowEpoch
            }
            isRunning -> {
                segEndEpoch = remote.segmentEndEpochMillis
                val signed = segEndEpoch - nowEpoch
                if (signed > 0L) {
                    remainingMs = signed
                    overtimeMs = 0L
                } else {
                    remainingMs = 0L
                    overtimeMs = (-signed).coerceAtLeast(1L)
                }
            }
            else -> {
                remainingMs = remote.pausedRemainingMillis.coerceAtLeast(0L)
                overtimeMs = remote.pausedOvertimeMillis.coerceAtLeast(0L)
                segEndEpoch = nowEpoch + remainingMs - overtimeMs
            }
        }

        val effectiveTarget = remote.effectiveTargetEpochMillis.takeIf { it > 0L }
        val completedIds = remote.completedSegmentIds.toSet()
        val skippedIds = remote.skippedSegmentIds.toSet()
        val savedProgress = remote.savedProgressBySegmentId.mapValues { (_, p) ->
            SavedStepProgress(
                remainingMillis = p.remainingMillis,
                overtimeMillis = p.overtimeMillis,
                totalMillis = p.totalMillis
            )
        }
        val remSec = if (remainingMs > 0L) ((remainingMs + 999L) / 1000L).toInt() else 0
        val secondsUntilDeadline = effectiveTarget?.let { ((it - nowEpoch) / 1000L).toInt() }
        val savedRemSecMap = savedProgress.mapValues { (_, p) -> p.remainingSeconds }
        val flexPlan = TreeGrowthEngine.computeFlexSchedule(
            segments = remote.routine.segments,
            currentIndex = remote.currentSegmentIndex,
            remainingCurrentSegmentSeconds = remSec,
            completedIds = completedIds,
            secondsUntilTargetDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap,
            skippedIds = skippedIds
        )
        val delta = secondsUntilDeadline?.let { deadlineSec ->
            val otherUnfinished = remote.routine.segments.indices
                .filter { idx ->
                    idx != remote.currentSegmentIndex &&
                        remote.routine.segments[idx].segmentId !in completedIds &&
                        remote.routine.segments[idx].segmentId !in skippedIds &&
                        remote.routine.segments[idx].segmentId !in flexPlan.trimmedSegmentIds
                }
                .sumOf { idx ->
                    val seg = remote.routine.segments[idx]
                    savedRemSecMap[seg.segmentId]
                        ?: if (seg.flexible) flexPlan.effectiveDurations[seg.segmentId] ?: seg.effectivePlannedSeconds
                        else seg.effectivePlannedSeconds
                }
            deadlineSec - (remSec + otherUnfinished)
        }

        val priorTree = existingSlot?.uiState?.previousTreeState
            ?: hydratedChild?.let { TreeGrowthEngine.evaluate(it.onTimeCompletions, it.totalCompletions) }
            ?: TreeGrowthEngine.evaluate(0, 0)
        val countsForTree = isFinished && !remote.routine.oneTime
        val updatedTree = if (countsForTree) {
            TreeGrowthEngine.evaluate(
                priorTree.totalOnTimeCompletions + if (remote.finishedOnTime) 1 else 0,
                priorTree.totalCompletions + 1
            )
        } else {
            priorTree
        }
        val baseRoutineOnTime = hydratedRoutine?.onTimeCountFor(remote.childId)
            ?: remote.routine.onTimeCountFor(remote.childId)

        val uiState = ActiveTimerUiState(
            childId = remote.childId,
            childName = remote.childName.ifBlank { existingSlot?.childName ?: "Kiddo" },
            childColorKey = childColorKey,
            routine = remote.routine,
            currentSegmentIndex = remote.currentSegmentIndex.coerceIn(0, remote.routine.segments.lastIndex),
            currentSegmentActiveItemCount = remote.currentSegmentActiveItemCount.coerceAtLeast(1),
            remainingMillisInSegment = remainingMs,
            overtimeMillisInSegment = overtimeMs,
            totalMillisInSegment = remote.totalMillisInSegment.coerceAtLeast(1_000L),
            completedSegmentIds = completedIds,
            skippedSegmentIds = skippedIds,
            savedProgressBySegmentId = savedProgress,
            segmentOvertimeMillisById = remote.segmentOvertimeMillisById,
            flexSchedule = flexPlan,
            effectiveTargetEpochMillis = effectiveTarget,
            scheduleDeltaSeconds = delta,
            isRunning = isRunning,
            isMuted = isMuted,
            isFinished = isFinished,
            finishedOnTime = remote.finishedOnTime,
            hasLiveRoutineChanges = remote.hasLiveRoutineChanges,
            starBurstCounter = completedIds.size,
            previousTreeState = priorTree,
            updatedTreeState = updatedTree,
            leveledUpTree = countsForTree && remote.finishedOnTime && updatedTree.stage != priorTree.stage,
            updatedRoutineOnTimeCount = baseRoutineOnTime + if (countsForTree && remote.finishedOnTime) 1 else 0,
            isLiveSynced = true,
            lastUpdatedByName = remote.updatedByName.takeIf { it.isNotBlank() }
        )

        val currentSegId = remote.routine.segments.getOrNull(uiState.currentSegmentIndex)?.segmentId
        val remoteUpdatedAtMs = remote.updatedAt?.toDate()?.time ?: nowEpoch
        return ChildTimerSlot(
            childId = remote.childId,
            childName = uiState.childName,
            childColorKey = childColorKey,
            uiState = uiState,
            segmentEndEpochMillis = segEndEpoch,
            warningPlayedSegmentId = existingSlot?.warningPlayedSegmentId,
            overtimeChimePlayedSegmentId = if (overtimeMs > 0L) currentSegId else existingSlot?.overtimeChimePlayedSegmentId,
            routineStartEpochMillis = remote.routineStartEpochMillis,
            pauseStartedEpochMillis = if (!isRunning && !isFinished) nowEpoch else null,
            totalPausedMillis = remote.totalPausedMillis,
            plannedRoutineMillis = remote.routine.totalDurationSeconds * 1000L,
            revision = remote.revision,
            lastUpdatedByDeviceId = remote.updatedByDeviceId,
            lastRemoteUpdatedAtMillis = remoteUpdatedAtMs
        )
    }
}
