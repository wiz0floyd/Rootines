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
    CARD_UPDATED
}

data class TimerFeedbackBanner(
    val id: Long,
    val message: String,
    val kind: FeedbackKind
)

data class ActiveTimerUiState(
    val routine: Routine? = null,
    val currentSegmentIndex: Int = 0,
    val currentSegmentActiveItemCount: Int = 1,
    val remainingMillisInSegment: Long = 0L,
    val totalMillisInSegment: Long = 1L,
    val completedSegmentIds: Set<String> = emptySet(),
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

    val remainingSecondsInSegment: Int
        get() = ((remainingMillisInSegment + 999L) / 1000L).toInt().coerceAtLeast(0)

    val segmentProgress: Float
        get() = if (totalMillisInSegment <= 0L) 0f
        else (remainingMillisInSegment.toFloat() / totalMillisInSegment.toFloat()).coerceIn(0f, 1f)

    val isFinalWarning: Boolean
        get() = totalMillisInSegment > 45_000L && remainingSecondsInSegment in 1..30

    val activeTotalStepsCount: Int
        get() = routine?.segments?.count { it.segmentId !in trimmedSegmentIds }?.coerceAtLeast(1) ?: 1

    val completedStepsCount: Int
        get() = completedSegmentIds.size

    val totalFlexibleCount: Int
        get() = routine?.segments?.count { it.flexible } ?: 0

    val keptFlexibleCount: Int
        get() = routine?.segments?.count { it.flexible && it.segmentId !in trimmedSegmentIds } ?: 0

    fun effectiveDurationFor(segment: RoutineSegment, index: Int): Int = when {
        index == currentSegmentIndex -> (totalMillisInSegment / 1000L).toInt().coerceAtLeast(1)
        segment.segmentId in trimmedSegmentIds -> 0
        else -> flexSchedule.effectiveDurations[segment.segmentId] ?: segment.effectivePlannedSeconds
    }

    fun effectiveItemCountFor(segment: RoutineSegment, index: Int): Int = when {
        !segment.isCountedFlex -> 1
        index == currentSegmentIndex -> currentSegmentActiveItemCount
        segment.segmentId in trimmedSegmentIds -> 0
        else -> flexSchedule.effectiveItemCounts[segment.segmentId] ?: segment.flexUnitCount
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
    private var addedExtraSecondsTotal: Int = 0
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
        addedExtraSecondsTotal = 0

        val secondsUntilDeadline = computeSecondsUntilDeadline(effectiveTargetEpochMillis)
        // Compute initial schedule from before step 0 so even if step 0 is flexible it gets right-sized
        val preStartPlan = TreeGrowthEngine.computeFlexSchedule(
            segments = routine.segments,
            currentIndex = -1,
            remainingCurrentSegmentSeconds = 0,
            completedIds = emptySet(),
            secondsUntilTargetDeadline = secondsUntilDeadline
        )
        val firstIndex = routine.segments.indices.firstOrNull { idx ->
            routine.segments[idx].segmentId !in preStartPlan.trimmedSegmentIds
        } ?: 0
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
            secondsUntilDeadline = secondsUntilDeadline
        )
        val treeNow = TreeGrowthEngine.evaluate(currentTotalOnTime, currentTotalCompletions)

        val initialBanner = buildInitialFlexBanner(routine, initialPlan)
        if (initialBanner != null) {
            scheduleBannerClear(initialBanner.id)
        }

        segmentEndElapsedRealtime = SystemClock.elapsedRealtime() + firstDurationMs
        _uiState.value = ActiveTimerUiState(
            routine = routine,
            currentSegmentIndex = firstIndex,
            currentSegmentActiveItemCount = firstItemCount,
            remainingMillisInSegment = firstDurationMs,
            totalMillisInSegment = firstDurationMs,
            completedSegmentIds = emptySet(),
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

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = viewModelScope.launch {
            while (isActive) {
                delay(100L)
                val state = _uiState.value
                val routine = state.routine ?: break
                if (!state.isRunning || state.isFinished) continue

                val remainingMs = (segmentEndElapsedRealtime - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                val remainingSec = ((remainingMs + 999L) / 1000L).toInt()
                val currentSeg = routine.segments.getOrNull(state.currentSegmentIndex) ?: break

                // Play soft 30-second gentle reminder chime once per longer segment
                if (state.totalMillisInSegment > 45_000L &&
                    remainingSec == 30 &&
                    warningPlayedSegmentId != currentSeg.segmentId
                ) {
                    warningPlayedSegmentId = currentSeg.segmentId
                    audioEngine.playWarningChime()
                }

                if (remainingMs <= 0L) {
                    advanceCurrentStep(completedByUser = false)
                } else {
                    updateTimingAndFlex(remainingMs)
                }
            }
        }
    }

    private fun updateTimingAndFlex(remainingMs: Long) {
        val state = _uiState.value
        val routine = state.routine ?: return
        val remainingSec = ((remainingMs + 999L) / 1000L).toInt()
        val secondsUntilDeadline = computeSecondsUntilDeadline(state.effectiveTargetEpochMillis)

        val newPlan = TreeGrowthEngine.computeFlexSchedule(
            segments = routine.segments,
            currentIndex = state.currentSegmentIndex,
            remainingCurrentSegmentSeconds = remainingSec,
            completedIds = state.completedSegmentIds,
            secondsUntilTargetDeadline = secondsUntilDeadline
        )
        val delta = computeScheduleDelta(
            segments = routine.segments,
            currentIndex = state.currentSegmentIndex,
            remainingCurrentSec = remainingSec,
            completedIds = state.completedSegmentIds,
            flexPlan = newPlan,
            secondsUntilDeadline = secondsUntilDeadline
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

        var newBanner = state.feedbackBanner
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
                flexSchedule = newPlan,
                scheduleDeltaSeconds = delta,
                feedbackBanner = newBanner
            )
        }
    }

    fun markStepDone() {
        val state = _uiState.value
        if (state.routine == null || state.isFinished) return
        advanceCurrentStep(completedByUser = true)
    }

    private fun advanceCurrentStep(completedByUser: Boolean) {
        val state = _uiState.value
        val routine = state.routine ?: return
        val currentSeg = routine.segments.getOrNull(state.currentSegmentIndex) ?: return

        val updatedCompleted = state.completedSegmentIds + currentSeg.segmentId
        val secondsUntilDeadline = computeSecondsUntilDeadline(state.effectiveTargetEpochMillis)

        // Recompute flex schedule after finishing current step (finishing early may expand/restore!)
        val recomputedPlan = TreeGrowthEngine.computeFlexSchedule(
            segments = routine.segments,
            currentIndex = state.currentSegmentIndex,
            remainingCurrentSegmentSeconds = 0,
            completedIds = updatedCompleted,
            secondsUntilTargetDeadline = secondsUntilDeadline
        )

        val restoredSteps = state.trimmedSegmentIds - recomputedPlan.trimmedSegmentIds
        val expandedCounted = routine.segments.firstOrNull { seg ->
            seg.isCountedFlex &&
                (recomputedPlan.effectiveItemCounts[seg.segmentId] ?: 0) >
                (state.flexSchedule.effectiveItemCounts[seg.segmentId] ?: 0)
        }

        // Find next non-completed, non-trimmed segment
        val nextIndex = routine.segments.indices.firstOrNull { idx ->
            idx > state.currentSegmentIndex &&
                routine.segments[idx].segmentId !in updatedCompleted &&
                routine.segments[idx].segmentId !in recomputedPlan.trimmedSegmentIds
        }

        if (nextIndex == null) {
            finishRoutine(
                routine = routine,
                completedIds = updatedCompleted,
                flexPlan = recomputedPlan,
                priorTree = state.previousTreeState
            )
            return
        }

        val nextSeg = routine.segments[nextIndex]
        val nextDurationSec = if (nextSeg.flexible) {
            recomputedPlan.effectiveDurations[nextSeg.segmentId]?.coerceAtLeast(30) ?: nextSeg.effectivePlannedSeconds
        } else {
            nextSeg.effectivePlannedSeconds
        }
        val nextItemCount = if (nextSeg.isCountedFlex) {
            recomputedPlan.effectiveItemCounts[nextSeg.segmentId]?.coerceAtLeast(1) ?: nextSeg.flexUnitCount
        } else {
            1
        }
        val nextDurationMs = nextDurationSec * 1000L
        segmentEndElapsedRealtime = SystemClock.elapsedRealtime() + nextDurationMs
        warningPlayedSegmentId = null

        val finalPlan = TreeGrowthEngine.computeFlexSchedule(
            segments = routine.segments,
            currentIndex = nextIndex,
            remainingCurrentSegmentSeconds = nextDurationSec,
            completedIds = updatedCompleted,
            secondsUntilTargetDeadline = secondsUntilDeadline
        )
        val delta = computeScheduleDelta(
            segments = routine.segments,
            currentIndex = nextIndex,
            remainingCurrentSec = nextDurationSec,
            completedIds = updatedCompleted,
            flexPlan = finalPlan,
            secondsUntilDeadline = secondsUntilDeadline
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
                remainingMillisInSegment = nextDurationMs,
                totalMillisInSegment = nextDurationMs,
                completedSegmentIds = updatedCompleted,
                flexSchedule = finalPlan,
                scheduleDeltaSeconds = delta,
                isRunning = true,
                starBurstCounter = it.starBurstCounter + 1,
                feedbackBanner = banner
            )
        }
        if (!completedByUser) {
            // Brief chime distinction already played via playStarPopChime
        }
    }

    private fun finishRoutine(
        routine: Routine,
        completedIds: Set<String>,
        flexPlan: FlexSchedulePlan,
        priorTree: TreeGrowthState
    ) {
        tickerJob?.cancel()
        val deadline = _uiState.value.effectiveTargetEpochMillis
        val onTime = if (deadline != null) {
            System.currentTimeMillis() <= deadline + 59_000L
        } else {
            addedExtraSecondsTotal == 0
        }

        val newTotalOnTime = priorTree.totalOnTimeCompletions + if (onTime) 1 else 0
        val newTotalCompletions = priorTree.totalCompletions + 1
        val afterTree = TreeGrowthEngine.evaluate(newTotalOnTime, newTotalCompletions)
        val leveledUp = onTime && afterTree.stage != priorTree.stage

        _uiState.update {
            it.copy(
                completedSegmentIds = completedIds,
                flexSchedule = flexPlan,
                remainingMillisInSegment = 0L,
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
        if (state.isRunning) {
            val remaining = (segmentEndElapsedRealtime - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            _uiState.update { it.copy(isRunning = false, remainingMillisInSegment = remaining) }
        } else {
            segmentEndElapsedRealtime = SystemClock.elapsedRealtime() + state.remainingMillisInSegment
            _uiState.update { it.copy(isRunning = true) }
        }
    }

    fun addOneMinute() {
        val state = _uiState.value
        if (state.routine == null || state.isFinished) return
        val extraMs = 60_000L
        addedExtraSecondsTotal += 60
        val newRemaining = if (state.isRunning) {
            segmentEndElapsedRealtime += extraMs
            (segmentEndElapsedRealtime - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        } else {
            state.remainingMillisInSegment + extraMs
        }
        val newTotal = maxOf(state.totalMillisInSegment, newRemaining)
        _uiState.update { it.copy(totalMillisInSegment = newTotal) }
        updateTimingAndFlex(newRemaining)
    }

    fun goToPreviousStep() {
        val state = _uiState.value
        val routine = state.routine ?: return
        if (state.isFinished || state.currentSegmentIndex <= 0) return

        val prevIndex = (state.currentSegmentIndex - 1).coerceAtLeast(0)
        val prevSeg = routine.segments[prevIndex]
        val prevDurationSec = prevSeg.effectivePlannedSeconds
        val prevDurationMs = prevDurationSec * 1000L
        val updatedCompleted = state.completedSegmentIds - prevSeg.segmentId

        segmentEndElapsedRealtime = SystemClock.elapsedRealtime() + prevDurationMs
        warningPlayedSegmentId = null

        val secondsUntilDeadline = computeSecondsUntilDeadline(state.effectiveTargetEpochMillis)
        val newPlan = TreeGrowthEngine.computeFlexSchedule(
            segments = routine.segments,
            currentIndex = prevIndex,
            remainingCurrentSegmentSeconds = prevDurationSec,
            completedIds = updatedCompleted,
            secondsUntilTargetDeadline = secondsUntilDeadline
        )
        val delta = computeScheduleDelta(
            segments = routine.segments,
            currentIndex = prevIndex,
            remainingCurrentSec = prevDurationSec,
            completedIds = updatedCompleted,
            flexPlan = newPlan,
            secondsUntilDeadline = secondsUntilDeadline
        )

        _uiState.update {
            it.copy(
                currentSegmentIndex = prevIndex,
                currentSegmentActiveItemCount = if (prevSeg.isCountedFlex) prevSeg.flexUnitCount else 1,
                remainingMillisInSegment = prevDurationMs,
                totalMillisInSegment = prevDurationMs,
                completedSegmentIds = updatedCompleted,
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
        _uiState.value = ActiveTimerUiState(isMuted = audioEngine.isMuted)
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
        secondsUntilDeadline: Int?
    ): Int? {
        if (secondsUntilDeadline == null) return null
        val upcomingUnfinished = segments.indices
            .filter { idx ->
                idx > currentIndex &&
                    segments[idx].segmentId !in completedIds &&
                    segments[idx].segmentId !in flexPlan.trimmedSegmentIds
            }
            .sumOf { idx ->
                val seg = segments[idx]
                if (seg.flexible) {
                    flexPlan.effectiveDurations[seg.segmentId] ?: seg.effectivePlannedSeconds
                } else {
                    seg.effectivePlannedSeconds
                }
            }
        val needed = remainingCurrentSec + upcomingUnfinished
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
