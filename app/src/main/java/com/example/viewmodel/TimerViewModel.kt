package com.example.viewmodel

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.ChimeAudioEngine
import com.example.audio.ChimeCue
import com.example.data.Routine
import com.example.data.RoutineSegment
import com.example.data.RoutineStore
import com.example.domain.FlexSchedulePlan
import com.example.domain.TreeGrowthEngine
import com.example.domain.TreeGrowthState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class FeedbackKind {
    STAR_EARNED,
    FLEX_SHRUNK,
    BOOK_TRIMMED,
    BOOK_RESTORED,
    CARD_UPDATED,
    OVERTIME_STARTED,
    STEP_SWITCHED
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
    val routine: Routine? = null,
    val currentSegmentIndex: Int = 0,
    val currentSegmentActiveItemCount: Int = 1,
    val remainingMillisInSegment: Long = 0L,
    val overtimeMillisInSegment: Long = 0L,
    val totalMillisInSegment: Long = 1L,
    val completedSegmentIds: Set<String> = emptySet(),
    val savedProgressBySegmentId: Map<String, SavedStepProgress> = emptyMap(),
    val segmentOvertimeMillisById: Map<String, Long> = emptyMap(),
    val flexSchedule: FlexSchedulePlan = FlexSchedulePlan(),
    val effectiveTargetEpochMillis: Long? = null,
    val scheduleDeltaSeconds: Int? = null, // positive = ahead, negative = late
    val isRunning: Boolean = false,
    val isMuted: Boolean = false,
    val isFinished: Boolean = false,
    val finishedOnTime: Boolean = false,
    val oneTimeKeptAsDaily: Boolean = false,
    val starBurstCounter: Int = 0,
    val feedbackBanner: TimerFeedbackBanner? = null,
    val previousTreeState: TreeGrowthState = TreeGrowthEngine.evaluate(0, 0),
    val updatedTreeState: TreeGrowthState = TreeGrowthEngine.evaluate(0, 0),
    val leveledUpTree: Boolean = false,
    val updatedRoutineOnTimeCount: Int = 0,
    val syncError: String? = null
) {
    val currentSegment: RoutineSegment?
        get() = routine?.segments?.getOrNull(currentSegmentIndex)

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
        get() = routine?.segments?.count { it.segmentId !in trimmedSegmentIds }?.coerceAtLeast(1) ?: 1

    val completedStepsCount: Int
        get() = completedSegmentIds.size

    val hasEarlierUnfinishedStep: Boolean
        get() {
            val segments = routine?.segments ?: return false
            return (0 until currentSegmentIndex).any { idx ->
                val id = segments[idx].segmentId
                id !in completedSegmentIds && id !in trimmedSegmentIds
            }
        }

    val totalFlexibleCount: Int
        get() = routine?.segments?.count { it.flexible } ?: 0

    val keptFlexibleCount: Int
        get() = routine?.segments?.count { it.flexible && it.segmentId !in trimmedSegmentIds } ?: 0

    fun savedProgressFor(segmentId: String): SavedStepProgress? =
        savedProgressBySegmentId[segmentId]

    fun recordedOvertimeSecondsFor(segmentId: String): Int =
        ((segmentOvertimeMillisById[segmentId] ?: 0L) / 1000L).toInt().coerceAtLeast(0)

    fun effectiveDurationFor(segment: RoutineSegment, index: Int): Int {
        val saved = savedProgressBySegmentId[segment.segmentId]
        return when {
            index == currentSegmentIndex -> (totalMillisInSegment / 1000L).toInt().coerceAtLeast(1)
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
            saved != null -> saved.activeItemCount
            segment.segmentId in trimmedSegmentIds -> 0
            else -> flexSchedule.effectiveItemCounts[segment.segmentId] ?: segment.flexUnitCount
        }
    }
}

class TimerViewModel(
    private val repository: RoutineStore,
    private val currentUserId: String,
    private val audioEngine: ChimeAudioEngine = ChimeAudioEngine()
) : ViewModel() {

    private val _uiState = MutableStateFlow(ActiveTimerUiState())
    val uiState: StateFlow<ActiveTimerUiState> = _uiState.asStateFlow()

    private var tickerJob: Job? = null
    private var bannerClearJob: Job? = null
    private var segmentEndElapsedRealtime: Long = 0L
    private var warningPlayedSegmentId: String? = null
    private var overtimeChimePlayedSegmentId: String? = null
    private var routineStartElapsedRealtime: Long = 0L
    private var pauseStartedElapsedRealtime: Long? = null
    private var totalPausedMillis: Long = 0L
    private var plannedRoutineMillis: Long = 0L
    private var bannerSeq: Long = 0L

    fun startRoutine(
        routine: Routine,
        effectiveTargetEpochMillis: Long?,
        currentTotalOnTime: Int,
        currentTotalCompletions: Int
    ) {
        if (routine.segments.isEmpty()) return
        tickerJob?.cancel()
        bannerClearJob?.cancel()
        warningPlayedSegmentId = null
        overtimeChimePlayedSegmentId = null
        pauseStartedElapsedRealtime = null
        totalPausedMillis = 0L
        plannedRoutineMillis = routine.totalDurationSeconds * 1000L

        val secondsUntilDeadline = computeSecondsUntilDeadline(effectiveTargetEpochMillis)
        // Compute initial schedule from before step 0 so even if step 0 is flexible it gets right-sized
        val preStartPlan = TreeGrowthEngine.computeFlexSchedule(
            segments = routine.segments,
            currentIndex = -1,
            remainingCurrentSegmentSeconds = 0,
            completedIds = emptySet(),
            secondsUntilTargetDeadline = secondsUntilDeadline
        )
        val firstIndex = TreeGrowthEngine.findEarliestUnfinishedIndex(
            segments = routine.segments,
            completedIds = emptySet(),
            trimmedIds = preStartPlan.trimmedSegmentIds
        ) ?: 0
        val firstSeg = routine.segments[firstIndex]
        val firstDurationSec = if (firstSeg.flexible) {
            preStartPlan.effectiveDurations[firstSeg.segmentId]?.coerceAtLeast(30) ?: firstSeg.effectivePlannedSeconds
        } else {
            firstSeg.effectivePlannedSeconds
        }
        val firstItemCount = if (firstSeg.isCountedFlex) {
            preStartPlan.effectiveItemCounts[firstSeg.segmentId]?.coerceAtLeast(1) ?: firstSeg.flexUnitCount
        } else {
            1
        }
        val firstDurationMs = firstDurationSec * 1000L

        val initialPlan = TreeGrowthEngine.computeFlexSchedule(
            segments = routine.segments,
            currentIndex = firstIndex,
            remainingCurrentSegmentSeconds = firstDurationSec,
            completedIds = emptySet(),
            secondsUntilTargetDeadline = secondsUntilDeadline
        )
        val delta = computeScheduleDelta(
            segments = routine.segments,
            currentIndex = firstIndex,
            remainingCurrentSec = firstDurationSec,
            completedIds = emptySet(),
            flexPlan = initialPlan,
            secondsUntilDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = emptyMap()
        )
        val treeNow = TreeGrowthEngine.evaluate(currentTotalOnTime, currentTotalCompletions)

        val initialBanner = buildInitialFlexBanner(routine, initialPlan)
        if (initialBanner != null) {
            scheduleBannerClear(initialBanner.id)
        }

        val nowElapsed = SystemClock.elapsedRealtime()
        routineStartElapsedRealtime = nowElapsed
        segmentEndElapsedRealtime = nowElapsed + firstDurationMs
        _uiState.value = ActiveTimerUiState(
            routine = routine,
            currentSegmentIndex = firstIndex,
            currentSegmentActiveItemCount = firstItemCount,
            remainingMillisInSegment = firstDurationMs,
            overtimeMillisInSegment = 0L,
            totalMillisInSegment = firstDurationMs,
            completedSegmentIds = emptySet(),
            savedProgressBySegmentId = emptyMap(),
            segmentOvertimeMillisById = emptyMap(),
            flexSchedule = initialPlan,
            effectiveTargetEpochMillis = effectiveTargetEpochMillis,
            scheduleDeltaSeconds = delta,
            isRunning = true,
            isMuted = audioEngine.isMuted,
            isFinished = false,
            finishedOnTime = false,
            oneTimeKeptAsDaily = false,
            starBurstCounter = 0,
            feedbackBanner = initialBanner,
            previousTreeState = treeNow,
            updatedTreeState = treeNow,
            updatedRoutineOnTimeCount = routine.onTimeCompletions
        )

        audioEngine.playCue(ChimeCue.fromKey(firstSeg.soundCue))
        startTicker()
    }

    /**
     * Live-edits any step card's icon and color while the routine is actively running.
     * Updates the running UI immediately and optionally persists back to the saved routine.
     */
    fun updateSegmentAppearance(
        segmentId: String,
        newIconKey: String,
        newColorKey: String,
        persistToRoutine: Boolean
    ) {
        val state = _uiState.value
        val routine = state.routine ?: return
        val updatedSegments = routine.segments.map { seg ->
            if (seg.segmentId == segmentId) {
                seg.copy(
                    iconKey = newIconKey.ifBlank { seg.iconKey }.take(40),
                    colorKey = newColorKey.ifBlank { seg.colorKey }.take(30)
                )
            } else {
                seg
            }
        }
        val updatedRoutine = routine.copy(segments = updatedSegments)
        val targetSeg = updatedSegments.firstOrNull { it.segmentId == segmentId }
        val banner = createBanner(
            message = "Updated ${targetSeg?.title ?: "step"} look!",
            kind = FeedbackKind.CARD_UPDATED
        )
        scheduleBannerClear(banner.id)

        _uiState.update {
            it.copy(
                routine = updatedRoutine,
                feedbackBanner = banner
            )
        }

        if (persistToRoutine && updatedRoutine.id.isNotBlank()) {
            viewModelScope.launch {
                val res = repository.updateRoutine(currentUserId, updatedRoutine)
                if (res.isFailure) {
                    _uiState.update {
                        it.copy(syncError = "Look updated for this run — cloud save will retry when online.")
                    }
                }
            }
        }
    }

    /**
     * Switches the active timer card to any other step out of order (e.g., doing Pyjamas before Hairdryer).
     * Snapshots the current step's exact remaining/overtime progress so it resumes right where it left off later.
     */
    fun switchToSegment(targetSegmentId: String) {
        val state = _uiState.value
        val routine = state.routine ?: return
        if (state.isFinished) return

        val targetIndex = routine.segments.indexOfFirst { it.segmentId == targetSegmentId }
        if (targetIndex < 0 || targetIndex == state.currentSegmentIndex) return

        val currentSeg = routine.segments.getOrNull(state.currentSegmentIndex) ?: return
        val targetSeg = routine.segments[targetIndex]

        val nowElapsed = SystemClock.elapsedRealtime()
        closePauseWindowIfOpen(nowElapsed)

        // Snapshot current step's exact timer state before leaving it
        val currentSnapshot = captureCurrentStepSnapshot(state, currentSeg, nowElapsed)
        val updatedSaved = state.savedProgressBySegmentId.toMutableMap()
        if (currentSeg.segmentId !in state.completedSegmentIds) {
            updatedSaved[currentSeg.segmentId] = currentSnapshot
        }

        // If user switches to a step that was previously marked done, reopen it cleanly
        val updatedCompleted = state.completedSegmentIds - targetSeg.segmentId
        val updatedOvertimeById = state.segmentOvertimeMillisById - targetSeg.segmentId

        // Restore saved progress for target step if it was started earlier; otherwise start fresh
        val restoredTarget = updatedSaved.remove(targetSeg.segmentId)
        val secondsUntilDeadline = computeSecondsUntilDeadline(state.effectiveTargetEpochMillis)

        val targetRemainingMs: Long
        val targetOvertimeMs: Long
        val targetTotalMs: Long
        val targetItemCount: Int
        if (restoredTarget != null) {
            targetRemainingMs = restoredTarget.remainingMillis
            targetOvertimeMs = restoredTarget.overtimeMillis
            targetTotalMs = restoredTarget.totalMillis
            targetItemCount = restoredTarget.activeItemCount
            warningPlayedSegmentId = if (restoredTarget.warningPlayed) targetSeg.segmentId else null
            overtimeChimePlayedSegmentId = if (restoredTarget.overtimeChimePlayed) targetSeg.segmentId else null
        } else {
            val plannedDurationSec = if (targetSeg.flexible) {
                val fromFlex = state.flexSchedule.effectiveDurations[targetSeg.segmentId]
                when {
                    fromFlex != null && fromFlex >= 30 -> fromFlex
                    targetSeg.isCountedFlex -> targetSeg.flexUnitSeconds.coerceAtLeast(30)
                    else -> targetSeg.effectivePlannedSeconds
                }
            } else {
                targetSeg.effectivePlannedSeconds
            }
            targetItemCount = if (targetSeg.isCountedFlex) {
                (state.flexSchedule.effectiveItemCounts[targetSeg.segmentId] ?: targetSeg.flexUnitCount)
                    .coerceIn(1, targetSeg.flexUnitCount)
            } else {
                1
            }
            targetTotalMs = plannedDurationSec * 1000L
            targetRemainingMs = targetTotalMs
            targetOvertimeMs = 0L
            warningPlayedSegmentId = null
            overtimeChimePlayedSegmentId = null
        }

        segmentEndElapsedRealtime = nowElapsed + targetRemainingMs - targetOvertimeMs

        val savedRemSecMap = buildSavedRemainingSecondsMap(updatedSaved)
        val targetRemSec = if (targetRemainingMs > 0L) ((targetRemainingMs + 999L) / 1000L).toInt() else 0
        val newPlan = TreeGrowthEngine.computeFlexSchedule(
            segments = routine.segments,
            currentIndex = targetIndex,
            remainingCurrentSegmentSeconds = targetRemSec,
            completedIds = updatedCompleted,
            secondsUntilTargetDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap
        )
        val delta = computeScheduleDelta(
            segments = routine.segments,
            currentIndex = targetIndex,
            remainingCurrentSec = targetRemSec,
            completedIds = updatedCompleted,
            flexPlan = newPlan,
            secondsUntilDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap
        )

        val savedTimeLabel = if (currentSnapshot.isOvertime) {
            TreeGrowthEngine.formatOvertimeMinutesSeconds(currentSnapshot.overtimeSeconds)
        } else {
            TreeGrowthEngine.formatDurationMinutesSeconds(currentSnapshot.remainingSeconds)
        }
        val banner = createBanner(
            message = if (restoredTarget != null) {
                "Resumed ${targetSeg.title} — ${currentSeg.title} saved at $savedTimeLabel"
            } else {
                "Switched to ${targetSeg.title} — ${currentSeg.title} saved at $savedTimeLabel"
            },
            kind = FeedbackKind.STEP_SWITCHED
        )
        scheduleBannerClear(banner.id)
        audioEngine.playCue(ChimeCue.fromKey(targetSeg.soundCue))

        _uiState.update {
            it.copy(
                currentSegmentIndex = targetIndex,
                currentSegmentActiveItemCount = targetItemCount,
                remainingMillisInSegment = targetRemainingMs,
                overtimeMillisInSegment = targetOvertimeMs,
                totalMillisInSegment = targetTotalMs,
                completedSegmentIds = updatedCompleted,
                savedProgressBySegmentId = updatedSaved,
                segmentOvertimeMillisById = updatedOvertimeById,
                flexSchedule = newPlan,
                scheduleDeltaSeconds = delta,
                isRunning = true,
                feedbackBanner = banner
            )
        }
    }

    /**
     * Marks any step as already done out of order without interrupting the currently active timer!
     * If called on the active step, delegates to [markStepDone].
     */
    fun markSegmentDoneEarly(targetSegmentId: String) {
        val state = _uiState.value
        val routine = state.routine ?: return
        if (state.isFinished) return

        val targetIndex = routine.segments.indexOfFirst { it.segmentId == targetSegmentId }
        if (targetIndex < 0) return

        if (targetIndex == state.currentSegmentIndex) {
            markStepDone()
            return
        }

        val targetSeg = routine.segments[targetIndex]
        if (targetSeg.segmentId in state.completedSegmentIds) return

        val updatedCompleted = state.completedSegmentIds + targetSeg.segmentId
        val updatedSaved = state.savedProgressBySegmentId.toMutableMap()
        val removedSaved = updatedSaved.remove(targetSeg.segmentId)

        val updatedOvertimeById = state.segmentOvertimeMillisById.toMutableMap()
        if (removedSaved != null && removedSaved.overtimeMillis >= 1000L) {
            updatedOvertimeById[targetSeg.segmentId] = removedSaved.overtimeMillis
        }

        val nowElapsed = SystemClock.elapsedRealtime()
        val liveRemainingMs = if (state.isRunning) {
            (segmentEndElapsedRealtime - nowElapsed).coerceAtLeast(0L)
        } else {
            state.remainingMillisInSegment
        }
        val liveRemainingSec = if (liveRemainingMs > 0L) ((liveRemainingMs + 999L) / 1000L).toInt() else 0
        val secondsUntilDeadline = computeSecondsUntilDeadline(state.effectiveTargetEpochMillis)
        val savedRemSecMap = buildSavedRemainingSecondsMap(updatedSaved)

        val recomputedPlan = TreeGrowthEngine.computeFlexSchedule(
            segments = routine.segments,
            currentIndex = state.currentSegmentIndex,
            remainingCurrentSegmentSeconds = liveRemainingSec,
            completedIds = updatedCompleted,
            secondsUntilTargetDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap
        )
        val delta = computeScheduleDelta(
            segments = routine.segments,
            currentIndex = state.currentSegmentIndex,
            remainingCurrentSec = liveRemainingSec,
            completedIds = updatedCompleted,
            flexPlan = recomputedPlan,
            secondsUntilDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap
        )

        val restoredSteps = state.trimmedSegmentIds - recomputedPlan.trimmedSegmentIds - targetSeg.segmentId
        val expandedCounted = routine.segments.firstOrNull { seg ->
            seg.segmentId != targetSeg.segmentId &&
                seg.isCountedFlex &&
                (recomputedPlan.effectiveItemCounts[seg.segmentId] ?: 0) >
                (state.flexSchedule.effectiveItemCounts[seg.segmentId] ?: 0)
        }

        val banner = when {
            expandedCounted != null -> {
                val newCnt = recomputedPlan.effectiveItemCounts[expandedCounted.segmentId] ?: expandedCounted.flexUnitCount
                audioEngine.playBookRestoredCue()
                createBanner("Done early! Earned back $newCnt ${expandedCounted.title}!", FeedbackKind.BOOK_RESTORED)
            }
            restoredSteps.isNotEmpty() -> {
                val restoredTitle = routine.segments.firstOrNull { it.segmentId == restoredSteps.first() }?.title ?: "Extra step"
                audioEngine.playBookRestoredCue()
                createBanner("Done early! $restoredTitle is back!", FeedbackKind.BOOK_RESTORED)
            }
            else -> {
                audioEngine.playStarPopChime(targetSeg.soundCue)
                createBanner("Done early! Star earned for ${targetSeg.title}!", FeedbackKind.STAR_EARNED)
            }
        }
        scheduleBannerClear(banner.id)

        _uiState.update {
            it.copy(
                completedSegmentIds = updatedCompleted,
                savedProgressBySegmentId = updatedSaved,
                segmentOvertimeMillisById = updatedOvertimeById,
                flexSchedule = recomputedPlan,
                scheduleDeltaSeconds = delta,
                starBurstCounter = it.starBurstCounter + 1,
                feedbackBanner = banner
            )
        }
    }

    /**
     * Reopens a previously completed step (e.g., if marked done accidentally) while keeping
     * the currently active timer running smoothly.
     */
    fun undoCompletedSegment(targetSegmentId: String) {
        val state = _uiState.value
        val routine = state.routine ?: return
        if (state.isFinished || targetSegmentId !in state.completedSegmentIds) return

        val targetSeg = routine.segments.firstOrNull { it.segmentId == targetSegmentId } ?: return
        val updatedCompleted = state.completedSegmentIds - targetSegmentId
        val updatedOvertimeById = state.segmentOvertimeMillisById - targetSegmentId

        val nowElapsed = SystemClock.elapsedRealtime()
        val liveRemainingMs = if (state.isRunning) {
            (segmentEndElapsedRealtime - nowElapsed).coerceAtLeast(0L)
        } else {
            state.remainingMillisInSegment
        }
        val liveRemainingSec = if (liveRemainingMs > 0L) ((liveRemainingMs + 999L) / 1000L).toInt() else 0
        val secondsUntilDeadline = computeSecondsUntilDeadline(state.effectiveTargetEpochMillis)
        val savedRemSecMap = buildSavedRemainingSecondsMap(state.savedProgressBySegmentId)

        val newPlan = TreeGrowthEngine.computeFlexSchedule(
            segments = routine.segments,
            currentIndex = state.currentSegmentIndex,
            remainingCurrentSegmentSeconds = liveRemainingSec,
            completedIds = updatedCompleted,
            secondsUntilTargetDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap
        )
        val delta = computeScheduleDelta(
            segments = routine.segments,
            currentIndex = state.currentSegmentIndex,
            remainingCurrentSec = liveRemainingSec,
            completedIds = updatedCompleted,
            flexPlan = newPlan,
            secondsUntilDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap
        )

        val banner = createBanner(
            message = "Reopened ${targetSeg.title}",
            kind = FeedbackKind.STEP_SWITCHED
        )
        scheduleBannerClear(banner.id)

        _uiState.update {
            it.copy(
                completedSegmentIds = updatedCompleted,
                segmentOvertimeMillisById = updatedOvertimeById,
                flexSchedule = newPlan,
                scheduleDeltaSeconds = delta,
                feedbackBanner = banner
            )
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = viewModelScope.launch {
            while (isActive) {
                delay(100L)
                val state = _uiState.value
                val routine = state.routine ?: break
                if (!state.isRunning || state.isFinished) continue

                val signedRemainingMs = segmentEndElapsedRealtime - SystemClock.elapsedRealtime()
                val currentSeg = routine.segments.getOrNull(state.currentSegmentIndex) ?: break

                if (signedRemainingMs > 0L) {
                    val remainingSec = ((signedRemainingMs + 999L) / 1000L).toInt()
                    // Play soft 30-second gentle reminder chime once per longer segment
                    if (state.totalMillisInSegment > 45_000L &&
                        remainingSec == 30 &&
                        warningPlayedSegmentId != currentSeg.segmentId
                    ) {
                        warningPlayedSegmentId = currentSeg.segmentId
                        audioEngine.playWarningChime()
                    }
                    updateTimingAndFlex(remainingMs = signedRemainingMs, overtimeMs = 0L)
                } else {
                    // Never auto-advance: track overtime with a single gentle chime at 00:00
                    val overtimeMs = (-signedRemainingMs).coerceAtLeast(1L)
                    var overtimeBanner: TimerFeedbackBanner? = null
                    if (overtimeChimePlayedSegmentId != currentSeg.segmentId) {
                        overtimeChimePlayedSegmentId = currentSeg.segmentId
                        audioEngine.playOvertimeStartChime()
                        overtimeBanner = createBanner(
                            message = "Time's up for ${currentSeg.title} — tap All Done when ready!",
                            kind = FeedbackKind.OVERTIME_STARTED
                        )
                        scheduleBannerClear(overtimeBanner.id)
                    }
                    updateTimingAndFlex(
                        remainingMs = 0L,
                        overtimeMs = overtimeMs,
                        fallbackBanner = overtimeBanner
                    )
                }
            }
        }
    }

    private fun updateTimingAndFlex(
        remainingMs: Long,
        overtimeMs: Long,
        fallbackBanner: TimerFeedbackBanner? = null
    ) {
        val state = _uiState.value
        val routine = state.routine ?: return
        val remainingSec = if (remainingMs > 0L) ((remainingMs + 999L) / 1000L).toInt() else 0
        val secondsUntilDeadline = computeSecondsUntilDeadline(state.effectiveTargetEpochMillis)
        val savedRemSecMap = buildSavedRemainingSecondsMap(state.savedProgressBySegmentId)

        val newPlan = TreeGrowthEngine.computeFlexSchedule(
            segments = routine.segments,
            currentIndex = state.currentSegmentIndex,
            remainingCurrentSegmentSeconds = remainingSec,
            completedIds = state.completedSegmentIds,
            secondsUntilTargetDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap
        )
        val delta = computeScheduleDelta(
            segments = routine.segments,
            currentIndex = state.currentSegmentIndex,
            remainingCurrentSec = remainingSec,
            completedIds = state.completedSegmentIds,
            flexPlan = newPlan,
            secondsUntilDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap
        )

        val oldPlan = state.flexSchedule
        val newlyTrimmed = newPlan.trimmedSegmentIds - oldPlan.trimmedSegmentIds
        val newlyRestored = oldPlan.trimmedSegmentIds - newPlan.trimmedSegmentIds
        val newlyShrunk = newPlan.shrunkSegmentIds - oldPlan.shrunkSegmentIds

        // Detect whole-unit changes on counted flex steps (e.g., Books 4 -> 3 or 2 -> 3)
        var countedChangedBanner: TimerFeedbackBanner? = null
        for (seg in routine.segments) {
            if (!seg.isCountedFlex) continue
            val oldCount = oldPlan.effectiveItemCounts[seg.segmentId]
            val newCount = newPlan.effectiveItemCounts[seg.segmentId]
            if (oldCount != null && newCount != null && oldCount != newCount) {
                countedChangedBanner = when {
                    newCount == 0 -> {
                        audioEngine.playBookTrimmedCue()
                        createBanner("${seg.title} trimmed — running behind", FeedbackKind.BOOK_TRIMMED)
                    }
                    newCount < oldCount -> {
                        audioEngine.playBookTrimmedCue()
                        createBanner(
                            "${seg.title} adjusted to $newCount — hurry to earn #${newCount + 1} back!",
                            FeedbackKind.FLEX_SHRUNK
                        )
                    }
                    else -> {
                        audioEngine.playBookRestoredCue()
                        createBanner("Yay! Earned back $newCount ${seg.title}!", FeedbackKind.BOOK_RESTORED)
                    }
                }
                break
            }
        }

        var newBanner = fallbackBanner ?: state.feedbackBanner
        if (countedChangedBanner != null) {
            newBanner = countedChangedBanner
            scheduleBannerClear(countedChangedBanner.id)
        } else if (newlyTrimmed.isNotEmpty()) {
            val segTitle = routine.segments.firstOrNull { it.segmentId == newlyTrimmed.first() }?.title ?: "Flexible step"
            audioEngine.playBookTrimmedCue()
            newBanner = createBanner("$segTitle trimmed — running behind", FeedbackKind.BOOK_TRIMMED)
            scheduleBannerClear(newBanner.id)
        } else if (newlyRestored.isNotEmpty()) {
            val segTitle = routine.segments.firstOrNull { it.segmentId == newlyRestored.first() }?.title ?: "Flexible step"
            audioEngine.playBookRestoredCue()
            newBanner = createBanner("Yay! $segTitle earned back!", FeedbackKind.BOOK_RESTORED)
            scheduleBannerClear(newBanner.id)
        } else if (newlyShrunk.isNotEmpty()) {
            val seg = routine.segments.firstOrNull { it.segmentId == newlyShrunk.first() }
            val segTitle = seg?.title ?: "Bonus time"
            newBanner = createBanner(
                "$segTitle shortened to fit — finish early to grow it back!",
                FeedbackKind.FLEX_SHRUNK
            )
            scheduleBannerClear(newBanner.id)
        }

        _uiState.update {
            it.copy(
                remainingMillisInSegment = remainingMs,
                overtimeMillisInSegment = overtimeMs,
                flexSchedule = newPlan,
                scheduleDeltaSeconds = delta,
                feedbackBanner = newBanner
            )
        }
    }

    fun markStepDone() {
        val state = _uiState.value
        if (state.routine == null || state.isFinished) return
        advanceCurrentStep()
    }

    private fun advanceCurrentStep() {
        val state = _uiState.value
        val routine = state.routine ?: return
        val currentSeg = routine.segments.getOrNull(state.currentSegmentIndex) ?: return

        // Close any active pause window before moving to the next step or finishing
        val nowElapsed = SystemClock.elapsedRealtime()
        closePauseWindowIfOpen(nowElapsed)

        val currentOvertimeMs = if (state.isRunning) {
            val signed = segmentEndElapsedRealtime - nowElapsed
            if (signed < 0L) -signed else 0L
        } else {
            state.overtimeMillisInSegment
        }

        val updatedOvertimeById = state.segmentOvertimeMillisById.toMutableMap().apply {
            if (currentOvertimeMs >= 1000L) {
                put(currentSeg.segmentId, currentOvertimeMs)
            } else {
                remove(currentSeg.segmentId)
            }
        }

        val updatedSaved = state.savedProgressBySegmentId.toMutableMap().apply {
            remove(currentSeg.segmentId)
        }
        val updatedCompleted = state.completedSegmentIds + currentSeg.segmentId
        val secondsUntilDeadline = computeSecondsUntilDeadline(state.effectiveTargetEpochMillis)
        val savedRemSecMapBeforeNext = buildSavedRemainingSecondsMap(updatedSaved)

        // Recompute flex schedule across ALL remaining unfinished steps
        val recomputedPlan = TreeGrowthEngine.computeFlexSchedule(
            segments = routine.segments,
            currentIndex = -1,
            remainingCurrentSegmentSeconds = 0,
            completedIds = updatedCompleted,
            secondsUntilTargetDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMapBeforeNext
        )

        val restoredSteps = state.trimmedSegmentIds - recomputedPlan.trimmedSegmentIds
        val expandedCounted = routine.segments.firstOrNull { seg ->
            seg.isCountedFlex &&
                (recomputedPlan.effectiveItemCounts[seg.segmentId] ?: 0) >
                (state.flexSchedule.effectiveItemCounts[seg.segmentId] ?: 0)
        }

        // Return to the earliest unfinished non-trimmed step (so finishing Pyjamas early returns to Hairdryer!)
        val nextIndex = TreeGrowthEngine.findEarliestUnfinishedIndex(
            segments = routine.segments,
            completedIds = updatedCompleted,
            trimmedIds = recomputedPlan.trimmedSegmentIds
        )

        if (nextIndex == null) {
            // Fold any saved overtime from trimmed/paused steps cleanly (if any existed)
            for ((segId, saved) in updatedSaved) {
                if (saved.overtimeMillis >= 1000L && segId !in updatedOvertimeById) {
                    updatedOvertimeById[segId] = saved.overtimeMillis
                }
            }
            finishRoutine(
                routine = routine,
                completedIds = updatedCompleted,
                segmentOvertimeById = updatedOvertimeById,
                flexPlan = recomputedPlan,
                priorTree = state.previousTreeState
            )
            return
        }

        val nextSeg = routine.segments[nextIndex]
        val restoredNext = updatedSaved.remove(nextSeg.segmentId)

        val nextRemainingMs: Long
        val nextOvertimeMs: Long
        val nextTotalMs: Long
        val nextItemCount: Int

        if (restoredNext != null) {
            nextRemainingMs = restoredNext.remainingMillis
            nextOvertimeMs = restoredNext.overtimeMillis
            nextTotalMs = restoredNext.totalMillis
            nextItemCount = restoredNext.activeItemCount
            warningPlayedSegmentId = if (restoredNext.warningPlayed) nextSeg.segmentId else null
            overtimeChimePlayedSegmentId = if (restoredNext.overtimeChimePlayed) nextSeg.segmentId else null
        } else {
            val nextDurationSec = if (nextSeg.flexible) {
                recomputedPlan.effectiveDurations[nextSeg.segmentId]?.coerceAtLeast(30) ?: nextSeg.effectivePlannedSeconds
            } else {
                nextSeg.effectivePlannedSeconds
            }
            nextItemCount = if (nextSeg.isCountedFlex) {
                recomputedPlan.effectiveItemCounts[nextSeg.segmentId]?.coerceAtLeast(1) ?: nextSeg.flexUnitCount
            } else {
                1
            }
            nextTotalMs = nextDurationSec * 1000L
            nextRemainingMs = nextTotalMs
            nextOvertimeMs = 0L
            warningPlayedSegmentId = null
            overtimeChimePlayedSegmentId = null
        }

        segmentEndElapsedRealtime = nowElapsed + nextRemainingMs - nextOvertimeMs

        val nextRemSec = if (nextRemainingMs > 0L) ((nextRemainingMs + 999L) / 1000L).toInt() else 0
        val savedRemSecMapAfterNext = buildSavedRemainingSecondsMap(updatedSaved)
        val finalPlan = TreeGrowthEngine.computeFlexSchedule(
            segments = routine.segments,
            currentIndex = nextIndex,
            remainingCurrentSegmentSeconds = nextRemSec,
            completedIds = updatedCompleted,
            secondsUntilTargetDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMapAfterNext
        )
        val delta = computeScheduleDelta(
            segments = routine.segments,
            currentIndex = nextIndex,
            remainingCurrentSec = nextRemSec,
            completedIds = updatedCompleted,
            flexPlan = finalPlan,
            secondsUntilDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMapAfterNext
        )

        val banner = when {
            expandedCounted != null -> {
                val newCnt = recomputedPlan.effectiveItemCounts[expandedCounted.segmentId] ?: expandedCounted.flexUnitCount
                audioEngine.playBookRestoredCue()
                createBanner("Awesome speed! Earned back $newCnt ${expandedCounted.title}!", FeedbackKind.BOOK_RESTORED)
            }
            restoredSteps.isNotEmpty() -> {
                val restoredTitle = routine.segments.firstOrNull { it.segmentId == restoredSteps.first() }?.title ?: "Extra step"
                audioEngine.playBookRestoredCue()
                createBanner("Awesome speed! $restoredTitle is back!", FeedbackKind.BOOK_RESTORED)
            }
            restoredNext != null -> {
                audioEngine.playStarPopChime(currentSeg.soundCue)
                createBanner("Star for ${currentSeg.title}! Back to ${nextSeg.title}", FeedbackKind.STAR_EARNED)
            }
            else -> {
                audioEngine.playStarPopChime(currentSeg.soundCue)
                createBanner("Star earned for ${currentSeg.title}!", FeedbackKind.STAR_EARNED)
            }
        }
        scheduleBannerClear(banner.id)

        _uiState.update {
            it.copy(
                currentSegmentIndex = nextIndex,
                currentSegmentActiveItemCount = nextItemCount,
                remainingMillisInSegment = nextRemainingMs,
                overtimeMillisInSegment = nextOvertimeMs,
                totalMillisInSegment = nextTotalMs,
                completedSegmentIds = updatedCompleted,
                savedProgressBySegmentId = updatedSaved,
                segmentOvertimeMillisById = updatedOvertimeById,
                flexSchedule = finalPlan,
                scheduleDeltaSeconds = delta,
                isRunning = true,
                starBurstCounter = it.starBurstCounter + 1,
                feedbackBanner = banner
            )
        }
    }

    private fun finishRoutine(
        routine: Routine,
        completedIds: Set<String>,
        segmentOvertimeById: Map<String, Long>,
        flexPlan: FlexSchedulePlan,
        priorTree: TreeGrowthState
    ) {
        tickerJob?.cancel()
        val nowElapsed = SystemClock.elapsedRealtime()
        closePauseWindowIfOpen(nowElapsed)
        val activeElapsedMillis = (nowElapsed - routineStartElapsedRealtime - totalPausedMillis).coerceAtLeast(0L)

        val deadline = _uiState.value.effectiveTargetEpochMillis
        val onTime = TreeGrowthEngine.isOverallRoutineOnTime(
            effectiveTargetEpochMillis = deadline,
            completionEpochMillis = System.currentTimeMillis(),
            activeElapsedMillis = activeElapsedMillis,
            plannedRoutineMillis = plannedRoutineMillis
        )

        val newTotalOnTime = priorTree.totalOnTimeCompletions + if (onTime) 1 else 0
        val newTotalCompletions = priorTree.totalCompletions + 1
        val afterTree = TreeGrowthEngine.evaluate(newTotalOnTime, newTotalCompletions)
        val leveledUp = onTime && afterTree.stage != priorTree.stage

        _uiState.update {
            it.copy(
                completedSegmentIds = completedIds,
                savedProgressBySegmentId = emptyMap(),
                segmentOvertimeMillisById = segmentOvertimeById,
                flexSchedule = flexPlan,
                remainingMillisInSegment = 0L,
                overtimeMillisInSegment = 0L,
                isRunning = false,
                isFinished = true,
                finishedOnTime = onTime,
                starBurstCounter = it.starBurstCounter + 1,
                updatedTreeState = afterTree,
                leveledUpTree = leveledUp,
                updatedRoutineOnTimeCount = routine.onTimeCompletions + if (onTime) 1 else 0,
                feedbackBanner = null
            )
        }

        audioEngine.playRoutineCelebration(onTime)

        // Only record persistent completion stats on recurring saved routines immediately.
        // Saved one-time routines auto-clear on exit unless promoted via keepOneTimeAsDaily().
        if (routine.id.isNotBlank() && !routine.oneTime) {
            viewModelScope.launch {
                val result = repository.recordRoutineCompletion(
                    userId = currentUserId,
                    routineId = routine.id,
                    finishedOnTime = onTime
                )
                if (result.isFailure) {
                    _uiState.update {
                        it.copy(syncError = "Celebration saved locally — cloud sync will retry when online.")
                    }
                }
            }
        }
    }

    /**
     * Promotes a finished one-time adventure (e.g., Baking Cookies) into a saved Daily Routine.
     */
    fun keepOneTimeAsDaily() {
        val state = _uiState.value
        val routine = state.routine ?: return
        if (!routine.oneTime || state.oneTimeKeptAsDaily) return

        val promoted = routine.copy(oneTime = false)
        _uiState.update {
            it.copy(
                routine = promoted,
                oneTimeKeptAsDaily = true
            )
        }

        viewModelScope.launch {
            if (promoted.id.isNotBlank()) {
                repository.updateRoutine(currentUserId, promoted)
                repository.recordRoutineCompletion(currentUserId, promoted.id, state.finishedOnTime)
            } else {
                val created = repository.createRoutine(currentUserId, promoted)
                val newId = created.getOrNull()
                if (!newId.isNullOrBlank()) {
                    repository.recordRoutineCompletion(currentUserId, newId, state.finishedOnTime)
                }
            }
        }
    }

    /**
     * Cleans up a finished one-time routine if it was saved earlier and not promoted to daily,
     * then stops the timer cleanly.
     */
    fun exitRoutine() {
        val state = _uiState.value
        val routine = state.routine
        if (state.isFinished && routine != null && routine.oneTime && !state.oneTimeKeptAsDaily && routine.id.isNotBlank()) {
            viewModelScope.launch {
                repository.deleteRoutine(currentUserId, routine.id)
            }
        }
        stopRoutine()
    }

    fun togglePause() {
        val state = _uiState.value
        if (state.routine == null || state.isFinished) return
        val nowElapsed = SystemClock.elapsedRealtime()
        if (state.isRunning) {
            pauseStartedElapsedRealtime = nowElapsed
            val signedRemaining = segmentEndElapsedRealtime - nowElapsed
            val remaining = signedRemaining.coerceAtLeast(0L)
            val overtime = if (signedRemaining <= 0L) (-signedRemaining).coerceAtLeast(1L) else 0L
            _uiState.update {
                it.copy(
                    isRunning = false,
                    remainingMillisInSegment = remaining,
                    overtimeMillisInSegment = overtime
                )
            }
        } else {
            closePauseWindowIfOpen(nowElapsed)
            val signedRemaining = state.remainingMillisInSegment - state.overtimeMillisInSegment
            segmentEndElapsedRealtime = nowElapsed + signedRemaining
            _uiState.update { it.copy(isRunning = true) }
        }
    }

    fun addOneMinute() {
        val state = _uiState.value
        if (state.routine == null || state.isFinished) return
        val extraMs = 60_000L
        val nowElapsed = SystemClock.elapsedRealtime()
        val newSignedRemaining = if (state.isRunning) {
            segmentEndElapsedRealtime += extraMs
            segmentEndElapsedRealtime - nowElapsed
        } else {
            (state.remainingMillisInSegment - state.overtimeMillisInSegment) + extraMs
        }

        val newRemaining: Long
        val newOvertime: Long
        if (newSignedRemaining > 0L) {
            newRemaining = newSignedRemaining
            newOvertime = 0L
            // Re-arm the 00:00 overtime chime if adding time returned the step to a positive countdown
            overtimeChimePlayedSegmentId = null
        } else {
            newRemaining = 0L
            newOvertime = (-newSignedRemaining).coerceAtLeast(1L)
        }

        val newTotal = maxOf(state.totalMillisInSegment, newRemaining)
        _uiState.update { it.copy(totalMillisInSegment = newTotal) }
        updateTimingAndFlex(remainingMs = newRemaining, overtimeMs = newOvertime)
    }

    fun goToPreviousStep() {
        val state = _uiState.value
        val routine = state.routine ?: return
        if (state.isFinished || state.currentSegmentIndex <= 0) return

        val prevIndex = (state.currentSegmentIndex - 1).coerceAtLeast(0)
        val prevSeg = routine.segments[prevIndex]
        val currentSeg = routine.segments.getOrNull(state.currentSegmentIndex) ?: return

        val nowElapsed = SystemClock.elapsedRealtime()
        closePauseWindowIfOpen(nowElapsed)

        // Save current step's timer progress rather than throwing it away
        val updatedSaved = state.savedProgressBySegmentId.toMutableMap()
        if (currentSeg.segmentId !in state.completedSegmentIds) {
            updatedSaved[currentSeg.segmentId] = captureCurrentStepSnapshot(state, currentSeg, nowElapsed)
        }

        val restoredPrev = updatedSaved.remove(prevSeg.segmentId)
        val updatedCompleted = state.completedSegmentIds - prevSeg.segmentId
        val updatedOvertimeById = state.segmentOvertimeMillisById - prevSeg.segmentId

        val prevRemainingMs: Long
        val prevOvertimeMs: Long
        val prevTotalMs: Long
        val prevItemCount: Int
        if (restoredPrev != null) {
            prevRemainingMs = restoredPrev.remainingMillis
            prevOvertimeMs = restoredPrev.overtimeMillis
            prevTotalMs = restoredPrev.totalMillis
            prevItemCount = restoredPrev.activeItemCount
            warningPlayedSegmentId = if (restoredPrev.warningPlayed) prevSeg.segmentId else null
            overtimeChimePlayedSegmentId = if (restoredPrev.overtimeChimePlayed) prevSeg.segmentId else null
        } else {
            val prevDurationSec = prevSeg.effectivePlannedSeconds
            prevTotalMs = prevDurationSec * 1000L
            prevRemainingMs = prevTotalMs
            prevOvertimeMs = 0L
            prevItemCount = if (prevSeg.isCountedFlex) prevSeg.flexUnitCount else 1
            warningPlayedSegmentId = null
            overtimeChimePlayedSegmentId = null
        }

        segmentEndElapsedRealtime = nowElapsed + prevRemainingMs - prevOvertimeMs

        val prevRemSec = if (prevRemainingMs > 0L) ((prevRemainingMs + 999L) / 1000L).toInt() else 0
        val savedRemSecMap = buildSavedRemainingSecondsMap(updatedSaved)
        val secondsUntilDeadline = computeSecondsUntilDeadline(state.effectiveTargetEpochMillis)
        val newPlan = TreeGrowthEngine.computeFlexSchedule(
            segments = routine.segments,
            currentIndex = prevIndex,
            remainingCurrentSegmentSeconds = prevRemSec,
            completedIds = updatedCompleted,
            secondsUntilTargetDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap
        )
        val delta = computeScheduleDelta(
            segments = routine.segments,
            currentIndex = prevIndex,
            remainingCurrentSec = prevRemSec,
            completedIds = updatedCompleted,
            flexPlan = newPlan,
            secondsUntilDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap
        )

        _uiState.update {
            it.copy(
                currentSegmentIndex = prevIndex,
                currentSegmentActiveItemCount = prevItemCount,
                remainingMillisInSegment = prevRemainingMs,
                overtimeMillisInSegment = prevOvertimeMs,
                totalMillisInSegment = prevTotalMs,
                completedSegmentIds = updatedCompleted,
                savedProgressBySegmentId = updatedSaved,
                segmentOvertimeMillisById = updatedOvertimeById,
                flexSchedule = newPlan,
                scheduleDeltaSeconds = delta,
                isRunning = true
            )
        }
    }

    fun toggleMute() {
        val nextMuted = !audioEngine.isMuted
        audioEngine.isMuted = nextMuted
        _uiState.update { it.copy(isMuted = nextMuted) }
    }

    fun stopRoutine() {
        tickerJob?.cancel()
        bannerClearJob?.cancel()
        pauseStartedElapsedRealtime = null
        totalPausedMillis = 0L
        _uiState.value = ActiveTimerUiState(isMuted = audioEngine.isMuted)
    }

    private fun captureCurrentStepSnapshot(
        state: ActiveTimerUiState,
        currentSeg: RoutineSegment,
        nowElapsed: Long
    ): SavedStepProgress {
        val signedRemaining = if (state.isRunning) {
            segmentEndElapsedRealtime - nowElapsed
        } else {
            state.remainingMillisInSegment - state.overtimeMillisInSegment
        }
        val remaining = signedRemaining.coerceAtLeast(0L)
        val overtime = if (signedRemaining <= 0L) (-signedRemaining).coerceAtLeast(1L) else 0L
        return SavedStepProgress(
            remainingMillis = remaining,
            overtimeMillis = overtime,
            totalMillis = state.totalMillisInSegment,
            activeItemCount = state.currentSegmentActiveItemCount,
            warningPlayed = warningPlayedSegmentId == currentSeg.segmentId,
            overtimeChimePlayed = overtimeChimePlayedSegmentId == currentSeg.segmentId
        )
    }

    private fun buildSavedRemainingSecondsMap(
        savedMap: Map<String, SavedStepProgress>
    ): Map<String, Int> = savedMap.mapValues { (_, progress) -> progress.remainingSeconds }

    private fun closePauseWindowIfOpen(nowElapsed: Long) {
        val pausedAt = pauseStartedElapsedRealtime
        if (pausedAt != null) {
            totalPausedMillis += (nowElapsed - pausedAt).coerceAtLeast(0L)
            pauseStartedElapsedRealtime = null
        }
    }

    private fun buildInitialFlexBanner(
        routine: Routine,
        plan: FlexSchedulePlan
    ): TimerFeedbackBanner? {
        val shrunkCounted = routine.segments.firstOrNull {
            it.isCountedFlex && it.segmentId in plan.shrunkSegmentIds
        }
        return when {
            shrunkCounted != null -> {
                val count = plan.effectiveItemCounts[shrunkCounted.segmentId] ?: 1
                createBanner(
                    "Running late — ${shrunkCounted.title} set to $count of ${shrunkCounted.flexUnitCount}. Hurry to earn more!",
                    FeedbackKind.FLEX_SHRUNK
                )
            }
            plan.shrunkSegmentIds.isNotEmpty() -> createBanner(
                "Running late — bonus time shortened. Finish early to grow it back!",
                FeedbackKind.FLEX_SHRUNK
            )
            plan.trimmedSegmentIds.isNotEmpty() -> createBanner(
                "Running late — ${plan.trimmedSegmentIds.size} flexible step${if (plan.trimmedSegmentIds.size > 1) "s" else ""} trimmed. Hurry to earn it back!",
                FeedbackKind.BOOK_TRIMMED
            )
            else -> null
        }
    }

    private fun computeSecondsUntilDeadline(deadlineMillis: Long?): Int? {
        if (deadlineMillis == null) return null
        return ((deadlineMillis - System.currentTimeMillis()) / 1000L).toInt()
    }

    private fun computeScheduleDelta(
        segments: List<RoutineSegment>,
        currentIndex: Int,
        remainingCurrentSec: Int,
        completedIds: Set<String>,
        flexPlan: FlexSchedulePlan,
        secondsUntilDeadline: Int?,
        savedRemainingSecondsById: Map<String, Int>
    ): Int? {
        if (secondsUntilDeadline == null) return null
        val otherUnfinished = segments.indices
            .filter { idx ->
                idx != currentIndex &&
                    segments[idx].segmentId !in completedIds &&
                    segments[idx].segmentId !in flexPlan.trimmedSegmentIds
            }
            .sumOf { idx ->
                val seg = segments[idx]
                val savedRem = savedRemainingSecondsById[seg.segmentId]
                when {
                    savedRem != null -> savedRem.coerceAtLeast(0)
                    seg.flexible -> flexPlan.effectiveDurations[seg.segmentId] ?: seg.effectivePlannedSeconds
                    else -> seg.effectivePlannedSeconds
                }
            }
        val needed = remainingCurrentSec + otherUnfinished
        return secondsUntilDeadline - needed
    }

    private fun createBanner(message: String, kind: FeedbackKind): TimerFeedbackBanner {
        bannerSeq += 1L
        return TimerFeedbackBanner(id = bannerSeq, message = message, kind = kind)
    }

    private fun scheduleBannerClear(bannerId: Long) {
        bannerClearJob?.cancel()
        bannerClearJob = viewModelScope.launch {
            delay(3200L)
            _uiState.update { state ->
                if (state.feedbackBanner?.id == bannerId) state.copy(feedbackBanner = null) else state
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        tickerJob?.cancel()
        bannerClearJob?.cancel()
        audioEngine.release()
    }
}
