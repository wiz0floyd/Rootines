package com.example.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.ChimeAudioEngine
import com.example.audio.ChimeCue
import com.example.data.Routine
import com.example.data.RoutineSegment
import com.example.data.RoutineStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class RoutineEditorState(
    val editingRoutineId: String? = null,
    val title: String = "",
    val themeKey: String = "meadow",
    val targetTimeEnabled: Boolean = false,
    val targetHour: Int = 8,
    val targetMinute: Int = 0,
    val sortOrder: Int = 0,
    val onTimeCompletions: Int = 0,
    val totalCompletions: Int = 0,
    val segments: List<RoutineSegment> = emptyList(),
    val isSaving: Boolean = false,
    val errorMessage: String? = null
) {
    val totalDurationSeconds: Int
        get() = segments.sumOf { it.durationSeconds }
}

class RoutineEditorViewModel(
    private val repository: RoutineStore,
    private val currentUserId: String,
    private val audioEngine: ChimeAudioEngine = ChimeAudioEngine()
) : ViewModel() {

    private val _state = MutableStateFlow(RoutineEditorState())
    val state: StateFlow<RoutineEditorState> = _state.asStateFlow()

    fun initNewRoutine(nextSortOrder: Int) {
        _state.value = RoutineEditorState(
            editingRoutineId = null,
            title = "",
            themeKey = "meadow",
            targetTimeEnabled = false,
            targetHour = 8,
            targetMinute = 0,
            sortOrder = nextSortOrder.coerceIn(0, 1000),
            segments = listOf(
                RoutineSegment(
                    segmentId = newSegmentId(),
                    title = "Potty",
                    iconKey = "potty",
                    durationSeconds = 180,
                    colorKey = "sky",
                    flexible = false,
                    soundCue = "bubbles"
                ),
                RoutineSegment(
                    segmentId = newSegmentId(),
                    title = "Brush Teeth",
                    iconKey = "brush_teeth",
                    durationSeconds = 120,
                    colorKey = "mint",
                    flexible = false,
                    soundCue = "chime"
                )
            )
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
            themeKey = routine.themeKey,
            targetTimeEnabled = routine.targetTimeEnabled,
            targetHour = routine.targetHour,
            targetMinute = routine.targetMinute,
            sortOrder = routine.sortOrder,
            onTimeCompletions = routine.onTimeCompletions,
            totalCompletions = routine.totalCompletions,
            segments = uniqueSegments
        )
    }

    fun updateTitle(value: String) {
        _state.update { it.copy(title = value.take(60), errorMessage = null) }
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

    fun moveSegment(fromIndex: Int, toIndex: Int) {
        _state.update { current ->
            if (fromIndex == toIndex) return@update current
            if (fromIndex !in current.segments.indices || toIndex !in current.segments.indices) {
                return@update current
            }
            val mutable = current.segments.toMutableList()
            val item = mutable.removeAt(fromIndex)
            mutable.add(toIndex, item)
            current.copy(segments = mutable)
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
            current.copy(segments = mutable, errorMessage = null)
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
            current.copy(segments = mutable, errorMessage = null)
        }
    }

    fun upsertSegment(segment: RoutineSegment, editIndex: Int?) {
        _state.update { current ->
            val sanitized = segment.copy(
                segmentId = segment.segmentId.ifBlank { newSegmentId() },
                title = segment.title.trim().take(40).ifBlank { "Step" },
                durationSeconds = segment.durationSeconds.coerceIn(30, 3600)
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
            current.copy(segments = mutable, errorMessage = null)
        }
    }

    fun previewChime(cueKey: String) {
        audioEngine.playCue(ChimeCue.fromKey(cueKey))
    }

    fun saveRoutine(onSaved: () -> Unit) {
        val current = _state.value
        if (current.isSaving) return
        val trimmedTitle = current.title.trim()
        if (trimmedTitle.isEmpty()) {
            _state.update { it.copy(errorMessage = "Please enter a name for this routine.") }
            return
        }
        if (current.segments.isEmpty()) {
            _state.update { it.copy(errorMessage = "Please add at least one step.") }
            return
        }

        _state.update { it.copy(isSaving = true, errorMessage = null) }
        val routineModel = Routine(
            id = current.editingRoutineId ?: "",
            userId = currentUserId,
            title = trimmedTitle,
            themeKey = current.themeKey,
            targetTimeEnabled = current.targetTimeEnabled,
            targetHour = current.targetHour,
            targetMinute = current.targetMinute,
            sortOrder = current.sortOrder,
            onTimeCompletions = current.onTimeCompletions,
            totalCompletions = current.totalCompletions,
            segments = current.segments
        )

        viewModelScope.launch {
            val result = if (current.editingRoutineId == null) {
                repository.createRoutine(currentUserId, routineModel).map { Unit }
            } else {
                repository.updateRoutine(currentUserId, routineModel)
            }
            if (result.isSuccess) {
                _state.update { it.copy(isSaving = false) }
                onSaved()
            } else {
                _state.update {
                    it.copy(
                        isSaving = false,
                        errorMessage = result.exceptionOrNull()?.localizedMessage
                            ?: "Could not save routine. Please check your connection."
                    )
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
