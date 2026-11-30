package com.example.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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

    val routinesState: StateFlow<UiState<List<Routine>>> =
        repository.observeRoutines(currentUserId)
            .onEach { list ->
                if (list.isEmpty() && !hasAttemptedSeed) {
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
            .stateIn(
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

    private fun seedDefaults() {
        viewModelScope.launch {
            val result = repository.seedSampleRoutinesIfEmpty(currentUserId)
            if (result.isFailure) {
                _actionMessage.value = "Could not load sample routines. Tap + to create one."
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
