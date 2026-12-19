package com.example.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ChildProfile
import com.example.data.CloudSyncStatus
import com.example.data.CustomSketchIcon
import com.example.data.Household
import com.example.data.Routine
import com.example.data.RoutineStore
import com.example.data.SyncCheckReport
import com.example.data.SyncDiagnosticsLogger
import com.example.data.SyncLogEntry
import com.example.domain.TreeGrowthEngine
import com.example.domain.TreeGrowthState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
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

@OptIn(ExperimentalCoroutinesApi::class)
class RoutineListViewModel(
    private val repository: RoutineStore,
    private val currentUserId: String,
    private val userDisplayName: String? = null
) : ViewModel() {

    private var hasAttemptedSeed = false

    private val _actionMessage = MutableStateFlow<String?>(null)
    val actionMessage: StateFlow<String?> = _actionMessage.asStateFlow()

    private val _isManualSyncing = MutableStateFlow(false)
    val isManualSyncing: StateFlow<Boolean> = _isManualSyncing.asStateFlow()

    private val _isRunningSyncCheck = MutableStateFlow(false)
    val isRunningSyncCheck: StateFlow<Boolean> = _isRunningSyncCheck.asStateFlow()

    private val _isHouseholdBusy = MutableStateFlow(false)
    val isHouseholdBusy: StateFlow<Boolean> = _isHouseholdBusy.asStateFlow()

    private val _selectedChildId = MutableStateFlow<String?>(null)
    val selectedChildId: StateFlow<String?> = _selectedChildId.asStateFlow()

    private val _routinesRetryTrigger = MutableStateFlow(0)

    val diagnosticLogs: StateFlow<List<SyncLogEntry>> = SyncDiagnosticsLogger.entries
    val syncCheckReport: StateFlow<SyncCheckReport?> = SyncDiagnosticsLogger.latestReport

    init {
        viewModelScope.launch {
            val res = repository.ensureHouseholdReady(currentUserId, userDisplayName)
            if (res.isFailure) {
                Log.w(TAG, "ensureHouseholdReady warning: ${res.exceptionOrNull()?.message}")
            }
        }
    }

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

    val household: StateFlow<Household?> = repository.observeHousehold(currentUserId)
        .catch { error ->
            if (error is CancellationException) throw error
            Log.w(TAG, "Error observing household", error)
            emit(null)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = null
        )

    val liveSyncEnabled: StateFlow<Boolean> = repository.observeLiveSyncEnabled(currentUserId)
        .catch { error ->
            if (error is CancellationException) throw error
            emit(repository.isCloudBacked)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = repository.isCloudBacked
        )

    val children: StateFlow<List<ChildProfile>> = repository.observeChildren(currentUserId)
        .onEach { list ->
            val current = _selectedChildId.value
            if (list.isNotEmpty() && (current == null || list.none { it.id == current })) {
                _selectedChildId.value = list.first().id
            }
        }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing children", firestoreError ?: error)
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyList()
        )

    val selectedChild: StateFlow<ChildProfile?> = combine(children, _selectedChildId) { list, id ->
        list.firstOrNull { it.id == id } ?: list.firstOrNull()
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = null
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

    private val rawRoutinesFlow = _routinesRetryTrigger.flatMapLatest {
        repository.observeRoutines(currentUserId)
            .onEach { list ->
                val currentSync = syncStatus.value
                val waitingForFirstCloudFetch = repository.isCloudBacked &&
                    (!currentSync.hasReceivedAuthoritativeSnapshot || (currentSync.isFromCache && currentSync.isOnline))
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

    val customIconUsageCounts: StateFlow<Map<String, Int>> = routinesState
        .map { state ->
            val routines = (state as? UiState.Success)?.data ?: return@map emptyMap()
            val counts = mutableMapOf<String, Int>()
            routines.forEach { routine ->
                val routineKey = routine.resolvedIconKey()
                if (CustomSketchIcon.isCustomIconKey(routineKey)) {
                    counts[routineKey] = (counts[routineKey] ?: 0) + 1
                }
                routine.segments.forEach { seg ->
                    if (CustomSketchIcon.isCustomIconKey(seg.iconKey)) {
                        counts[seg.iconKey] = (counts[seg.iconKey] ?: 0) + 1
                    }
                }
            }
            counts
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyMap()
        )

    val treeGrowthState: StateFlow<TreeGrowthState> =
        combine(selectedChild, routinesState) { child, state ->
            if (child != null) {
                TreeGrowthEngine.evaluate(child.onTimeCompletions, child.totalCompletions)
            } else if (state is UiState.Success) {
                val onTime = state.data.sumOf { it.onTimeCompletions }
                val total = state.data.sumOf { it.totalCompletions }
                TreeGrowthEngine.evaluate(onTime, total)
            } else {
                TreeGrowthEngine.evaluate(0, 0)
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = TreeGrowthEngine.evaluate(0, 0)
        )

    fun selectChild(childId: String) {
        _selectedChildId.value = childId
    }

    fun createChild(name: String, avatarIconKey: String, colorKey: String) {
        val cleanName = name.trim().take(30)
        if (cleanName.isBlank()) {
            _actionMessage.value = "Please enter a name for your child."
            return
        }
        viewModelScope.launch {
            val nextOrder = ((children.value.maxOfOrNull { it.sortOrder } ?: -1) + 1).coerceIn(0, 50)
            val res = repository.createChild(
                currentUserId,
                ChildProfile(
                    name = cleanName,
                    avatarIconKey = avatarIconKey,
                    colorKey = colorKey,
                    sortOrder = nextOrder
                )
            )
            if (res.isSuccess) {
                val newId = res.getOrThrow()
                _selectedChildId.value = newId
                _actionMessage.value = "Added $cleanName's growing tree!"
            } else {
                _actionMessage.value = res.exceptionOrNull()?.localizedMessage
                    ?: "Could not add child profile right now."
            }
        }
    }

    fun updateChild(child: ChildProfile) {
        val cleanName = child.name.trim().take(30)
        if (cleanName.isBlank()) {
            _actionMessage.value = "Please enter a name."
            return
        }
        viewModelScope.launch {
            val res = repository.updateChild(currentUserId, child.copy(name = cleanName))
            if (res.isSuccess) {
                _actionMessage.value = "Updated $cleanName's profile!"
            } else {
                _actionMessage.value = res.exceptionOrNull()?.localizedMessage
                    ?: "Could not update child profile."
            }
        }
    }

    fun adjustChildStars(
        childId: String,
        newOnTimeCompletions: Int,
        newTotalCompletions: Int,
        reasonKey: String
    ) {
        val childName = children.value.firstOrNull { it.id == childId }?.name?.ifBlank { "Child" } ?: "Child"
        val actor = userDisplayName?.takeIf { it.isNotBlank() } ?: "Parent"
        viewModelScope.launch {
            val res = repository.adjustChildStars(
                userId = currentUserId,
                childId = childId,
                newOnTimeCompletions = newOnTimeCompletions,
                newTotalCompletions = newTotalCompletions,
                reasonKey = reasonKey,
                actorName = actor
            )
            if (res.isSuccess) {
                val updated = res.getOrThrow()
                _actionMessage.value = if (updated.onTimeCompletions == 0 && updated.totalCompletions == 0) {
                    "Reset $childName's Growing Tree to 0 ★."
                } else {
                    "Updated $childName's tree to ${updated.onTimeCompletions} ★!"
                }
            } else {
                _actionMessage.value = res.exceptionOrNull()?.localizedMessage
                    ?: "Could not save star adjustment right now."
            }
        }
    }

    fun deleteChild(childId: String) {
        if (children.value.size <= 1) {
            _actionMessage.value = "Keep at least one child profile in your household."
            return
        }
        viewModelScope.launch {
            val res = repository.deleteChild(currentUserId, childId)
            if (res.isSuccess) {
                if (_selectedChildId.value == childId) {
                    _selectedChildId.value = children.value.firstOrNull { it.id != childId }?.id
                }
                _actionMessage.value = "Child profile removed."
            } else {
                _actionMessage.value = res.exceptionOrNull()?.localizedMessage
                    ?: "Could not remove child profile."
            }
        }
    }

    fun toggleLiveSync(enabled: Boolean) {
        viewModelScope.launch {
            val res = repository.setLiveSyncEnabled(currentUserId, enabled)
            if (res.isSuccess) {
                _actionMessage.value = if (enabled) {
                    "Live routine sync enabled across household devices!"
                } else {
                    "Live routine sync paused on this device."
                }
            } else {
                _actionMessage.value = "Could not update live sync preference."
            }
        }
    }

    fun updateHouseholdName(name: String) {
        val clean = name.trim().take(40)
        if (clean.isBlank()) return
        viewModelScope.launch {
            _isHouseholdBusy.value = true
            try {
                val res = repository.updateHouseholdName(currentUserId, clean)
                if (res.isSuccess) {
                    _actionMessage.value = "Household renamed to \"$clean\""
                } else {
                    _actionMessage.value = res.exceptionOrNull()?.localizedMessage
                        ?: "Could not rename household."
                }
            } finally {
                _isHouseholdBusy.value = false
            }
        }
    }

    fun regenerateJoinCode() {
        if (_isHouseholdBusy.value) return
        viewModelScope.launch {
            _isHouseholdBusy.value = true
            try {
                val res = repository.regenerateJoinCode(currentUserId)
                if (res.isSuccess) {
                    _actionMessage.value = "New household join code created!"
                } else {
                    _actionMessage.value = res.exceptionOrNull()?.localizedMessage
                        ?: "Could not refresh join code."
                }
            } finally {
                _isHouseholdBusy.value = false
            }
        }
    }

    fun joinHouseholdByCode(code: String, onJoined: () -> Unit = {}) {
        if (_isHouseholdBusy.value) return
        viewModelScope.launch {
            _isHouseholdBusy.value = true
            try {
                val res = repository.joinHouseholdByCode(currentUserId, code, userDisplayName)
                if (res.isSuccess) {
                    val joined = res.getOrThrow()
                    hasAttemptedSeed = true
                    _selectedChildId.value = null
                    _actionMessage.value = "Joined \"${joined.name}\"! All household routines are syncing now."
                    onJoined()
                } else {
                    _actionMessage.value = res.exceptionOrNull()?.localizedMessage
                        ?: "Could not join household with that code."
                }
            } finally {
                _isHouseholdBusy.value = false
            }
        }
    }

    fun leaveHousehold() {
        if (_isHouseholdBusy.value) return
        viewModelScope.launch {
            _isHouseholdBusy.value = true
            try {
                val res = repository.leaveHousehold(currentUserId, userDisplayName)
                if (res.isSuccess) {
                    _selectedChildId.value = null
                    _actionMessage.value = "Left shared household and started your own family space."
                } else {
                    _actionMessage.value = res.exceptionOrNull()?.localizedMessage
                        ?: "Could not leave household right now."
                }
            } finally {
                _isHouseholdBusy.value = false
            }
        }
    }

    fun syncNow() {
        if (_isManualSyncing.value) return
        viewModelScope.launch {
            _isManualSyncing.value = true
            try {
                val res = repository.syncNow(currentUserId)
                if (res.isSuccess) {
                    if (routinesState.value is UiState.Error) {
                        _routinesRetryTrigger.value = _routinesRetryTrigger.value + 1
                    }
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

    fun runSyncCheck() {
        if (_isRunningSyncCheck.value) return
        viewModelScope.launch {
            _isRunningSyncCheck.value = true
            try {
                val report = repository.runSyncDiagnostics(currentUserId)
                SyncDiagnosticsLogger.setLatestReport(report)
                _actionMessage.value = when {
                    report.hasFailures -> "Sync Check found issues — inspect or share the log dump."
                    report.hasWarnings -> "Sync Check completed with warnings."
                    else -> "Sync Check passed all checks (${report.totalDurationMs}ms)!"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionMessage.value = e.localizedMessage ?: "Sync Check failed unexpectedly."
            } finally {
                _isRunningSyncCheck.value = false
            }
        }
    }

    fun restartSyncListeners() {
        repository.restartSyncListeners()
        _routinesRetryTrigger.value = _routinesRetryTrigger.value + 1
        _actionMessage.value = "Restarted cloud sync listeners."
    }

    fun clearDiagnosticLogs() {
        SyncDiagnosticsLogger.clear()
        _actionMessage.value = "Sync diagnostic log cleared."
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

    fun updateCustomIcon(
        iconId: String,
        label: String,
        strokesData: String,
        onSaved: (CustomSketchIcon) -> Unit = {}
    ) {
        if (iconId.isBlank()) {
            saveCustomIcon(label, strokesData, onSaved)
            return
        }
        viewModelScope.launch {
            val res = repository.saveCustomIcon(
                currentUserId,
                CustomSketchIcon(
                    id = iconId,
                    userId = currentUserId,
                    label = label.trim().take(30).ifBlank { "My Drawing" },
                    strokesData = strokesData
                )
            )
            if (res.isSuccess) {
                val saved = res.getOrThrow()
                onSaved(saved)
                _actionMessage.value = "Updated \"${saved.label}\"!"
            } else {
                _actionMessage.value = "Could not update drawing. Please try again."
            }
        }
    }

    fun duplicateCustomIcon(icon: CustomSketchIcon) {
        val base = icon.label.trim().ifBlank { "My Drawing" }
        val suffix = " (Copy)"
        val copyLabel = if (base.length + suffix.length <= 30) {
            "$base$suffix"
        } else {
            "${base.take(30 - suffix.length).trimEnd()}$suffix"
        }
        saveCustomIcon(label = copyLabel, strokesData = icon.strokesData)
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

    private fun currentOrderedRoutines(): List<Routine>? {
        val baseList = (routinesState.value as? UiState.Success)?.data ?: return null
        val pendingOrder = _pendingOrderIds.value ?: return baseList
        val byId = baseList.associateBy { it.id }
        return pendingOrder.mapNotNull { byId[it] } + baseList.filter { it.id !in pendingOrder }
    }

    fun moveRoutineLocally(fromIndex: Int, toIndex: Int) {
        val currentList = currentOrderedRoutines() ?: return
        val activeChildId = selectedChild.value?.id
        val visibleDaily = currentList.filter { !it.oneTime && it.isAssignedTo(activeChildId) }
        if (fromIndex == toIndex) return
        if (fromIndex !in visibleDaily.indices || toIndex !in visibleDaily.indices) return

        val reorderedVisible = visibleDaily.toMutableList()
        val moved = reorderedVisible.removeAt(fromIndex)
        reorderedVisible.add(toIndex, moved)

        val visibleSet = visibleDaily.map { it.id }.toSet()
        var visibleCursor = 0
        val mergedDaily = currentList.filter { !it.oneTime }.map { routine ->
            if (routine.id in visibleSet) reorderedVisible[visibleCursor++] else routine
        }
        val oneTimeList = currentList.filter { it.oneTime }
        _pendingOrderIds.value = mergedDaily.map { it.id } + oneTimeList.map { it.id }
    }

    fun commitRoutineOrder() {
        val pendingOrderSnapshot = _pendingOrderIds.value ?: return
        val orderedList = currentOrderedRoutines() ?: run {
            _pendingOrderIds.value = null
            return
        }

        viewModelScope.launch {
            val res = repository.updateRoutineOrder(currentUserId, orderedList)
            if (_pendingOrderIds.value == pendingOrderSnapshot) {
                _pendingOrderIds.value = null
            }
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
            iconKey = routine.resolvedIconKey(),
            sortOrder = nextSortOrder,
            oneTime = false,
            assignedChildIds = routine.assignedChildIds,
            onTimeCompletions = 0,
            totalCompletions = 0,
            lastCompletedOnTime = false,
            lastCompletedAt = null,
            childOnTimeCounts = emptyMap(),
            childTotalCounts = emptyMap(),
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
