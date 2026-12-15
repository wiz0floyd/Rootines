package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.ViewModel
import com.example.data.ChildProfile
import com.example.data.Routine
import com.example.data.RoutineSegment
import com.example.data.RoutineStore
import com.example.domain.FlexSchedulePlan
import com.example.domain.TreeGrowthEngine
import com.example.domain.TreeGrowthState
import com.example.timer.ActiveTimerController
import com.example.timer.RoutineTimerService
import kotlinx.coroutines.flow.StateFlow

enum class FeedbackKind {
    STAR_EARNED,
    FLEX_SHRUNK,
    BOOK_TRIMMED,
    BOOK_RESTORED,
    CARD_UPDATED,
    OVERTIME_STARTED,
    STEP_SWITCHED,
    STEP_SKIPPED,
    STEP_UPDATED,
    LIVE_SYNC_UPDATE
}

data class TimerFeedbackBanner(
    val id: Long,
    val message: String,
    val kind: FeedbackKind
)

/**
 * Snapshot of a partially completed step paused when the family switches to another step out of order.
 */
data class SavedStepProgress(
    val remainingMillis: Long,
    val overtimeMillis: Long,
    val totalMillis: Long,
    val activeItemCount: Int = 1,
    val warningPlayed: Boolean = false,
    val overtimeChimePlayed: Boolean = false
) {
    val isOvertime: Boolean
        get() = overtimeMillis > 0L

    val remainingSeconds: Int
        get() = if (isOvertime) 0 else ((remainingMillis + 999L) / 1000L).toInt().coerceAtLeast(0)

    val overtimeSeconds: Int
        get() = (overtimeMillis / 1000L).toInt().coerceAtLeast(0)
}

data class ActiveTimerUiState(
    val childId: String = ChildProfile.DEFAULT_CHILD_ID,
    val childName: String = "Kiddo",
    val childColorKey: String = "mint",
    val routine: Routine? = null,
    val currentSegmentIndex: Int = 0,
    val currentSegmentActiveItemCount: Int = 1,
    val remainingMillisInSegment: Long = 0L,
    val overtimeMillisInSegment: Long = 0L,
    val totalMillisInSegment: Long = 1L,
    val completedSegmentIds: Set<String> = emptySet(),
    val skippedSegmentIds: Set<String> = emptySet(),
    val savedProgressBySegmentId: Map<String, SavedStepProgress> = emptyMap(),
    val segmentOvertimeMillisById: Map<String, Long> = emptyMap(),
    val flexSchedule: FlexSchedulePlan = FlexSchedulePlan(),
    val effectiveTargetEpochMillis: Long? = null,
    val scheduleDeltaSeconds: Int? = null, // positive = ahead, negative = late
    val isRunning: Boolean = false,
    val isMuted: Boolean = false,
    val isFinished: Boolean = false,
    val finishedOnTime: Boolean = false,
    val parentAwardedStarOnCompletion: Boolean = false,
    val oneTimeKeptAsDaily: Boolean = false,
    val hasLiveRoutineChanges: Boolean = false,
    val saveChangesChecked: Boolean = false,
    val liveChangesSaved: Boolean = false,
    val starBurstCounter: Int = 0,
    val feedbackBanner: TimerFeedbackBanner? = null,
    val previousTreeState: TreeGrowthState = TreeGrowthEngine.evaluate(0, 0),
    val updatedTreeState: TreeGrowthState = TreeGrowthEngine.evaluate(0, 0),
    val leveledUpTree: Boolean = false,
    val updatedRoutineOnTimeCount: Int = 0,
    val isLiveSynced: Boolean = false,
    val lastUpdatedByName: String? = null,
    val syncError: String? = null
) {
    val currentSegment: RoutineSegment?
        get() = routine?.segments?.getOrNull(currentSegmentIndex)

    val effectiveEarnedStar: Boolean
        get() = finishedOnTime || parentAwardedStarOnCompletion

    val trimmedSegmentIds: Set<String>
        get() = flexSchedule.trimmedSegmentIds

    val shrunkSegmentIds: Set<String>
        get() = flexSchedule.shrunkSegmentIds

    val isOvertime: Boolean
        get() = !isFinished && overtimeMillisInSegment > 0L

    val remainingSecondsInSegment: Int
        get() = ((remainingMillisInSegment + 999L) / 1000L).toInt().coerceAtLeast(0)

    val overtimeSecondsInSegment: Int
        get() = (overtimeMillisInSegment / 1000L).toInt().coerceAtLeast(0)

    val totalOvertimeMillis: Long
        get() {
            val recorded = segmentOvertimeMillisById.values.sum()
            val paused = if (!isFinished) {
                savedProgressBySegmentId.values.sumOf { if (it.overtimeMillis >= 1000L) it.overtimeMillis else 0L }
            } else {
                0L
            }
            val live = if (!isFinished && overtimeMillisInSegment >= 1000L) overtimeMillisInSegment else 0L
            return recorded + paused + live
        }

    val totalOvertimeSeconds: Int
        get() = (totalOvertimeMillis / 1000L).toInt().coerceAtLeast(0)

    val segmentProgress: Float
        get() = if (totalMillisInSegment <= 0L || isOvertime) 0f
        else (remainingMillisInSegment.toFloat() / totalMillisInSegment.toFloat()).coerceIn(0f, 1f)

    val isFinalWarning: Boolean
        get() = !isOvertime && totalMillisInSegment > 45_000L && remainingSecondsInSegment in 1..30

    val activeTotalStepsCount: Int
        get() = routine?.segments?.count {
            it.segmentId !in trimmedSegmentIds && it.segmentId !in skippedSegmentIds
        }?.coerceAtLeast(1) ?: 1

    val completedStepsCount: Int
        get() = completedSegmentIds.size

    val hasEarlierUnfinishedStep: Boolean
        get() {
            val segments = routine?.segments ?: return false
            return (0 until currentSegmentIndex).any { idx ->
                val id = segments[idx].segmentId
                id !in completedSegmentIds && id !in trimmedSegmentIds && id !in skippedSegmentIds
            }
        }

    val totalFlexibleCount: Int
        get() = routine?.segments?.count { it.flexible && it.segmentId !in skippedSegmentIds } ?: 0

    val keptFlexibleCount: Int
        get() = routine?.segments?.count {
            it.flexible && it.segmentId !in trimmedSegmentIds && it.segmentId !in skippedSegmentIds
        } ?: 0

    fun savedProgressFor(segmentId: String): SavedStepProgress? =
        savedProgressBySegmentId[segmentId]

    fun recordedOvertimeSecondsFor(segmentId: String): Int =
        ((segmentOvertimeMillisById[segmentId] ?: 0L) / 1000L).toInt().coerceAtLeast(0)

    fun effectiveDurationFor(segment: RoutineSegment, index: Int): Int {
        val saved = savedProgressBySegmentId[segment.segmentId]
        return when {
            index == currentSegmentIndex -> (totalMillisInSegment / 1000L).toInt().coerceAtLeast(1)
            segment.segmentId in skippedSegmentIds -> 0
            saved != null -> saved.remainingSeconds
            segment.segmentId in trimmedSegmentIds -> 0
            else -> flexSchedule.effectiveDurations[segment.segmentId] ?: segment.effectivePlannedSeconds
        }
    }

    fun effectiveItemCountFor(segment: RoutineSegment, index: Int): Int {
        val saved = savedProgressBySegmentId[segment.segmentId]
        return when {
            !segment.isCountedFlex -> 1
            index == currentSegmentIndex -> currentSegmentActiveItemCount
            segment.segmentId in skippedSegmentIds -> 0
            saved != null -> saved.activeItemCount
            segment.segmentId in trimmedSegmentIds -> 0
            else -> flexSchedule.effectiveItemCounts[segment.segmentId] ?: segment.flexUnitCount
        }
    }
}

class TimerViewModel(
    private val application: Application,
    private val repository: RoutineStore,
    private val currentUserId: String,
    private val isCloudMode: Boolean,
    private val caregiverDisplayName: String = "Parent"
) : ViewModel() {

    private val controller: ActiveTimerController = ActiveTimerController.getInstance(application)

    val uiState: StateFlow<ActiveTimerUiState> = controller.uiState
    val allSessions: StateFlow<Map<String, ActiveTimerUiState>> = controller.allSessions
    val focusedChildId: StateFlow<String?> = controller.focusedChildId
    val isLiveSyncEnabled: StateFlow<Boolean> = controller.isLiveSyncEnabled

    init {
        controller.bindStore(
            store = repository,
            ownerId = currentUserId,
            isCloudMode = isCloudMode,
            caregiverName = caregiverDisplayName
        )
    }

    suspend fun restoreSessionIfAvailableAsync(): Boolean {
        controller.bindStore(
            store = repository,
            ownerId = currentUserId,
            isCloudMode = isCloudMode,
            caregiverName = caregiverDisplayName
        )
        return controller.ensureRestoredFromDiskAsync(
            expectedOwnerId = currentUserId,
            expectedCloudMode = isCloudMode,
            allowStartForegroundService = true
        )
    }

    fun restoreSessionIfAvailable(): Boolean {
        controller.bindStore(
            store = repository,
            ownerId = currentUserId,
            isCloudMode = isCloudMode,
            caregiverName = caregiverDisplayName
        )
        return controller.ensureRestoredFromDisk(
            expectedOwnerId = currentUserId,
            expectedCloudMode = isCloudMode,
            allowStartForegroundService = true
        )
    }

    fun refreshNotificationAfterPermissionGrant() {
        val state = uiState.value
        if (state.routine != null && !state.isFinished) {
            RoutineTimerService.startOrUpdate(application)
        }
    }

    fun focusChild(childId: String) {
        controller.focusChild(childId)
    }

    fun startRoutine(
        routine: Routine,
        effectiveTargetEpochMillis: Long?,
        currentTotalOnTime: Int,
        currentTotalCompletions: Int,
        child: ChildProfile = ChildProfile.defaultChild()
    ) {
        controller.startRoutine(
            routine = routine,
            effectiveTargetEpochMillis = effectiveTargetEpochMillis,
            currentTotalOnTime = currentTotalOnTime,
            currentTotalCompletions = currentTotalCompletions,
            ownerId = currentUserId,
            isCloudMode = isCloudMode,
            store = repository,
            child = child,
            caregiverName = caregiverDisplayName
        )
    }

    fun updateSegmentAppearance(
        segmentId: String,
        newIconKey: String,
        newColorKey: String,
        persistToRoutine: Boolean
    ) {
        controller.updateSegmentAppearance(segmentId, newIconKey, newColorKey, persistToRoutine)
    }

    fun switchToSegment(targetSegmentId: String) {
        controller.switchToSegment(targetSegmentId)
    }

    fun markSegmentDoneEarly(targetSegmentId: String) {
        controller.markSegmentDoneEarly(targetSegmentId)
    }

    fun undoCompletedSegment(targetSegmentId: String) {
        controller.undoCompletedSegment(targetSegmentId)
    }

    fun markStepDone() {
        controller.markStepDone(fromNotification = false)
    }

    fun togglePause() {
        controller.togglePause(fromNotification = false)
    }

    fun addOneMinute() {
        controller.addOneMinute()
    }

    fun goToPreviousStep() {
        controller.goToPreviousStep()
    }

    fun toggleMute() {
        controller.toggleMute()
    }

    fun toggleSkipSegment(targetSegmentId: String) {
        controller.toggleSkipSegment(targetSegmentId)
    }

    fun addLiveSegment(segment: RoutineSegment) {
        controller.addLiveSegment(segment)
    }

    fun reorderLiveSegment(fromIndex: Int, toIndex: Int) {
        controller.reorderLiveSegment(fromIndex, toIndex)
    }

    fun adjustSegmentDuration(segmentId: String, deltaSeconds: Int) {
        controller.adjustSegmentDuration(segmentId, deltaSeconds)
    }

    fun setSegmentDurationSeconds(segmentId: String, newDurationSeconds: Int) {
        controller.setSegmentDurationSeconds(segmentId, newDurationSeconds)
    }

    fun setSaveChangesChecked(checked: Boolean) {
        controller.setSaveChangesChecked(checked)
    }

    fun setParentAwardedStarOnCompletion(awarded: Boolean) {
        controller.setParentAwardedStarOnCompletion(awarded)
    }

    fun previewChime(cueKey: String) {
        controller.previewChime(cueKey)
    }

    fun keepOneTimeAsDaily() {
        controller.keepOneTimeAsDaily()
    }

    fun exitRoutine() {
        controller.exitRoutine()
    }

    fun stopRoutine() {
        controller.stopRoutine()
    }

    fun stopAllRoutines(clearRemoteLiveSession: Boolean = true) {
        controller.stopAllRoutines(clearRemoteLiveSession = clearRemoteLiveSession)
    }

    fun onNotificationSettingsChanged() {
        controller.onNotificationSettingsChanged()
    }

    fun onAppResumed() {
        controller.onAppResumed()
    }

    fun onAppBackgrounded() {
        controller.onAppBackgrounded()
    }
}
