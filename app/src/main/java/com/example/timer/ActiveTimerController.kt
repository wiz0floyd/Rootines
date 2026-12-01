package com.example.timer

import android.content.Context
import android.util.Log
import com.example.audio.ChimeAudioEngine
import com.example.audio.ChimeCue
import com.example.data.Routine
import com.example.data.RoutineSegment
import com.example.data.RoutineStore
import com.example.data.RoutineStoreProvider
import com.example.domain.FlexSchedulePlan
import com.example.domain.TreeGrowthEngine
import com.example.domain.TreeGrowthState
import com.example.viewmodel.ActiveTimerUiState
import com.example.viewmodel.FeedbackKind
import com.example.viewmodel.SavedStepProgress
import com.example.viewmodel.TimerFeedbackBanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Process-wide singleton timer engine shared by TimerViewModel, RoutineTimerService,
 * notification quick actions, and RoutineBootReceiver.
 *
 * Uses wall-clock epoch timestamps (System.currentTimeMillis) and atomic disk persistence
 * so active routines continue counting seamlessly across app kills and phone restarts.
 */
class ActiveTimerController private constructor(
    private val appContext: Context
) {
    private val sessionStore = ActiveTimerSessionStore(appContext)
    private val audioEngine = ChimeAudioEngine()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(ActiveTimerUiState())
    val uiState: StateFlow<ActiveTimerUiState> = _uiState.asStateFlow()

    private var tickerJob: Job? = null
    private var bannerClearJob: Job? = null

    @Volatile
    var segmentEndEpochMillis: Long = 0L
        private set

    private var warningPlayedSegmentId: String? = null
    private var overtimeChimePlayedSegmentId: String? = null
    private var routineStartEpochMillis: Long = 0L
    private var pauseStartedEpochMillis: Long? = null
    private var totalPausedMillis: Long = 0L
    private var plannedRoutineMillis: Long = 0L
    private var bannerSeq: Long = 0L

    private var activeOwnerId: String = ""
    private var activeIsCloudMode: Boolean = false
    private var activeStore: RoutineStore? = null

    fun bindStore(store: RoutineStore, ownerId: String, isCloudMode: Boolean) {
        if (activeOwnerId.isEmpty() || activeOwnerId == ownerId) {
            activeStore = store
            if (activeOwnerId.isEmpty()) {
                activeOwnerId = ownerId
                activeIsCloudMode = isCloudMode
            }
        }
    }

    /**
     * Hydrates an in-progress routine from disk if not already active in memory.
     * When [expectedOwnerId] is non-null, only restores sessions belonging to that user/mode.
     */
    fun ensureRestoredFromDisk(
        expectedOwnerId: String? = null,
        expectedCloudMode: Boolean? = null,
        allowStartForegroundService: Boolean = false
    ): Boolean {
        val current = _uiState.value
        if (current.routine != null && !current.isFinished) {
            if (expectedOwnerId != null && activeOwnerId.isNotEmpty() && activeOwnerId != expectedOwnerId) {
                return false
            }
            if (expectedCloudMode != null && activeIsCloudMode != expectedCloudMode) {
                return false
            }
            if (current.isRunning && (tickerJob == null || tickerJob?.isActive != true)) {
                startTicker()
            }
            return true
        }

        val now = System.currentTimeMillis()
        val persisted = sessionStore.load(now) ?: return false
        if (expectedOwnerId != null && persisted.sessionOwnerId != expectedOwnerId) {
            return false
        }
        if (expectedCloudMode != null && persisted.isCloudMode != expectedCloudMode) {
            return false
        }

        activeOwnerId = persisted.sessionOwnerId
        activeIsCloudMode = persisted.isCloudMode
        routineStartEpochMillis = persisted.routineStartEpochMillis
        pauseStartedEpochMillis = persisted.pauseStartedEpochMillis
        totalPausedMillis = persisted.totalPausedMillis
        plannedRoutineMillis = persisted.routine.totalDurationSeconds * 1000L
        warningPlayedSegmentId = persisted.warningPlayedSegmentId
        overtimeChimePlayedSegmentId = persisted.overtimeChimePlayedSegmentId
        audioEngine.isMuted = persisted.isMuted

        val timing = ActiveTimerSessionStore.recalculateTiming(persisted, now)
        segmentEndEpochMillis = if (persisted.isRunning) {
            persisted.segmentEndEpochMillis
        } else {
            now + timing.remainingMillis - timing.overtimeMillis
        }

        val currentSeg = persisted.routine.segments.getOrNull(persisted.currentSegmentIndex)
        if (timing.overtimeMillis > 0L && currentSeg != null) {
            overtimeChimePlayedSegmentId = currentSeg.segmentId
        }

        val remSec = if (timing.remainingMillis > 0L) ((timing.remainingMillis + 999L) / 1000L).toInt() else 0
        val secondsUntilDeadline = computeSecondsUntilDeadline(persisted.effectiveTargetEpochMillis)
        val savedRemSecMap = buildSavedRemainingSecondsMap(persisted.savedProgressBySegmentId)
        val flexPlan = TreeGrowthEngine.computeFlexSchedule(
            segments = persisted.routine.segments,
            currentIndex = persisted.currentSegmentIndex,
            remainingCurrentSegmentSeconds = remSec,
            completedIds = persisted.completedSegmentIds,
            secondsUntilTargetDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap
        )
        val delta = computeScheduleDelta(
            segments = persisted.routine.segments,
            currentIndex = persisted.currentSegmentIndex,
            remainingCurrentSec = remSec,
            completedIds = persisted.completedSegmentIds,
            flexPlan = flexPlan,
            secondsUntilDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap
        )
        val priorTree = TreeGrowthEngine.evaluate(persisted.priorTreeOnTime, persisted.priorTreeTotal)

        _uiState.value = ActiveTimerUiState(
            routine = persisted.routine,
            currentSegmentIndex = persisted.currentSegmentIndex,
            currentSegmentActiveItemCount = persisted.currentSegmentActiveItemCount,
            remainingMillisInSegment = timing.remainingMillis,
            overtimeMillisInSegment = timing.overtimeMillis,
            totalMillisInSegment = persisted.totalMillisInSegment,
            completedSegmentIds = persisted.completedSegmentIds,
            savedProgressBySegmentId = persisted.savedProgressBySegmentId,
            segmentOvertimeMillisById = persisted.segmentOvertimeMillisById,
            flexSchedule = flexPlan,
            effectiveTargetEpochMillis = persisted.effectiveTargetEpochMillis,
            scheduleDeltaSeconds = delta,
            isRunning = persisted.isRunning,
            isMuted = persisted.isMuted,
            isFinished = false,
            finishedOnTime = false,
            oneTimeKeptAsDaily = false,
            starBurstCounter = persisted.completedSegmentIds.size,
            feedbackBanner = null,
            previousTreeState = priorTree,
            updatedTreeState = priorTree,
            updatedRoutineOnTimeCount = persisted.routine.onTimeCompletions
        )

        if (persisted.isRunning) {
            startTicker()
        }
        if (allowStartForegroundService) {
            RoutineTimerService.startOrUpdate(appContext)
        } else {
            RoutineNotificationHelper.postOrUpdateDirect(appContext, _uiState.value, segmentEndEpochMillis)
        }
        return true
    }

    fun startRoutine(
        routine: Routine,
        effectiveTargetEpochMillis: Long?,
        currentTotalOnTime: Int,
        currentTotalCompletions: Int,
        ownerId: String,
        isCloudMode: Boolean,
        store: RoutineStore
    ) {
        if (routine.segments.isEmpty()) return
        tickerJob?.cancel()
        bannerClearJob?.cancel()
        activeOwnerId = ownerId
        activeIsCloudMode = isCloudMode
        activeStore = store
        warningPlayedSegmentId = null
        overtimeChimePlayedSegmentId = null
        pauseStartedEpochMillis = null
        totalPausedMillis = 0L
        plannedRoutineMillis = routine.totalDurationSeconds * 1000L

        val secondsUntilDeadline = computeSecondsUntilDeadline(effectiveTargetEpochMillis)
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

        val nowEpoch = System.currentTimeMillis()
        routineStartEpochMillis = nowEpoch
        segmentEndEpochMillis = nowEpoch + firstDurationMs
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
        persistCurrentSession()
        startTicker()
        RoutineTimerService.startOrUpdate(appContext)
    }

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
        persistCurrentSession()
        RoutineNotificationHelper.postOrUpdateDirect(appContext, _uiState.value, segmentEndEpochMillis)

        if (persistToRoutine && updatedRoutine.id.isNotBlank()) {
            val repo = resolveStore()
            val ownerId = activeOwnerId
            scope.launch {
                val res = repo.updateRoutine(ownerId, updatedRoutine)
                if (res.isFailure) {
                    _uiState.update {
                        it.copy(syncError = "Look updated for this run — cloud save will retry when online.")
                    }
                }
            }
        }
    }

    fun switchToSegment(targetSegmentId: String) {
        val state = _uiState.value
        val routine = state.routine ?: return
        if (state.isFinished) return

        val targetIndex = routine.segments.indexOfFirst { it.segmentId == targetSegmentId }
        if (targetIndex < 0 || targetIndex == state.currentSegmentIndex) return

        val currentSeg = routine.segments.getOrNull(state.currentSegmentIndex) ?: return
        val targetSeg = routine.segments[targetIndex]

        val nowEpoch = System.currentTimeMillis()
        closePauseWindowIfOpen(nowEpoch)

        val currentSnapshot = captureCurrentStepSnapshot(state, currentSeg, nowEpoch)
        val updatedSaved = state.savedProgressBySegmentId.toMutableMap()
        if (currentSeg.segmentId !in state.completedSegmentIds) {
            updatedSaved[currentSeg.segmentId] = currentSnapshot
        }

        val updatedCompleted = state.completedSegmentIds - targetSeg.segmentId
        val updatedOvertimeById = state.segmentOvertimeMillisById - targetSeg.segmentId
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

        segmentEndEpochMillis = nowEpoch + targetRemainingMs - targetOvertimeMs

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
        persistCurrentSession()
        startTicker()
        RoutineTimerService.startOrUpdate(appContext)
    }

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

        val nowEpoch = System.currentTimeMillis()
        val liveRemainingMs = if (state.isRunning) {
            (segmentEndEpochMillis - nowEpoch).coerceAtLeast(0L)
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
        persistCurrentSession()
        RoutineNotificationHelper.postOrUpdateDirect(appContext, _uiState.value, segmentEndEpochMillis)
    }

    fun undoCompletedSegment(targetSegmentId: String) {
        val state = _uiState.value
        val routine = state.routine ?: return
        if (state.isFinished || targetSegmentId !in state.completedSegmentIds) return

        val targetSeg = routine.segments.firstOrNull { it.segmentId == targetSegmentId } ?: return
        val updatedCompleted = state.completedSegmentIds - targetSegmentId
        val updatedOvertimeById = state.segmentOvertimeMillisById - targetSegmentId

        val nowEpoch = System.currentTimeMillis()
        val liveRemainingMs = if (state.isRunning) {
            (segmentEndEpochMillis - nowEpoch).coerceAtLeast(0L)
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
        persistCurrentSession()
        RoutineNotificationHelper.postOrUpdateDirect(appContext, _uiState.value, segmentEndEpochMillis)
    }

    fun markStepDone(fromNotification: Boolean = false) {
        val state = _uiState.value
        if (state.routine == null || state.isFinished) return
        advanceCurrentStep(fromNotification = fromNotification)
    }

    fun togglePause(fromNotification: Boolean = false) {
        val state = _uiState.value
        if (state.routine == null || state.isFinished) return
        val nowEpoch = System.currentTimeMillis()
        if (state.isRunning) {
            pauseStartedEpochMillis = nowEpoch
            val signedRemaining = segmentEndEpochMillis - nowEpoch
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
            closePauseWindowIfOpen(nowEpoch)
            val signedRemaining = state.remainingMillisInSegment - state.overtimeMillisInSegment
            segmentEndEpochMillis = nowEpoch + signedRemaining
            _uiState.update { it.copy(isRunning = true) }
            startTicker()
        }
        persistCurrentSession()
        if (fromNotification) {
            RoutineNotificationHelper.postOrUpdateDirect(appContext, _uiState.value, segmentEndEpochMillis)
        } else {
            RoutineTimerService.startOrUpdate(appContext)
        }
    }

    fun addOneMinute() {
        val state = _uiState.value
        if (state.routine == null || state.isFinished) return
        val extraMs = 60_000L
        val nowEpoch = System.currentTimeMillis()
        val newSignedRemaining = if (state.isRunning) {
            segmentEndEpochMillis += extraMs
            segmentEndEpochMillis - nowEpoch
        } else {
            (state.remainingMillisInSegment - state.overtimeMillisInSegment) + extraMs
        }

        val newRemaining: Long
        val newOvertime: Long
        if (newSignedRemaining > 0L) {
            newRemaining = newSignedRemaining
            newOvertime = 0L
            overtimeChimePlayedSegmentId = null
        } else {
            newRemaining = 0L
            newOvertime = (-newSignedRemaining).coerceAtLeast(1L)
        }

        val newTotal = maxOf(state.totalMillisInSegment, newRemaining)
        _uiState.update { it.copy(totalMillisInSegment = newTotal) }
        updateTimingAndFlex(remainingMs = newRemaining, overtimeMs = newOvertime)
        persistCurrentSession()
        RoutineNotificationHelper.postOrUpdateDirect(appContext, _uiState.value, segmentEndEpochMillis)
    }

    fun goToPreviousStep() {
        val state = _uiState.value
        val routine = state.routine ?: return
        if (state.isFinished || state.currentSegmentIndex <= 0) return

        val prevIndex = (state.currentSegmentIndex - 1).coerceAtLeast(0)
        val prevSeg = routine.segments[prevIndex]
        val currentSeg = routine.segments.getOrNull(state.currentSegmentIndex) ?: return

        val nowEpoch = System.currentTimeMillis()
        closePauseWindowIfOpen(nowEpoch)

        val updatedSaved = state.savedProgressBySegmentId.toMutableMap()
        if (currentSeg.segmentId !in state.completedSegmentIds) {
            updatedSaved[currentSeg.segmentId] = captureCurrentStepSnapshot(state, currentSeg, nowEpoch)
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

        segmentEndEpochMillis = nowEpoch + prevRemainingMs - prevOvertimeMs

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
        persistCurrentSession()
        startTicker()
        RoutineTimerService.startOrUpdate(appContext)
    }

    fun toggleMute() {
        val nextMuted = !audioEngine.isMuted
        audioEngine.isMuted = nextMuted
        _uiState.update { it.copy(isMuted = nextMuted) }
        persistCurrentSession()
    }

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

        val repo = resolveStore()
        val ownerId = activeOwnerId
        scope.launch {
            if (promoted.id.isNotBlank()) {
                repo.updateRoutine(ownerId, promoted)
                repo.recordRoutineCompletion(ownerId, promoted.id, state.finishedOnTime)
            } else {
                val created = repo.createRoutine(ownerId, promoted)
                val newId = created.getOrNull()
                if (!newId.isNullOrBlank()) {
                    repo.recordRoutineCompletion(ownerId, newId, state.finishedOnTime)
                }
            }
        }
    }

    fun exitRoutine() {
        val state = _uiState.value
        val routine = state.routine
        if (state.isFinished && routine != null && routine.oneTime && !state.oneTimeKeptAsDaily && routine.id.isNotBlank()) {
            val repo = resolveStore()
            val ownerId = activeOwnerId
            scope.launch {
                repo.deleteRoutine(ownerId, routine.id)
            }
        }
        stopRoutine()
    }

    fun stopRoutine() {
        tickerJob?.cancel()
        bannerClearJob?.cancel()
        pauseStartedEpochMillis = null
        totalPausedMillis = 0L
        sessionStore.clear()
        _uiState.value = ActiveTimerUiState(isMuted = audioEngine.isMuted)
        RoutineTimerService.stop(appContext)
        RoutineNotificationHelper.cancelActiveNotification(appContext)
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                delay(150L)
                val state = _uiState.value
                val routine = state.routine ?: break
                if (!state.isRunning || state.isFinished) continue

                val signedRemainingMs = segmentEndEpochMillis - System.currentTimeMillis()
                val currentSeg = routine.segments.getOrNull(state.currentSegmentIndex) ?: break

                if (signedRemainingMs > 0L) {
                    val remainingSec = ((signedRemainingMs + 999L) / 1000L).toInt()
                    if (state.totalMillisInSegment > 45_000L &&
                        remainingSec == 30 &&
                        warningPlayedSegmentId != currentSeg.segmentId
                    ) {
                        warningPlayedSegmentId = currentSeg.segmentId
                        audioEngine.playWarningChime()
                        persistCurrentSession()
                    }
                    updateTimingAndFlex(remainingMs = signedRemainingMs, overtimeMs = 0L)
                } else {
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
                        persistCurrentSession()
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

    private fun advanceCurrentStep(fromNotification: Boolean) {
        val state = _uiState.value
        val routine = state.routine ?: return
        val currentSeg = routine.segments.getOrNull(state.currentSegmentIndex) ?: return

        val nowEpoch = System.currentTimeMillis()
        closePauseWindowIfOpen(nowEpoch)

        val currentOvertimeMs = if (state.isRunning) {
            val signed = segmentEndEpochMillis - nowEpoch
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

        val nextIndex = TreeGrowthEngine.findEarliestUnfinishedIndex(
            segments = routine.segments,
            completedIds = updatedCompleted,
            trimmedIds = recomputedPlan.trimmedSegmentIds
        )

        if (nextIndex == null) {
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
                priorTree = state.previousTreeState,
                fromNotification = fromNotification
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

        segmentEndEpochMillis = nowEpoch + nextRemainingMs - nextOvertimeMs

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
        persistCurrentSession()
        startTicker()
        if (fromNotification) {
            RoutineNotificationHelper.postOrUpdateDirect(appContext, _uiState.value, segmentEndEpochMillis)
        } else {
            RoutineTimerService.startOrUpdate(appContext)
        }
    }

    private fun finishRoutine(
        routine: Routine,
        completedIds: Set<String>,
        segmentOvertimeById: Map<String, Long>,
        flexPlan: FlexSchedulePlan,
        priorTree: TreeGrowthState,
        fromNotification: Boolean
    ) {
        tickerJob?.cancel()
        val nowEpoch = System.currentTimeMillis()
        closePauseWindowIfOpen(nowEpoch)
        val activeElapsedMillis = (nowEpoch - routineStartEpochMillis - totalPausedMillis).coerceAtLeast(0L)

        val deadline = _uiState.value.effectiveTargetEpochMillis
        val onTime = TreeGrowthEngine.isOverallRoutineOnTime(
            effectiveTargetEpochMillis = deadline,
            completionEpochMillis = nowEpoch,
            activeElapsedMillis = activeElapsedMillis,
            plannedRoutineMillis = plannedRoutineMillis
        )

        val newTotalOnTime = priorTree.totalOnTimeCompletions + if (onTime) 1 else 0
        val newTotalCompletions = priorTree.totalCompletions + 1
        val afterTree = TreeGrowthEngine.evaluate(newTotalOnTime, newTotalCompletions)
        val leveledUp = onTime && afterTree.stage != priorTree.stage

        // Clear active session immediately so rebooting won't resurrect a finished routine
        sessionStore.clear()
        RoutineTimerService.stop(appContext)
        RoutineNotificationHelper.cancelActiveNotification(appContext)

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
        if (fromNotification) {
            RoutineNotificationHelper.postCompletionNotification(
                context = appContext,
                routineTitle = routine.title,
                finishedOnTime = onTime
            )
        }

        if (routine.id.isNotBlank() && !routine.oneTime) {
            val repo = resolveStore()
            val ownerId = activeOwnerId
            scope.launch {
                val result = repo.recordRoutineCompletion(
                    userId = ownerId,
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

    private fun resolveStore(): RoutineStore {
        activeStore?.let { return it }
        val sessionKey = if (activeIsCloudMode) "cloud_$activeOwnerId" else "local_only"
        val resolved = RoutineStoreProvider.getOrCreate(
            context = appContext,
            isCloudMode = activeIsCloudMode,
            sessionKey = sessionKey
        )
        activeStore = resolved
        return resolved
    }

    private fun persistCurrentSession() {
        val state = _uiState.value
        val routine = state.routine
        if (routine == null || state.isFinished || activeOwnerId.isBlank()) {
            sessionStore.clear()
            return
        }
        try {
            val snapshot = PersistedTimerSession(
                routine = routine,
                currentSegmentIndex = state.currentSegmentIndex,
                currentSegmentActiveItemCount = state.currentSegmentActiveItemCount,
                totalMillisInSegment = state.totalMillisInSegment,
                segmentEndEpochMillis = segmentEndEpochMillis,
                pausedRemainingMillis = state.remainingMillisInSegment,
                pausedOvertimeMillis = state.overtimeMillisInSegment,
                isRunning = state.isRunning,
                isMuted = state.isMuted,
                routineStartEpochMillis = routineStartEpochMillis,
                pauseStartedEpochMillis = pauseStartedEpochMillis,
                totalPausedMillis = totalPausedMillis,
                effectiveTargetEpochMillis = state.effectiveTargetEpochMillis,
                completedSegmentIds = state.completedSegmentIds,
                savedProgressBySegmentId = state.savedProgressBySegmentId,
                segmentOvertimeMillisById = state.segmentOvertimeMillisById,
                warningPlayedSegmentId = warningPlayedSegmentId,
                overtimeChimePlayedSegmentId = overtimeChimePlayedSegmentId,
                priorTreeOnTime = state.previousTreeState.totalOnTimeCompletions,
                priorTreeTotal = state.previousTreeState.totalCompletions,
                sessionOwnerId = activeOwnerId,
                isCloudMode = activeIsCloudMode,
                savedAtEpochMillis = System.currentTimeMillis()
            )
            sessionStore.save(snapshot)
        } catch (e: Exception) {
            Log.w(TAG, "Could not persist active timer session", e)
        }
    }

    private fun captureCurrentStepSnapshot(
        state: ActiveTimerUiState,
        currentSeg: RoutineSegment,
        nowEpoch: Long
    ): SavedStepProgress {
        val signedRemaining = if (state.isRunning) {
            segmentEndEpochMillis - nowEpoch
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

    private fun closePauseWindowIfOpen(nowEpoch: Long) {
        val pausedAt = pauseStartedEpochMillis
        if (pausedAt != null) {
            totalPausedMillis += (nowEpoch - pausedAt).coerceAtLeast(0L)
            pauseStartedEpochMillis = null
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
        bannerClearJob = scope.launch {
            delay(3200L)
            _uiState.update { state ->
                if (state.feedbackBanner?.id == bannerId) state.copy(feedbackBanner = null) else state
            }
        }
    }

    companion object {
        private const val TAG = "ActiveTimerController"

        @Volatile
        private var instance: ActiveTimerController? = null

        fun getInstance(context: Context): ActiveTimerController {
            return instance ?: synchronized(this) {
                instance ?: ActiveTimerController(context.applicationContext).also { instance = it }
            }
        }
    }
}
