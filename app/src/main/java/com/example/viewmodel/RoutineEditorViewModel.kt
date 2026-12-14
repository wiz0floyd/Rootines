package com.example.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.ChimeAudioEngine
import com.example.audio.ChimeCue
import com.example.data.Routine
import com.example.data.RoutineSegment
import com.example.data.RoutineStore
import com.example.data.ScheduleDays
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class RoutineEditorState(
    val editingRoutineId: String? = null,
    val title: String = "",
    val iconKey: String = "star",
    val hasExplicitIconKey: Boolean = false,
    val themeKey: String = "meadow",
    val targetTimeEnabled: Boolean = false,
    val targetHour: Int = 8,
    val targetMinute: Int = 0,
    val targetDays: List<Int> = emptyList(),
    val startReminderEnabled: Boolean = false,
    val startReminderMinutesBefore: Int = Routine.USE_DEFAULT_REMINDER_MINUTES,
    val sortOrder: Int = 0,
    val oneTime: Boolean = false,
    val assignedChildIds: List<String> = emptyList(),
    val onTimeCompletions: Int = 0,
    val totalCompletions: Int = 0,
    val childOnTimeCounts: Map<String, Int> = emptyMap(),
    val childTotalCounts: Map<String, Int> = emptyMap(),
    val segments: List<RoutineSegment> = emptyList(),
    val isSaving: Boolean = false,
    val errorMessage: String? = null
) {
    val totalDurationSeconds: Int
        get() = segments.sumOf { it.effectivePlannedSeconds }
}

class RoutineEditorViewModel(
    private val repository: RoutineStore,
    private val currentUserId: String,
    private val audioEngine: ChimeAudioEngine = ChimeAudioEngine()
) : ViewModel() {

    private val _state = MutableStateFlow(RoutineEditorState())
    val state: StateFlow<RoutineEditorState> = _state.asStateFlow()

    fun initNewRoutine(
        nextSortOrder: Int,
        defaultAssignedChildIds: List<String> = emptyList()
    ) {
        val defaultThemeKey = "meadow"
        val defaultCardColor = com.example.ui.theme.RoutinePalettes.defaultSegmentColorKeyFor(defaultThemeKey)
        val initialSegments = listOf(
            RoutineSegment(
                segmentId = newSegmentId(),
                title = "Potty",
                iconKey = "potty",
                durationSeconds = 180,
                colorKey = defaultCardColor,
                flexible = false,
                soundCue = "bubbles"
            ),
            RoutineSegment(
                segmentId = newSegmentId(),
                title = "Brush Teeth",
                iconKey = "brush_teeth",
                durationSeconds = 120,
                colorKey = defaultCardColor,
                flexible = false,
                soundCue = "chime"
            )
        )
        _state.value = RoutineEditorState(
            editingRoutineId = null,
            title = "",
            iconKey = initialSegments.lastOrNull()?.iconKey ?: "star",
            hasExplicitIconKey = false,
            themeKey = defaultThemeKey,
            targetTimeEnabled = false,
            targetHour = 8,
            targetMinute = 0,
            targetDays = emptyList(),
            startReminderEnabled = false,
            startReminderMinutesBefore = Routine.USE_DEFAULT_REMINDER_MINUTES,
            sortOrder = nextSortOrder.coerceIn(0, 1000),
            oneTime = false,
            assignedChildIds = defaultAssignedChildIds.distinct(),
            segments = initialSegments
        )
    }

    fun initOneTimeTemplate(
        template: Routine,
        nextSortOrder: Int,
        defaultAssignedChildIds: List<String> = emptyList()
    ) {
        val uniqueSegments = template.segments.map { seg ->
            seg.copy(segmentId = newSegmentId())
        }
        _state.value = RoutineEditorState(
            editingRoutineId = null,
            title = template.title,
            iconKey = template.resolvedIconKey(),
            hasExplicitIconKey = template.iconKey.isNotBlank(),
            themeKey = template.themeKey,
            targetTimeEnabled = template.targetTimeEnabled,
            targetHour = template.targetHour,
            targetMinute = template.targetMinute,
            targetDays = emptyList(),
            startReminderEnabled = template.startReminderEnabled,
            startReminderMinutesBefore = template.startReminderMinutesBefore,
            sortOrder = nextSortOrder.coerceIn(0, 1000),
            oneTime = true,
            assignedChildIds = defaultAssignedChildIds.distinct(),
            segments = uniqueSegments
        )
    }

    fun initEditRoutine(routine: Routine) {
        val seenIds = mutableSetOf<String>()
        val uniqueSegments = routine.segments.map { seg ->
            val cleanId = if (seg.segmentId.isNotBlank() && seenIds.add(seg.segmentId)) {
                seg.segmentId
            } else {
                newSegmentId().also { seenIds.add(it) }
            }
            seg.copy(segmentId = cleanId)
        }
        _state.value = RoutineEditorState(
            editingRoutineId = routine.id,
            title = routine.title,
            iconKey = routine.resolvedIconKey(),
            hasExplicitIconKey = true,
            themeKey = routine.themeKey,
            targetTimeEnabled = routine.targetTimeEnabled,
            targetHour = routine.targetHour,
            targetMinute = routine.targetMinute,
            targetDays = ScheduleDays.normalize(routine.targetDays),
            startReminderEnabled = routine.startReminderEnabled,
            startReminderMinutesBefore = routine.startReminderMinutesBefore,
            sortOrder = routine.sortOrder,
            oneTime = routine.oneTime,
            assignedChildIds = routine.assignedChildIds.distinct(),
            onTimeCompletions = routine.onTimeCompletions,
            totalCompletions = routine.totalCompletions,
            childOnTimeCounts = routine.childOnTimeCounts,
            childTotalCounts = routine.childTotalCounts,
            segments = uniqueSegments
        )
    }

    fun updateTitle(value: String) {
        _state.update { it.copy(title = value.take(60), errorMessage = null) }
    }

    fun updateIconKey(key: String) {
        val cleanKey = key.trim().ifBlank { "star" }.take(40)
        _state.update { it.copy(iconKey = cleanKey, hasExplicitIconKey = true, errorMessage = null) }
    }

    fun updateThemeKey(key: String) {
        _state.update { it.copy(themeKey = key) }
    }

    fun updateTargetTimeEnabled(enabled: Boolean) {
        _state.update { it.copy(targetTimeEnabled = enabled) }
    }

    fun updateTargetTime(hour: Int, minute: Int) {
        _state.update {
            it.copy(
                targetHour = hour.coerceIn(0, 23),
                targetMinute = minute.coerceIn(0, 59)
            )
        }
    }

    fun toggleTargetDay(isoDay: Int) {
        if (isoDay !in ScheduleDays.MONDAY..ScheduleDays.SUNDAY) return
        _state.update { current ->
            val activeSet = if (current.targetDays.isEmpty()) {
                (ScheduleDays.MONDAY..ScheduleDays.SUNDAY).toMutableList()
            } else {
                current.targetDays.toMutableList()
            }
            if (isoDay in activeSet) {
                // Keep at least one day selected; deselecting the last day reverts to Every Day
                if (activeSet.size <= 1) {
                    return@update current.copy(targetDays = emptyList())
                }
                activeSet.remove(isoDay)
            } else {
                activeSet.add(isoDay)
            }
            current.copy(targetDays = ScheduleDays.normalize(activeSet))
        }
    }

    fun setTargetDaysPreset(days: List<Int>) {
        _state.update { it.copy(targetDays = ScheduleDays.normalize(days)) }
    }

    fun updateStartReminderEnabled(enabled: Boolean) {
        _state.update { it.copy(startReminderEnabled = enabled) }
    }

    fun updateStartReminderMinutesBefore(minutes: Int) {
        _state.update {
            it.copy(
                startReminderMinutesBefore = minutes.coerceIn(Routine.USE_DEFAULT_REMINDER_MINUTES, 120)
            )
        }
    }

    fun updateOneTime(enabled: Boolean) {
        _state.update { it.copy(oneTime = enabled) }
    }

    fun selectAllChildren() {
        _state.update { it.copy(assignedChildIds = emptyList()) }
    }

    fun toggleAssignedChild(childId: String, allChildIds: List<String> = emptyList()) {
        _state.update { current ->
            val currentList = current.assignedChildIds
            val updated = if (currentList.isEmpty()) {
                // Switching from "All Kids" to specifically this child
                listOf(childId)
            } else if (childId in currentList) {
                currentList.filterNot { it == childId }
            } else {
                (currentList + childId).distinct()
            }
            // If every known child is selected, normalize to emptyList ("All Kids")
            val normalized = if (allChildIds.size > 1 && updated.size >= allChildIds.size && allChildIds.all { it in updated }) {
                emptyList()
            } else {
                updated
            }
            current.copy(assignedChildIds = normalized)
        }
    }

    fun moveSegment(fromIndex: Int, toIndex: Int) {
        _state.update { current ->
            if (fromIndex == toIndex) return@update current
            if (fromIndex !in current.segments.indices || toIndex !in current.segments.indices) {
                return@update current
            }
            val mutable = current.segments.toMutableList()
            val item = mutable.removeAt(fromIndex)
            mutable.add(toIndex, item)
            current.copy(
                segments = mutable,
                iconKey = resolveIconAfterSegmentChange(current, mutable)
            )
        }
    }

    fun duplicateSegment(index: Int) {
        _state.update { current ->
            if (index !in current.segments.indices) return@update current
            if (current.segments.size >= 25) {
                return@update current.copy(errorMessage = "A routine can have up to 25 steps.")
            }
            val original = current.segments[index]
            val copy = original.copy(segmentId = newSegmentId())
            val mutable = current.segments.toMutableList()
            mutable.add(index + 1, copy)
            current.copy(
                segments = mutable,
                iconKey = resolveIconAfterSegmentChange(current, mutable),
                errorMessage = null
            )
        }
    }

    fun deleteSegment(index: Int) {
        _state.update { current ->
            if (index !in current.segments.indices) return@update current
            if (current.segments.size <= 1) {
                return@update current.copy(errorMessage = "A routine needs at least one step.")
            }
            val mutable = current.segments.toMutableList()
            mutable.removeAt(index)
            current.copy(
                segments = mutable,
                iconKey = resolveIconAfterSegmentChange(current, mutable),
                errorMessage = null
            )
        }
    }

    fun upsertSegment(segment: RoutineSegment, editIndex: Int?) {
        _state.update { current ->
            val safeUnitCount = if (segment.flexible) segment.flexUnitCount.coerceIn(1, 12) else 1
            val safeUnitSec = if (safeUnitCount > 1) segment.flexUnitSeconds.coerceIn(30, 3600) else 0
            val safeDuration = if (safeUnitCount > 1 && safeUnitSec >= 30) {
                (safeUnitCount * safeUnitSec).coerceIn(30, 7200)
            } else {
                segment.durationSeconds.coerceIn(30, 7200)
            }
            val sanitized = segment.copy(
                segmentId = segment.segmentId.ifBlank { newSegmentId() },
                title = segment.title.trim().take(40).ifBlank { "Step" },
                durationSeconds = safeDuration,
                flexUnitCount = safeUnitCount,
                flexUnitSeconds = safeUnitSec
            )
            val mutable = current.segments.toMutableList()
            if (editIndex != null && editIndex in mutable.indices) {
                mutable[editIndex] = sanitized
            } else {
                if (mutable.size >= 25) {
                    return@update current.copy(errorMessage = "A routine can have up to 25 steps.")
                }
                mutable.add(sanitized)
            }
            current.copy(
                segments = mutable,
                iconKey = resolveIconAfterSegmentChange(current, mutable),
                errorMessage = null
            )
        }
    }

    private fun resolveIconAfterSegmentChange(
        current: RoutineEditorState,
        nextSegments: List<RoutineSegment>
    ): String {
        if (current.hasExplicitIconKey) return current.iconKey
        val lastIcon = nextSegments.lastOrNull()?.iconKey?.trim().orEmpty()
        return lastIcon.ifEmpty { current.iconKey.ifBlank { "star" } }.take(40)
    }

    fun previewChime(cueKey: String) {
        audioEngine.playCue(ChimeCue.fromKey(cueKey))
    }

    fun saveRoutine(onSaved: () -> Unit) {
        saveRoutineInternal(startImmediately = false) { _ -> onSaved() }
    }

    fun saveAndStartOneTime(onReadyToStart: (Routine) -> Unit) {
        saveRoutineInternal(startImmediately = true, onReady = onReadyToStart)
    }

    private fun saveRoutineInternal(
        startImmediately: Boolean,
        onReady: (Routine) -> Unit
    ) {
        val current = _state.value
        if (current.isSaving) return
        val trimmedTitle = current.title.trim().ifBlank {
            if (startImmediately && current.oneTime) "One-Time Adventure" else ""
        }
        if (trimmedTitle.isEmpty()) {
            _state.update { it.copy(errorMessage = "Please enter a name for this routine.") }
            return
        }
        if (current.segments.isEmpty()) {
            _state.update { it.copy(errorMessage = "Please add at least one step.") }
            return
        }

        val resolvedIcon = current.iconKey.trim()
            .ifBlank { current.segments.lastOrNull()?.iconKey?.trim().orEmpty() }
            .ifBlank { "star" }
            .take(40)

        if (startImmediately && current.oneTime && current.editingRoutineId == null) {
            val ephemeralRoutine = Routine(
                id = "",
                userId = currentUserId,
                title = trimmedTitle,
                iconKey = resolvedIcon,
                themeKey = current.themeKey,
                targetTimeEnabled = current.targetTimeEnabled,
                targetHour = current.targetHour,
                targetMinute = current.targetMinute,
                targetDays = emptyList(),
                startReminderEnabled = current.startReminderEnabled,
                startReminderMinutesBefore = current.startReminderMinutesBefore,
                sortOrder = current.sortOrder,
                oneTime = true,
                assignedChildIds = current.assignedChildIds,
                segments = current.segments
            )
            onReady(ephemeralRoutine)
            return
        }

        _state.update { it.copy(isSaving = true, errorMessage = null) }
        val routineModel = Routine(
            id = current.editingRoutineId ?: "",
            userId = currentUserId,
            title = trimmedTitle,
            iconKey = resolvedIcon,
            themeKey = current.themeKey,
            targetTimeEnabled = current.targetTimeEnabled,
            targetHour = current.targetHour,
            targetMinute = current.targetMinute,
            targetDays = if (current.oneTime) emptyList() else ScheduleDays.normalize(current.targetDays),
            startReminderEnabled = current.startReminderEnabled,
            startReminderMinutesBefore = current.startReminderMinutesBefore,
            sortOrder = current.sortOrder,
            oneTime = current.oneTime,
            assignedChildIds = current.assignedChildIds,
            onTimeCompletions = current.onTimeCompletions,
            totalCompletions = current.totalCompletions,
            childOnTimeCounts = current.childOnTimeCounts,
            childTotalCounts = current.childTotalCounts,
            segments = current.segments
        )

        viewModelScope.launch {
            if (current.editingRoutineId == null) {
                val createRes = repository.createRoutine(currentUserId, routineModel)
                if (createRes.isSuccess) {
                    val savedId = createRes.getOrThrow()
                    _state.update { it.copy(isSaving = false) }
                    onReady(routineModel.copy(id = savedId))
                } else {
                    _state.update {
                        it.copy(
                            isSaving = false,
                            errorMessage = createRes.exceptionOrNull()?.localizedMessage
                                ?: "Could not save routine. Please check your connection."
                        )
                    }
                }
            } else {
                val updateRes = repository.updateRoutine(currentUserId, routineModel)
                if (updateRes.isSuccess) {
                    _state.update { it.copy(isSaving = false) }
                    onReady(routineModel)
                } else {
                    _state.update {
                        it.copy(
                            isSaving = false,
                            errorMessage = updateRes.exceptionOrNull()?.localizedMessage
                                ?: "Could not save routine. Please check your connection."
                        )
                    }
                }
            }
        }
    }

    private fun newSegmentId(): String =
        "seg_${UUID.randomUUID().toString().replace("-", "").take(12)}"

    override fun onCleared() {
        super.onCleared()
        audioEngine.release()
    }
}
