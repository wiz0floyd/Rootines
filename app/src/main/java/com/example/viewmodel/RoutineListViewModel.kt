package com.example.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.CloudSyncStatus
import com.example.data.CustomSketchIcon
import com.example.data.Routine
import com.example.data.RoutineStore
import com.example.domain.TreeGrowthEngine
import com.example.domain.TreeGrowthState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

class RoutineListViewModel(
    private val repository: RoutineStore,
    private val currentUserId: String
) : ViewModel() {

    private var hasAttemptedSeed = false

    private val _actionMessage = MutableStateFlow<String?>(null)
    val actionMessage: StateFlow<String?> = _actionMessage.asStateFlow()

    private val _isManualSyncing = MutableStateFlow(false)
    val isManualSyncing: StateFlow<Boolean> = _isManualSyncing.asStateFlow()

    val syncStatus: StateFlow<CloudSyncStatus> = repository.observeSyncStatus()
        .onEach { status ->
            val err = status.snackbarError
            if (!err.isNullOrBlank()) {
                _actionMessage.value = err
                repository.clearSnackbarError()
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = CloudSyncStatus()
        )

    val customIcons: StateFlow<List<CustomSketchIcon>> = repository.observeCustomIcons(currentUserId)
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing custom icons", firestoreError ?: error)
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyList()
        )

    val customIconsByKey: StateFlow<Map<String, CustomSketchIcon>> = customIcons
        .map { list -> list.associateBy { it.iconKey } }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyMap()
        )

    // Optimistic routine ID order while dragging and persisting sortOrder updates
    private val _pendingOrderIds = MutableStateFlow<List<String>?>(null)

    private val rawRoutinesFlow = repository.observeRoutines(currentUserId)
        .onEach { list ->
            val currentSync = syncStatus.value
            val waitingForFirstCloudFetch = currentSync.isFromCache && currentSync.isOnline
            if (list.isEmpty() && !hasAttemptedSeed && !waitingForFirstCloudFetch) {
                hasAttemptedSeed = true
                seedDefaults()
            }
        }
        .map<List<Routine>, UiState<List<Routine>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing routines", rootError)
            emit(UiState.Error(rootError.message ?: "Unable to load routines right now."))
        }

    val routinesState: StateFlow<UiState<List<Routine>>> =
        combine(rawRoutinesFlow, _pendingOrderIds) { state, pendingOrder ->
            if (state is UiState.Success && pendingOrder != null) {
                val byId = state.data.associateBy { it.id }
                val ordered = pendingOrder.mapNotNull { byId[it] } +
                    state.data.filter { it.id !in pendingOrder }
                UiState.Success(ordered)
            } else {
                state
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val treeGrowthState: StateFlow<TreeGrowthState> = routinesState
        .map { state ->
            when (state) {
                is UiState.Success -> {
                    val onTime = state.data.sumOf { it.onTimeCompletions }
                    val total = state.data.sumOf { it.totalCompletions }
                    TreeGrowthEngine.evaluate(onTime, total)
                }
                else -> TreeGrowthEngine.evaluate(0, 0)
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = TreeGrowthEngine.evaluate(0, 0)
        )

    fun syncNow() {
        if (_isManualSyncing.value) return
        viewModelScope.launch {
            _isManualSyncing.value = true
            try {
                val res = repository.syncNow(currentUserId)
                if (res.isSuccess) {
                    _actionMessage.value = "All routines synced to cloud!"
                } else {
                    _actionMessage.value = res.exceptionOrNull()?.localizedMessage
                        ?: "Could not reach cloud right now. Changes stay safely saved on this device."
                }
            } finally {
                _isManualSyncing.value = false
            }
        }
    }

    private fun seedDefaults() {
        viewModelScope.launch {
            val result = repository.seedSampleRoutinesIfEmpty(currentUserId)
            if (result.isFailure) {
                _actionMessage.value = "Could not load sample routines. Tap + to create one."
            }
        }
    }

    fun saveCustomIcon(
        label: String,
        strokesData: String,
        onSaved: (CustomSketchIcon) -> Unit = {}
    ) {
        viewModelScope.launch {
            val res = repository.saveCustomIcon(
                currentUserId,
                CustomSketchIcon(
                    userId = currentUserId,
                    label = label.trim().take(30).ifBlank { "Custom Icon" },
                    strokesData = strokesData
                )
            )
            if (res.isSuccess) {
                val saved = res.getOrThrow()
                onSaved(saved)
                _actionMessage.value = "Saved icon \"${saved.label}\"!"
            } else {
                _actionMessage.value = "Could not save custom icon. Please try again."
            }
        }
    }

    fun deleteCustomIcon(iconId: String) {
        viewModelScope.launch {
            val res = repository.deleteCustomIcon(currentUserId, iconId)
            if (res.isSuccess) {
                _actionMessage.value = "Custom icon removed."
            } else {
                _actionMessage.value = "Could not remove custom icon."
            }
        }
    }

    suspend fun exportCustomIconsJson(): Result<String> = repository.exportCustomIconsJson(currentUserId)

    fun importCustomIconsJson(json: String) {
        viewModelScope.launch {
            val result = repository.importCustomIconsJson(currentUserId, json)
            if (result.isSuccess) {
                val count = result.getOrDefault(0)
                _actionMessage.value = "Imported $count custom icon${if (count == 1) "" else "s"}!"
            } else {
                _actionMessage.value = result.exceptionOrNull()?.localizedMessage
                    ?: "Could not import custom icons. Make sure it's a valid Rootines icon JSON file."
            }
        }
    }

    fun moveRoutineLocally(fromIndex: Int, toIndex: Int) {
        val currentList = (routinesState.value as? UiState.Success)?.data ?: return
        val dailyList = currentList.filter { !it.oneTime }
        val oneTimeList = currentList.filter { it.oneTime }
        if (fromIndex == toIndex) return
        if (fromIndex !in dailyList.indices || toIndex !in dailyList.indices) return
        val mutableIds = dailyList.map { it.id }.toMutableList()
        val moved = mutableIds.removeAt(fromIndex)
        mutableIds.add(toIndex, moved)
        _pendingOrderIds.value = mutableIds + oneTimeList.map { it.id }
    }

    fun commitRoutineOrder() {
        val orderedList = (routinesState.value as? UiState.Success)?.data ?: run {
            _pendingOrderIds.value = null
            return
        }
        if (_pendingOrderIds.value == null) return

        viewModelScope.launch {
            val res = repository.updateRoutineOrder(currentUserId, orderedList)
            _pendingOrderIds.value = null
            if (res.isFailure) {
                _actionMessage.value = "Could not save new routine order."
            }
        }
    }

    fun duplicateRoutine(routine: Routine) {
        val currentList = (routinesState.value as? UiState.Success)?.data ?: emptyList()
        val baseTitle = routine.title.trim().ifBlank { "Routine" }
        val suffix = " (Copy)"
        val copyTitle = if (baseTitle.length + suffix.length <= 60) {
            "$baseTitle$suffix"
        } else {
            "${baseTitle.take(60 - suffix.length).trimEnd()}$suffix"
        }

        val copiedSegments = routine.segments.map { seg ->
            seg.copy(
                segmentId = "seg_${UUID.randomUUID().toString().replace("-", "").take(12)}"
            )
        }
        val nextSortOrder = ((currentList.maxOfOrNull { it.sortOrder } ?: -1) + 1).coerceIn(0, 1000)

        val copy = routine.copy(
            id = "",
            userId = currentUserId,
            title = copyTitle,
            sortOrder = nextSortOrder,
            oneTime = false,
            onTimeCompletions = 0,
            totalCompletions = 0,
            lastCompletedOnTime = false,
            lastCompletedAt = null,
            segments = copiedSegments,
            createdAt = null,
            updatedAt = null
        )

        viewModelScope.launch {
            val result = repository.createRoutine(currentUserId, copy)
            if (result.isSuccess) {
                _actionMessage.value = "Copied \"${routine.title}\""
            } else {
                _actionMessage.value = "Could not copy routine. Please try again."
            }
        }
    }

    fun deleteRoutine(routineId: String) {
        viewModelScope.launch {
            val result = repository.deleteRoutine(currentUserId, routineId)
            if (result.isFailure) {
                _actionMessage.value = "Could not delete routine. Please try again."
            } else {
                _actionMessage.value = "Routine removed."
            }
        }
    }

    suspend fun exportBackupJson(): Result<String> = repository.exportBackupJson(currentUserId)

    fun importBackupJson(json: String) {
        viewModelScope.launch {
            val result = repository.importBackupJson(currentUserId, json)
            if (result.isSuccess) {
                val count = result.getOrDefault(0)
                _actionMessage.value = "Restored $count routine${if (count == 1) "" else "s"} from backup!"
            } else {
                _actionMessage.value = result.exceptionOrNull()?.localizedMessage
                    ?: "Could not restore backup file. Make sure it's a valid Rootines JSON backup."
            }
        }
    }

    fun showMessage(message: String) {
        _actionMessage.value = message
    }

    fun clearMessage() {
        _actionMessage.value = null
    }

    private companion object {
        const val TAG = "RoutineListVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
