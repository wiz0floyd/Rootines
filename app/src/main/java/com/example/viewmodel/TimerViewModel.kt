package com.example.viewmodel

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.ChimeAudioEngine
import com.example.audio.ChimeCue
import com.example.data.Routine
import com.example.data.RoutineSegment
import com.example.data.RoutineStore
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
    BOOK_TRIMMED,
    BOOK_RESTORED
}

data class TimerFeedbackBanner(
    val id: Long,
    val message: String,
    val kind: FeedbackKind
)

data class ActiveTimerUiState(
    val routine: Routine? = null,
    val currentSegmentIndex: Int = 0,
    val remainingMillisInSegment: Long = 0L,
    val totalMillisInSegment: Long = 1L,
    val completedSegmentIds: Set<String> = emptySet(),
    val trimmedSegmentIds: Set<String> = emptySet(),
    val effectiveTargetEpochMillis: Long? = null,
    val scheduleDeltaSeconds: Int? = null, // positive = ahead, negative = late
    val isRunning: Boolean = false,
    val isMuted: Boolean = false,
    val isFinished: Boolean = false,
    val finishedOnTime: Boolean = false,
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

        val firstSeg = routine.segments.first()
        val firstDurationMs = firstSeg.durationSeconds * 1000L
        val secondsUntilDeadline = computeSecondsUntilDeadline(effectiveTargetEpochMillis)
        val initialTrimmed = TreeGrowthEngine.computeTrimmedSegmentIds(
            segments = routine.segments,
            currentIndex = 0,
            remainingCurrentSegmentSeconds = firstSeg.durationSeconds,
            completedIds = emptySet(),
            secondsUntilTargetDeadline = secondsUntilDeadline
        )
        val delta = computeScheduleDelta(
            segments = routine.segments,
            currentIndex = 0,
            remainingCurrentSec = firstSeg.durationSeconds,
            completedIds = emptySet(),
            trimmedIds = initialTrimmed,
            secondsUntilDeadline = secondsUntilDeadline
        )
        val treeNow = TreeGrowthEngine.evaluate(currentTotalOnTime, currentTotalCompletions)

        segmentEndElapsedRealtime = SystemClock.elapsedRealtime() + firstDurationMs
        _uiState.value = ActiveTimerUiState(
            routine = routine,
            currentSegmentIndex = 0,
            remainingMillisInSegment = firstDurationMs,
            totalMillisInSegment = firstDurationMs,
            completedSegmentIds = emptySet(),
            trimmedSegmentIds = initialTrimmed,
            effectiveTargetEpochMillis = effectiveTargetEpochMillis,
            scheduleDeltaSeconds = delta,
            isRunning = true,
            isMuted = audioEngine.isMuted,
            isFinished = false,
            finishedOnTime = false,
            starBurstCounter = 0,
            feedbackBanner = if (initialTrimmed.isNotEmpty()) {
                createBanner(
                    "Running late — ${initialTrimmed.size} flexible step${if (initialTrimmed.size > 1) "s" else ""} trimmed. Hurry to earn it back!",
                    FeedbackKind.BOOK_TRIMMED
                )
            } else {
                null
            },
            previousTreeState = treeNow,
            updatedTreeState = treeNow,
            updatedRoutineOnTimeCount = routine.onTimeCompletions
        )

        audioEngine.playCue(ChimeCue.fromKey(firstSeg.soundCue))
        startTicker()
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
                    updateTimingAndTrims(remainingMs)
                }
            }
        }
    }

    private fun updateTimingAndTrims(remainingMs: Long) {
        val state = _uiState.value
        val routine = state.routine ?: return
        val remainingSec = ((remainingMs + 999L) / 1000L).toInt()
        val secondsUntilDeadline = computeSecondsUntilDeadline(state.effectiveTargetEpochMillis)

        val newTrimmed = TreeGrowthEngine.computeTrimmedSegmentIds(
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
            trimmedIds = newTrimmed,
            secondsUntilDeadline = secondsUntilDeadline
        )

        val newlyTrimmed = newTrimmed - state.trimmedSegmentIds
        val newlyRestored = state.trimmedSegmentIds - newTrimmed

        var newBanner = state.feedbackBanner
        if (newlyTrimmed.isNotEmpty()) {
            val segTitle = routine.segments.firstOrNull { it.segmentId == newlyTrimmed.first() }?.title ?: "Flexible step"
            audioEngine.playBookTrimmedCue()
            newBanner = createBanner("$segTitle trimmed — running behind", FeedbackKind.BOOK_TRIMMED)
            scheduleBannerClear(newBanner.id)
        } else if (newlyRestored.isNotEmpty()) {
            val segTitle = routine.segments.firstOrNull { it.segmentId == newlyRestored.first() }?.title ?: "Flexible step"
            audioEngine.playBookRestoredCue()
            newBanner = createBanner("Yay! $segTitle earned back!", FeedbackKind.BOOK_RESTORED)
            scheduleBannerClear(newBanner.id)
        }

        _uiState.update {
            it.copy(
                remainingMillisInSegment = remainingMs,
                trimmedSegmentIds = newTrimmed,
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

        // Recompute trims after finishing current segment (finishing early may restore trimmed books!)
        val recomputedTrimmed = TreeGrowthEngine.computeTrimmedSegmentIds(
            segments = routine.segments,
            currentIndex = state.currentSegmentIndex,
            remainingCurrentSegmentSeconds = 0,
            completedIds = updatedCompleted,
            secondsUntilTargetDeadline = secondsUntilDeadline
        )

        val restoredSteps = state.trimmedSegmentIds - recomputedTrimmed

        // Find next non-completed, non-trimmed segment
        val nextIndex = routine.segments.indices.firstOrNull { idx ->
            idx > state.currentSegmentIndex &&
                routine.segments[idx].segmentId !in updatedCompleted &&
                routine.segments[idx].segmentId !in recomputedTrimmed
        }

        if (nextIndex == null) {
            finishRoutine(
                routine = routine,
                completedIds = updatedCompleted,
                trimmedIds = recomputedTrimmed,
                priorTree = state.previousTreeState
            )
            return
        }

        val nextSeg = routine.segments[nextIndex]
        val nextDurationMs = nextSeg.durationSeconds * 1000L
        segmentEndElapsedRealtime = SystemClock.elapsedRealtime() + nextDurationMs
        warningPlayedSegmentId = null

        val finalTrimmed = TreeGrowthEngine.computeTrimmedSegmentIds(
            segments = routine.segments,
            currentIndex = nextIndex,
            remainingCurrentSegmentSeconds = nextSeg.durationSeconds,
            completedIds = updatedCompleted,
            secondsUntilTargetDeadline = secondsUntilDeadline
        )
        val delta = computeScheduleDelta(
            segments = routine.segments,
            currentIndex = nextIndex,
            remainingCurrentSec = nextSeg.durationSeconds,
            completedIds = updatedCompleted,
            trimmedIds = finalTrimmed,
            secondsUntilDeadline = secondsUntilDeadline
        )

        val banner = if (restoredSteps.isNotEmpty()) {
            val restoredTitle = routine.segments.firstOrNull { it.segmentId == restoredSteps.first() }?.title ?: "Extra step"
            audioEngine.playBookRestoredCue()
            createBanner("Awesome speed! $restoredTitle is back!", FeedbackKind.BOOK_RESTORED)
        } else {
            audioEngine.playStarPopChime(currentSeg.soundCue)
            createBanner("Star earned for ${currentSeg.title}!", FeedbackKind.STAR_EARNED)
        }
        scheduleBannerClear(banner.id)

        _uiState.update {
            it.copy(
                currentSegmentIndex = nextIndex,
                remainingMillisInSegment = nextDurationMs,
                totalMillisInSegment = nextDurationMs,
                completedSegmentIds = updatedCompleted,
                trimmedSegmentIds = finalTrimmed,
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
        trimmedIds: Set<String>,
        priorTree: TreeGrowthState
    ) {
        tickerJob?.cancel()
        val deadline = _uiState.value.effectiveTargetEpochMillis
        val onTime = if (deadline != null) {
            System.currentTimeMillis() <= deadline + 59_000L // generous 59s grace within minute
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
                trimmedSegmentIds = trimmedIds,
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

        if (routine.id.isNotBlank()) {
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
        updateTimingAndTrims(newRemaining)
    }

    fun goToPreviousStep() {
        val state = _uiState.value
        val routine = state.routine ?: return
        if (state.isFinished || state.currentSegmentIndex <= 0) return

        val prevIndex = (state.currentSegmentIndex - 1).coerceAtLeast(0)
        val prevSeg = routine.segments[prevIndex]
        val prevDurationMs = prevSeg.durationSeconds * 1000L
        val updatedCompleted = state.completedSegmentIds - prevSeg.segmentId

        segmentEndElapsedRealtime = SystemClock.elapsedRealtime() + prevDurationMs
        warningPlayedSegmentId = null

        val secondsUntilDeadline = computeSecondsUntilDeadline(state.effectiveTargetEpochMillis)
        val newTrimmed = TreeGrowthEngine.computeTrimmedSegmentIds(
            segments = routine.segments,
            currentIndex = prevIndex,
            remainingCurrentSegmentSeconds = prevSeg.durationSeconds,
            completedIds = updatedCompleted,
            secondsUntilTargetDeadline = secondsUntilDeadline
        )
        val delta = computeScheduleDelta(
            segments = routine.segments,
            currentIndex = prevIndex,
            remainingCurrentSec = prevSeg.durationSeconds,
            completedIds = updatedCompleted,
            trimmedIds = newTrimmed,
            secondsUntilDeadline = secondsUntilDeadline
        )

        _uiState.update {
            it.copy(
                currentSegmentIndex = prevIndex,
                remainingMillisInSegment = prevDurationMs,
                totalMillisInSegment = prevDurationMs,
                completedSegmentIds = updatedCompleted,
                trimmedSegmentIds = newTrimmed,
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

    private fun computeSecondsUntilDeadline(deadlineMillis: Long?): Int? {
        if (deadlineMillis == null) return null
        return ((deadlineMillis - System.currentTimeMillis()) / 1000L).toInt()
    }

    private fun computeScheduleDelta(
        segments: List<RoutineSegment>,
        currentIndex: Int,
        remainingCurrentSec: Int,
        completedIds: Set<String>,
        trimmedIds: Set<String>,
        secondsUntilDeadline: Int?
    ): Int? {
        if (secondsUntilDeadline == null) return null
        val upcomingUnfinished = segments.indices
            .filter { idx -> idx > currentIndex && segments[idx].segmentId !in completedIds && segments[idx].segmentId !in trimmedIds }
            .sumOf { segments[it].durationSeconds }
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
