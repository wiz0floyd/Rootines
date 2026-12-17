package com.example.timer

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.example.audio.ChimeAudioEngine
import com.example.audio.ChimeCue
import com.example.data.ChildProfile
import com.example.data.LiveRoutineSession
import com.example.data.Routine
import com.example.data.RoutineSegment
import com.example.data.RoutineStore
import com.example.data.RoutineStoreProvider
import com.example.data.SyncDiagnosticsLogger
import com.example.data.SyncLogCategory
import com.example.domain.FlexSchedulePlan
import com.example.domain.TreeGrowthEngine
import com.example.domain.TreeGrowthState
import com.example.viewmodel.ActiveTimerUiState
import com.example.viewmodel.FeedbackKind
import com.example.viewmodel.SavedStepProgress
import com.example.viewmodel.TimerFeedbackBanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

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
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val diskWriteMutex = Mutex()

    @Volatile
    private var cachedDeviceId: String? = null

    private val localDeviceId: String
        get() = cachedDeviceId ?: LiveTimerSyncBridge.getOrCreateDeviceId(appContext).also {
            cachedDeviceId = it
        }

    init {
        ioScope.launch {
            cachedDeviceId = LiveTimerSyncBridge.getOrCreateDeviceId(appContext)
            LiveTimerSyncBridge.loadCachedClockOffset(appContext)?.let { cached ->
                if (!isServerClockCalibrated) {
                    serverClockOffsetMillis = cached.offsetMillis
                    isServerClockCalibrated = true
                }
            }
        }
    }

    private sealed interface PendingLiveOp {
        data class Publish(val ownerId: String, val session: LiveRoutineSession) : PendingLiveOp
        data class Clear(val ownerId: String, val childId: String) : PendingLiveOp
    }

    private val _uiState = MutableStateFlow(ActiveTimerUiState())
    val uiState: StateFlow<ActiveTimerUiState> = _uiState.asStateFlow()

    private val _allSessions = MutableStateFlow<Map<String, ActiveTimerUiState>>(emptyMap())
    val allSessions: StateFlow<Map<String, ActiveTimerUiState>> = _allSessions.asStateFlow()

    private val _focusedChildId = MutableStateFlow<String?>(null)
    val focusedChildId: StateFlow<String?> = _focusedChildId.asStateFlow()

    private val _isLiveSyncEnabled = MutableStateFlow(true)
    val isLiveSyncEnabled: StateFlow<Boolean> = _isLiveSyncEnabled.asStateFlow()

    private val childSlots = LinkedHashMap<String, ChildTimerSlot>()
    private val lastKnownRevisionByChild = mutableMapOf<String, Long>()
    private val lastKnownWatermarkByChild = mutableMapOf<String, Long>()
    private val childColorById = mutableMapOf<String, String>()
    private val childProfileById = mutableMapOf<String, ChildProfile>()
    private val syncedRoutineById = mutableMapOf<String, Routine>()
    private val lastBgFlexTickSecByChild = mutableMapOf<String, Int>()
    private val publishQueueLock = Any()
    private val pendingLiveOpByChild = mutableMapOf<String, PendingLiveOp>()
    private val activePublishDrainJobByChild = mutableMapOf<String, Job>()

    private var tickerJob: Job? = null
    private var bannerClearJob: Job? = null
    private var liveSyncSessionsJob: Job? = null
    private var liveSyncPrefJob: Job? = null
    private var liveSyncChildrenJob: Job? = null
    private var liveSyncRoutinesJob: Job? = null
    private var liveSyncHouseholdJob: Job? = null
    private var clockCalibrationJob: Job? = null
    private var completionRecordJob: Job? = null
    private var flexibleStarPersistJob: Job? = null
    private var lastObservedHouseholdId: String? = null

    @Volatile
    var segmentEndEpochMillis: Long = 0L
        private set

    @Volatile
    private var serverClockOffsetMillis: Long = 0L

    @Volatile
    private var isServerClockCalibrated: Boolean = false

    @Volatile
    private var lastClockCalibrationElapsedMs: Long = 0L

    @Volatile
    private var isAppInForeground: Boolean = true

    private var warningPlayedSegmentId: String? = null
    private var overtimeChimePlayedSegmentId: String? = null
    private var routineStartEpochMillis: Long = 0L
    private var pauseStartedEpochMillis: Long? = null
    private var totalPausedMillis: Long = 0L
    private var plannedRoutineMillis: Long = 0L
    private var currentRevision: Long = 1L
    private var currentLastUpdatedByDeviceId: String = ""
    private var currentLastRemoteUpdatedAtMillis: Long = 0L
    private var currentRunId: String = ""
    private var currentWatermarkEpochMillis: Long = 0L
    private var currentServerSegmentEndEpochMillis: Long = 0L
    private var currentServerEffectiveTargetEpochMillis: Long = 0L
    private var currentIsServerClockAnchored: Boolean = false
    private var lastFallbackNotifTickSec: Long = -1L
    private var bannerSeq: Long = 0L

    private var activeOwnerId: String = ""
    private var activeIsCloudMode: Boolean = false
    private var activeCaregiverName: String = "Parent"
    private var activeStore: RoutineStore? = null

    val otherActiveSessionsCount: Int
        get() {
            val focused = _focusedChildId.value
            return childSlots.values.count { slot ->
                slot.childId != focused && slot.uiState.routine != null && !slot.uiState.isFinished
            }
        }

    fun isRoutineCurrentlyRunning(routineId: String): Boolean {
        if (routineId.isBlank()) return false
        val focused = _uiState.value
        if (focused.routine?.id == routineId && !focused.isFinished) return true
        return childSlots.values.any { slot ->
            slot.uiState.routine?.id == routineId && !slot.uiState.isFinished
        }
    }

    fun onNotificationSettingsChanged() {
        val state = _uiState.value
        val hasActive = state.routine != null && !state.isFinished
        if (!NotificationSettingsStore.current(appContext).canShowActiveTimer) {
            RoutineTimerService.stop(appContext)
            RoutineNotificationHelper.cancelActiveNotification(appContext)
        } else if (hasActive) {
            RoutineTimerService.startOrUpdate(appContext)
        }
    }

    fun bindStore(
        store: RoutineStore,
        ownerId: String,
        isCloudMode: Boolean,
        caregiverName: String = "Parent"
    ) {
        val ownerChanged = activeOwnerId.isNotEmpty() &&
            (activeOwnerId != ownerId || activeIsCloudMode != isCloudMode)
        if (ownerChanged) {
            liveSyncSessionsJob?.cancel()
            liveSyncPrefJob?.cancel()
            liveSyncChildrenJob?.cancel()
            liveSyncRoutinesJob?.cancel()
            liveSyncHouseholdJob?.cancel()
            childProfileById.clear()
            syncedRoutineById.clear()
            childColorById.clear()
            lastObservedHouseholdId = null
            stopAllRoutines(clearRemoteLiveSession = false)
        }
        val storeChanged = activeStore !== store || ownerChanged || activeOwnerId.isEmpty()
        activeStore = store
        activeOwnerId = ownerId
        activeIsCloudMode = isCloudMode
        if (caregiverName.isNotBlank()) {
            activeCaregiverName = caregiverName.trim().take(40)
        }
        if (storeChanged) {
            attachLiveSyncObservers(store, ownerId, isCloudMode)
        }
    }

    private fun attachLiveSyncObservers(
        store: RoutineStore,
        ownerId: String,
        isCloudMode: Boolean
    ) {
        liveSyncSessionsJob?.cancel()
        liveSyncPrefJob?.cancel()
        liveSyncChildrenJob?.cancel()
        liveSyncRoutinesJob?.cancel()
        liveSyncHouseholdJob?.cancel()

        if (!isCloudMode || !store.isCloudBacked) {
            _isLiveSyncEnabled.value = false
            return
        }

        SyncDiagnosticsLogger.info(
            category = SyncLogCategory.LIVE_TIMER,
            action = "attach_live_observers",
            message = "Attached live timer observers (uid=${SyncDiagnosticsLogger.shortUid(ownerId)}, deviceId=$localDeviceId)"
        )

        liveSyncHouseholdJob = scope.launch(Dispatchers.Main) {
            store.observeActiveHouseholdId().collectLatest { hhId ->
                if (!hhId.isNullOrBlank()) {
                    val prev = lastObservedHouseholdId
                    lastObservedHouseholdId = hhId
                    if (prev != null && prev != hhId) {
                        SyncDiagnosticsLogger.info(
                            category = SyncLogCategory.LIVE_TIMER,
                            action = "household_switched_clear_timers",
                            message = "Household switched ($prev -> $hhId); clearing local timer slots to prevent cross-household bleed"
                        )
                        childProfileById.clear()
                        syncedRoutineById.clear()
                        stopAllRoutines(clearRemoteLiveSession = false)
                    }
                }
            }
        }

        liveSyncChildrenJob = scope.launch(Dispatchers.Main) {
            store.observeChildren(ownerId).collectLatest { kids ->
                childProfileById.clear()
                kids.forEach { kid ->
                    childColorById[kid.id] = kid.colorKey
                    childProfileById[kid.id] = kid
                }
            }
        }

        liveSyncRoutinesJob = scope.launch(Dispatchers.Main) {
            store.observeRoutines(ownerId).collectLatest { routines ->
                syncedRoutineById.clear()
                routines.forEach { r ->
                    if (r.id.isNotBlank()) {
                        syncedRoutineById[r.id] = r
                    }
                }
            }
        }

        liveSyncPrefJob = scope.launch(Dispatchers.Main) {
            store.observeLiveSyncEnabled(ownerId).collectLatest { enabled ->
                _isLiveSyncEnabled.value = enabled
            }
        }

        liveSyncSessionsJob = scope.launch(Dispatchers.Main) {
            store.observeLiveSessionBatches(ownerId).collectLatest { batch ->
                if (!_isLiveSyncEnabled.value) return@collectLatest
                applyRemoteLiveSessions(
                    remoteSessions = batch.sessions,
                    snapshotFromCache = batch.isFromCache,
                    snapshotHasPendingWrites = batch.hasPendingWrites
                )
            }
        }

        triggerClockCalibrationIfNeeded(store, ownerId, force = false)
    }

    fun onAppResumed() {
        isAppInForeground = true
        recomputeTimingNow()
        val hasRunning = childSlots.values.any { it.uiState.isRunning && !it.uiState.isFinished } ||
            (_uiState.value.routine != null && _uiState.value.isRunning && !_uiState.value.isFinished)
        if (hasRunning) {
            if (tickerJob == null || tickerJob?.isActive != true) {
                startTicker()
            }
            RoutineTimerService.startOrUpdate(appContext)
        }
        val store = activeStore
        val ownerId = activeOwnerId
        if (activeIsCloudMode && store != null && store.isCloudBacked && ownerId.isNotBlank() && _isLiveSyncEnabled.value) {
            triggerClockCalibrationIfNeeded(store, ownerId, force = false)
            scope.launch(Dispatchers.IO) {
                store.refreshLiveSessions(ownerId)
            }
        }
    }

    fun onAppBackgrounded() {
        isAppInForeground = false
    }

    private fun triggerClockCalibrationIfNeeded(
        store: RoutineStore,
        ownerId: String,
        force: Boolean
    ) {
        if (!activeIsCloudMode || !store.isCloudBacked || ownerId.isBlank()) return
        val elapsedNow = SystemClock.elapsedRealtime()
        val isFresh = isServerClockCalibrated &&
            lastClockCalibrationElapsedMs > 0L &&
            (elapsedNow - lastClockCalibrationElapsedMs) in 0L..LiveTimerSyncPolicy.CLOCK_CALIBRATION_STALE_MS
        if (!force && isFresh) return
        if (clockCalibrationJob?.isActive == true) return

        clockCalibrationJob = ioScope.launch {
            val offset = runCatching { store.calibrateServerClockOffset(ownerId) }.getOrNull()
            if (offset != null) {
                withContext(Dispatchers.Main.immediate) {
                    applyServerClockOffset(offset)
                }
            }
        }
    }

    internal fun applyServerClockOffsetForTest(offsetMillis: Long) {
        applyServerClockOffset(offsetMillis)
    }

    private fun applyServerClockOffset(newOffsetMillis: Long) {
        val wasCalibrated = isServerClockCalibrated
        val oldOffset = serverClockOffsetMillis
        serverClockOffsetMillis = newOffsetMillis
        isServerClockCalibrated = true
        lastClockCalibrationElapsedMs = SystemClock.elapsedRealtime()
        ioScope.launch {
            LiveTimerSyncBridge.saveCachedClockOffset(appContext, newOffsetMillis)
        }

        if (wasCalibrated && kotlin.math.abs(newOffsetMillis - oldOffset) < 250L) {
            return
        }

        // Re-anchor any already-active server-anchored live slots immediately!
        saveFocusedIntoSlot()
        var reanchoredAny = false
        for (slot in childSlots.values) {
            if (slot.uiState.routine == null || slot.uiState.isFinished) continue
            if (slot.isServerClockAnchored && slot.serverSegmentEndEpochMillis > 0L && slot.uiState.isRunning) {
                slot.segmentEndEpochMillis = slot.serverSegmentEndEpochMillis - newOffsetMillis
                if (slot.serverEffectiveTargetEpochMillis > 0L) {
                    slot.uiState = slot.uiState.copy(
                        effectiveTargetEpochMillis = slot.serverEffectiveTargetEpochMillis - newOffsetMillis
                    )
                }
                reanchoredAny = true
            }
        }
        if (reanchoredAny) {
            _focusedChildId.value?.let { fid -> childSlots[fid] }?.let { focusedSlot ->
                loadSlotIntoFocused(focusedSlot)
            }
            recomputeTimingNow()
            persistAllSlotsToDisk()
            postFocusedNotification()
        }
    }

    internal fun applyRemoteLiveSessionsForTest(
        remoteSessions: List<LiveRoutineSession>,
        snapshotFromCache: Boolean = false,
        snapshotHasPendingWrites: Boolean = false
    ) {
        applyRemoteLiveSessions(
            remoteSessions = remoteSessions,
            snapshotFromCache = snapshotFromCache,
            snapshotHasPendingWrites = snapshotHasPendingWrites
        )
    }

    private fun applyRemoteLiveSessions(
        remoteSessions: List<LiveRoutineSession>,
        snapshotFromCache: Boolean = false,
        snapshotHasPendingWrites: Boolean = false
    ) {
        val now = System.currentTimeMillis()
        val remoteByChildId = remoteSessions.associateBy { it.childId }

        // Remove stale remote-only sessions ONLY on authoritative server-confirmed snapshots
        // (never wipe an active timer because of an empty cold cache or pending local write!)
        val removedChildIds = if (!snapshotFromCache && !snapshotHasPendingWrites) {
            childSlots.values
                .filter { slot ->
                    slot.uiState.isLiveSynced &&
                        !slot.uiState.isFinished &&
                        slot.childId !in remoteByChildId
                }
                .map { it.childId }
        } else {
            emptyList()
        }

        for (removedId in removedChildIds) {
            childSlots.remove(removedId)
            SyncDiagnosticsLogger.info(
                category = SyncLogCategory.LIVE_TIMER,
                action = "remote_session_removed",
                message = "Closed local live slot for child=$removedId (deleted remotely)"
            )
            if (_focusedChildId.value == removedId) {
                val fallback = childSlots.values.firstOrNull { !it.uiState.isFinished }
                if (fallback != null) {
                    loadSlotIntoFocused(fallback)
                } else {
                    _focusedChildId.value = null
                    _uiState.value = ActiveTimerUiState(isMuted = audioEngine.isMuted)
                }
            }
        }

        var anyChange = removedChildIds.isNotEmpty()
        for (remote in remoteSessions) {
            val childId = remote.childId
            if (childId.isBlank() || remote.routine.segments.isEmpty()) continue
            val prevMaxRev = lastKnownRevisionByChild[childId] ?: 0L
            if (remote.revision > prevMaxRev) {
                lastKnownRevisionByChild[childId] = remote.revision
            }
            val prevMaxWm = lastKnownWatermarkByChild[childId] ?: 0L
            if (remote.watermarkEpochMillis > prevMaxWm) {
                lastKnownWatermarkByChild[childId] = remote.watermarkEpochMillis
            }

            // Own echoes: never overwrite local UI or flash banner, but record confirmed server timestamps/watermarks
            if (remote.updatedByDeviceId == localDeviceId) {
                if (!snapshotFromCache && !remote.isFromCache && !remote.hasPendingWrites && remote.serverUpdatedAtMillis > 0L) {
                    childSlots[childId]?.let { ownSlot ->
                        if (remote.serverUpdatedAtMillis > ownSlot.lastRemoteUpdatedAtMillis) {
                            ownSlot.lastRemoteUpdatedAtMillis = remote.serverUpdatedAtMillis
                            if (_focusedChildId.value == childId) {
                                currentLastRemoteUpdatedAtMillis = remote.serverUpdatedAtMillis
                            }
                        }
                    }
                }
                continue
            }

            val existing = childSlots[childId]
            val estimatedServerNow = if (isServerClockCalibrated) now + serverClockOffsetMillis else now
            val ageAnchor = if (remote.watermarkEpochMillis > 0L) {
                remote.watermarkEpochMillis
            } else {
                remote.routineStartEpochMillis
            }
            val ageMs = estimatedServerNow - ageAnchor
            if (existing == null && (remote.status == LiveRoutineSession.STATUS_FINISHED || ageMs > ActiveTimerSessionStore.MAX_SESSION_AGE_MILLIS)) {
                continue
            }

            if (existing != null) {
                val remoteWm = LiveTimerSyncPolicy.watermarkOf(remote, fallbackUpdatedAtMs = now)
                val localWm = LiveTimerWatermark(
                    runId = existing.runId,
                    watermarkEpochMillis = existing.watermarkEpochMillis,
                    routineStartEpochMillis = LiveTimerSyncPolicy.toServerEpochMillis(
                        localEpochMillis = existing.routineStartEpochMillis,
                        serverClockOffsetMillis = serverClockOffsetMillis,
                        isServerClockCalibrated = isServerClockCalibrated
                    ),
                    revision = existing.revision,
                    updatedAtMillis = existing.lastRemoteUpdatedAtMillis,
                    updatedByDeviceId = existing.lastUpdatedByDeviceId
                )
                if (!LiveTimerSyncPolicy.shouldApplyRemote(remoteWm, localWm)) {
                    SyncDiagnosticsLogger.warn(
                        category = SyncLogCategory.LIVE_TIMER,
                        action = "remote_session_ignored_stale",
                        message = "Ignored remote live update for child=$childId (remoteWm=${remoteWm.watermarkEpochMillis}/rev=${remoteWm.revision}, localWm=${localWm.watermarkEpochMillis}/rev=${localWm.revision}, from=${remote.updatedByDeviceId})"
                    )
                    continue
                }
            }

            val colorKey = childColorById[childId] ?: existing?.childColorKey ?: "mint"
            val updatedSlot = LiveTimerSyncBridge.fromLiveSession(
                remote = remote,
                existingSlot = existing,
                childColorKey = colorKey,
                isMuted = audioEngine.isMuted,
                nowEpoch = now,
                hydratedChild = childProfileById[childId],
                hydratedRoutine = syncedRoutineById[remote.routine.id],
                serverClockOffsetMillis = serverClockOffsetMillis,
                isServerClockCalibrated = isServerClockCalibrated
            )

            // Keep existing local celebration tree states if finishing remotely
            childSlots[childId] = updatedSlot
            anyChange = true
            SyncDiagnosticsLogger.info(
                category = SyncLogCategory.LIVE_TIMER,
                action = "remote_session_applied",
                message = "Applied remote timer for child=$childId (status=${remote.status}, seg=${remote.currentSegmentIndex}, rev=${remote.revision}, wm=${remote.watermarkEpochMillis}, from=${remote.updatedByDeviceId})"
            )

            if (_focusedChildId.value == childId || (_focusedChildId.value == null && !updatedSlot.uiState.isFinished)) {
                loadSlotIntoFocused(updatedSlot)
                if (remote.updatedByName.isNotBlank()) {
                    val banner = createBanner(
                        message = "Live · Updated by ${remote.updatedByName}",
                        kind = FeedbackKind.LIVE_SYNC_UPDATE
                    )
                    scheduleBannerClear(banner.id)
                    _uiState.update { it.copy(feedbackBanner = banner) }
                    childSlots[childId]?.uiState = _uiState.value
                }
            }
        }

        if (anyChange) {
            refreshAllSessionsSnapshot()
            persistAllSlotsToDisk()
            if (childSlots.values.any { it.uiState.isRunning && !it.uiState.isFinished }) {
                startTicker()
                RoutineTimerService.startOrUpdate(appContext)
            } else if (childSlots.values.any { it.uiState.routine != null && !it.uiState.isFinished }) {
                // Active session(s) exist but are PAUSED -> update notification immediately to show Paused
                RoutineTimerService.stop(appContext)
                postFocusedNotification()
            } else {
                RoutineTimerService.stop(appContext)
                RoutineNotificationHelper.cancelActiveNotification(appContext)
            }
        }
    }

    fun focusChild(childId: String) {
        if (childId.isBlank() || _focusedChildId.value == childId) return
        val target = childSlots[childId] ?: return
        saveFocusedIntoSlot()
        loadSlotIntoFocused(target)
        refreshAllSessionsSnapshot()
        persistAllSlotsToDisk()
        val state = _uiState.value
        if (state.routine != null && !state.isFinished) {
            RoutineNotificationHelper.postOrUpdateDirect(
                context = appContext,
                state = state,
                segmentEndEpochMillis = segmentEndEpochMillis,
                otherActiveCount = otherActiveSessionsCount
            )
        }
    }

    private fun saveFocusedIntoSlot() {
        val focusedId = _focusedChildId.value ?: return
        val current = _uiState.value
        if (current.routine == null) return
        val existing = childSlots[focusedId]
        val slot = ChildTimerSlot(
            childId = focusedId,
            childName = current.childName.ifBlank { existing?.childName ?: "Kiddo" },
            childColorKey = current.childColorKey.ifBlank { existing?.childColorKey ?: "mint" },
            uiState = current,
            segmentEndEpochMillis = segmentEndEpochMillis,
            warningPlayedSegmentId = warningPlayedSegmentId,
            overtimeChimePlayedSegmentId = overtimeChimePlayedSegmentId,
            routineStartEpochMillis = routineStartEpochMillis,
            pauseStartedEpochMillis = pauseStartedEpochMillis,
            totalPausedMillis = totalPausedMillis,
            plannedRoutineMillis = plannedRoutineMillis,
            revision = currentRevision,
            lastUpdatedByDeviceId = currentLastUpdatedByDeviceId.ifBlank { existing?.lastUpdatedByDeviceId ?: "" },
            lastRemoteUpdatedAtMillis = if (currentLastRemoteUpdatedAtMillis > 0L) {
                currentLastRemoteUpdatedAtMillis
            } else {
                existing?.lastRemoteUpdatedAtMillis ?: 0L
            },
            runId = currentRunId.ifBlank { existing?.runId ?: "" },
            watermarkEpochMillis = if (currentWatermarkEpochMillis > 0L) {
                currentWatermarkEpochMillis
            } else {
                existing?.watermarkEpochMillis ?: 0L
            },
            serverSegmentEndEpochMillis = currentServerSegmentEndEpochMillis,
            serverEffectiveTargetEpochMillis = currentServerEffectiveTargetEpochMillis,
            isServerClockAnchored = currentIsServerClockAnchored
        )
        childSlots[focusedId] = slot
    }

    private fun loadSlotIntoFocused(slot: ChildTimerSlot) {
        _focusedChildId.value = slot.childId
        segmentEndEpochMillis = slot.segmentEndEpochMillis
        warningPlayedSegmentId = slot.warningPlayedSegmentId
        overtimeChimePlayedSegmentId = slot.overtimeChimePlayedSegmentId
        routineStartEpochMillis = slot.routineStartEpochMillis
        pauseStartedEpochMillis = slot.pauseStartedEpochMillis
        totalPausedMillis = slot.totalPausedMillis
        plannedRoutineMillis = slot.plannedRoutineMillis
        currentRevision = slot.revision
        currentLastUpdatedByDeviceId = slot.lastUpdatedByDeviceId
        currentLastRemoteUpdatedAtMillis = slot.lastRemoteUpdatedAtMillis
        currentRunId = slot.runId
        currentWatermarkEpochMillis = slot.watermarkEpochMillis
        currentServerSegmentEndEpochMillis = slot.serverSegmentEndEpochMillis
        currentServerEffectiveTargetEpochMillis = slot.serverEffectiveTargetEpochMillis
        currentIsServerClockAnchored = slot.isServerClockAnchored
        _uiState.value = slot.uiState
    }

    private fun postFocusedNotification() {
        val state = _uiState.value
        if (state.routine != null && !state.isFinished) {
            RoutineNotificationHelper.postOrUpdateDirect(
                context = appContext,
                state = state,
                segmentEndEpochMillis = segmentEndEpochMillis,
                otherActiveCount = otherActiveSessionsCount,
                isLiveTickingActive = RoutineTimerService.isForegroundRunning || isAppInForeground
            )
        }
    }

    suspend fun awaitPendingPersistence() {
        withContext(Dispatchers.IO) {
            diskWriteMutex.withLock { }
        }
        val jobs = synchronized(publishQueueLock) { activePublishDrainJobByChild.values.toList() }
        jobs.forEach { job -> runCatching { job.join() } }
    }

    private fun refreshAllSessionsSnapshot() {
        saveFocusedIntoSlot()
        _allSessions.value = childSlots.entries
            .filter { it.value.uiState.routine != null }
            .associate { it.key to it.value.uiState }
    }

    /**
     * Asynchronously hydrates in-progress multi-child routines from disk without blocking the main thread.
     */
    suspend fun ensureRestoredFromDiskAsync(
        expectedOwnerId: String? = null,
        expectedCloudMode: Boolean? = null,
        allowStartForegroundService: Boolean = false
    ): Boolean {
        val inMemory = checkAlreadyActiveInMemory(expectedOwnerId, expectedCloudMode)
        if (inMemory != null) return inMemory

        val now = System.currentTimeMillis()
        val persistedMulti = withContext(Dispatchers.IO) {
            sessionStore.loadAll(now)
        } ?: return false

        return withContext(Dispatchers.Main.immediate) {
            // Re-check in case another routine started while disk read was in flight
            val afterRead = checkAlreadyActiveInMemory(expectedOwnerId, expectedCloudMode)
            if (afterRead != null) return@withContext afterRead
            hydrateRestoredSessions(
                persistedMulti = persistedMulti,
                now = now,
                expectedOwnerId = expectedOwnerId,
                expectedCloudMode = expectedCloudMode,
                allowStartForegroundService = allowStartForegroundService
            )
        }
    }

    /**
     * Hydrates all in-progress multi-child routines from disk if not already active in memory.
     */
    fun ensureRestoredFromDisk(
        expectedOwnerId: String? = null,
        expectedCloudMode: Boolean? = null,
        allowStartForegroundService: Boolean = false
    ): Boolean {
        val inMemory = checkAlreadyActiveInMemory(expectedOwnerId, expectedCloudMode)
        if (inMemory != null) return inMemory

        val now = System.currentTimeMillis()
        val persistedMulti = sessionStore.loadAll(now) ?: return false
        return hydrateRestoredSessions(
            persistedMulti = persistedMulti,
            now = now,
            expectedOwnerId = expectedOwnerId,
            expectedCloudMode = expectedCloudMode,
            allowStartForegroundService = allowStartForegroundService
        )
    }

    private fun checkAlreadyActiveInMemory(
        expectedOwnerId: String?,
        expectedCloudMode: Boolean?
    ): Boolean? {
        val current = _uiState.value
        if (current.routine != null && !current.isFinished) {
            if (expectedOwnerId != null && activeOwnerId.isNotEmpty() && activeOwnerId != expectedOwnerId) {
                return false
            }
            if (expectedCloudMode != null && activeIsCloudMode != expectedCloudMode) {
                return false
            }
            if (childSlots.values.any { it.uiState.isRunning && !it.uiState.isFinished } &&
                (tickerJob == null || tickerJob?.isActive != true)
            ) {
                startTicker()
            }
            return true
        }
        return null
    }

    private fun hydrateRestoredSessions(
        persistedMulti: PersistedMultiTimerState,
        now: Long,
        expectedOwnerId: String?,
        expectedCloudMode: Boolean?,
        allowStartForegroundService: Boolean
    ): Boolean {
        val matchingSessions = persistedMulti.sessions.filter { persisted ->
            (expectedOwnerId == null || persisted.sessionOwnerId == expectedOwnerId) &&
                (expectedCloudMode == null || persisted.isCloudMode == expectedCloudMode)
        }
        if (matchingSessions.isEmpty()) return false

        childSlots.clear()
        val first = matchingSessions.first()
        activeOwnerId = first.sessionOwnerId
        activeIsCloudMode = first.isCloudMode
        audioEngine.isMuted = first.isMuted

        for (persisted in matchingSessions) {
            val timing = ActiveTimerSessionStore.recalculateTiming(persisted, now)
            val segEndEpoch = if (persisted.isRunning) {
                persisted.segmentEndEpochMillis
            } else {
                now + timing.remainingMillis - timing.overtimeMillis
            }
            val currentSeg = persisted.routine.segments.getOrNull(persisted.currentSegmentIndex)
            val overtimePlayed = if (timing.overtimeMillis > 0L && currentSeg != null) {
                currentSeg.segmentId
            } else {
                persisted.overtimeChimePlayedSegmentId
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
                savedRemainingSecondsById = savedRemSecMap,
                skippedIds = persisted.skippedSegmentIds
            )
            val delta = computeScheduleDelta(
                segments = persisted.routine.segments,
                currentIndex = persisted.currentSegmentIndex,
                remainingCurrentSec = remSec,
                completedIds = persisted.completedSegmentIds,
                flexPlan = flexPlan,
                secondsUntilDeadline = secondsUntilDeadline,
                savedRemainingSecondsById = savedRemSecMap,
                skippedIds = persisted.skippedSegmentIds
            )
            val priorTree = TreeGrowthEngine.evaluate(persisted.priorTreeOnTime, persisted.priorTreeTotal)
            val ui = ActiveTimerUiState(
                childId = persisted.childId,
                childName = persisted.childName,
                childColorKey = persisted.childColorKey,
                routine = persisted.routine,
                currentSegmentIndex = persisted.currentSegmentIndex,
                currentSegmentActiveItemCount = persisted.currentSegmentActiveItemCount,
                remainingMillisInSegment = timing.remainingMillis,
                overtimeMillisInSegment = timing.overtimeMillis,
                totalMillisInSegment = persisted.totalMillisInSegment,
                completedSegmentIds = persisted.completedSegmentIds,
                skippedSegmentIds = persisted.skippedSegmentIds,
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
                hasLiveRoutineChanges = persisted.hasLiveRoutineChanges,
                saveChangesChecked = false,
                liveChangesSaved = false,
                starBurstCounter = persisted.completedSegmentIds.size,
                feedbackBanner = null,
                previousTreeState = priorTree,
                updatedTreeState = priorTree,
                updatedRoutineOnTimeCount = persisted.routine.onTimeCountFor(persisted.childId),
                isLiveSynced = activeIsCloudMode && _isLiveSyncEnabled.value
            )
            childSlots[persisted.childId] = ChildTimerSlot(
                childId = persisted.childId,
                childName = persisted.childName,
                childColorKey = persisted.childColorKey,
                uiState = ui,
                segmentEndEpochMillis = segEndEpoch,
                warningPlayedSegmentId = persisted.warningPlayedSegmentId,
                overtimeChimePlayedSegmentId = overtimePlayed,
                routineStartEpochMillis = persisted.routineStartEpochMillis,
                pauseStartedEpochMillis = persisted.pauseStartedEpochMillis,
                totalPausedMillis = persisted.totalPausedMillis,
                plannedRoutineMillis = persisted.routine.totalDurationSeconds * 1000L,
                revision = persisted.revision,
                lastUpdatedByDeviceId = persisted.lastUpdatedByDeviceId,
                lastRemoteUpdatedAtMillis = persisted.lastRemoteUpdatedAtMillis,
                runId = persisted.runId,
                watermarkEpochMillis = persisted.watermarkEpochMillis,
                serverSegmentEndEpochMillis = persisted.serverSegmentEndEpochMillis,
                serverEffectiveTargetEpochMillis = persisted.serverEffectiveTargetEpochMillis,
                isServerClockAnchored = persisted.isServerClockAnchored
            )
            lastKnownRevisionByChild[persisted.childId] = maxOf(
                lastKnownRevisionByChild[persisted.childId] ?: 0L,
                persisted.revision
            )
            if (persisted.watermarkEpochMillis > 0L) {
                lastKnownWatermarkByChild[persisted.childId] = maxOf(
                    lastKnownWatermarkByChild[persisted.childId] ?: 0L,
                    persisted.watermarkEpochMillis
                )
            }
        }

        val targetFocus = persistedMulti.focusedChildId?.let { childSlots[it] } ?: childSlots.values.first()
        loadSlotIntoFocused(targetFocus)
        refreshAllSessionsSnapshot()

        if (childSlots.values.any { it.uiState.isRunning }) {
            startTicker()
        }
        if (allowStartForegroundService) {
            RoutineTimerService.startOrUpdate(appContext)
        } else {
            RoutineNotificationHelper.postOrUpdateDirect(
                context = appContext,
                state = _uiState.value,
                segmentEndEpochMillis = segmentEndEpochMillis,
                otherActiveCount = otherActiveSessionsCount
            )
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
        store: RoutineStore,
        child: ChildProfile = ChildProfile.defaultChild(),
        caregiverName: String = activeCaregiverName
    ) {
        if (routine.segments.isEmpty()) return
        // Preserve any OTHER child's currently running routine before switching focus!
        if (_focusedChildId.value != null && _focusedChildId.value != child.id) {
            saveFocusedIntoSlot()
        }
        bannerClearJob?.cancel()
        bindStore(store, ownerId, isCloudMode, caregiverName)

        val resolvedChildId = child.id.ifBlank { ChildProfile.DEFAULT_CHILD_ID }
        val resolvedChildName = child.name.trim().ifBlank { "Kiddo" }
        val resolvedChildColor = child.colorKey.ifBlank { "mint" }
        childColorById[resolvedChildId] = resolvedChildColor

        warningPlayedSegmentId = null
        overtimeChimePlayedSegmentId = null
        pauseStartedEpochMillis = null
        totalPausedMillis = 0L
        plannedRoutineMillis = routine.totalDurationSeconds * 1000L
        val nextRev = (lastKnownRevisionByChild[resolvedChildId] ?: 0L) + 1L
        currentRevision = nextRev
        lastKnownRevisionByChild[resolvedChildId] = nextRev
        currentRunId = LiveTimerSyncPolicy.newRunId()
        currentWatermarkEpochMillis = 0L
        currentServerSegmentEndEpochMillis = 0L
        currentServerEffectiveTargetEpochMillis = 0L
        currentIsServerClockAnchored = false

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
        _focusedChildId.value = resolvedChildId
        _uiState.value = ActiveTimerUiState(
            childId = resolvedChildId,
            childName = resolvedChildName,
            childColorKey = resolvedChildColor,
            routine = routine,
            currentSegmentIndex = firstIndex,
            currentSegmentActiveItemCount = firstItemCount,
            remainingMillisInSegment = firstDurationMs,
            overtimeMillisInSegment = 0L,
            totalMillisInSegment = firstDurationMs,
            completedSegmentIds = emptySet(),
            skippedSegmentIds = emptySet(),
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
            hasLiveRoutineChanges = false,
            saveChangesChecked = false,
            liveChangesSaved = false,
            starBurstCounter = 0,
            feedbackBanner = initialBanner,
            previousTreeState = treeNow,
            updatedTreeState = treeNow,
            updatedRoutineOnTimeCount = routine.onTimeCountFor(resolvedChildId),
            isLiveSynced = isCloudMode && _isLiveSyncEnabled.value,
            lastUpdatedByName = null
        )

        audioEngine.playCue(ChimeCue.fromKey(firstSeg.soundCue))
        persistCurrentSession(publishLive = true)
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
                hasLiveRoutineChanges = it.hasLiveRoutineChanges || !persistToRoutine,
                feedbackBanner = banner
            )
        }
        persistCurrentSession()
        postFocusedNotification()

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

    fun toggleSkipSegment(targetSegmentId: String) {
        val state = _uiState.value
        val routine = state.routine ?: return
        if (state.isFinished) return

        val targetIndex = routine.segments.indexOfFirst { it.segmentId == targetSegmentId }
        if (targetIndex < 0 || targetIndex == state.currentSegmentIndex) return
        if (targetSegmentId in state.completedSegmentIds) return

        val targetSeg = routine.segments[targetIndex]
        val willSkip = targetSegmentId !in state.skippedSegmentIds
        val updatedSkipped = if (willSkip) {
            state.skippedSegmentIds + targetSegmentId
        } else {
            state.skippedSegmentIds - targetSegmentId
        }
        val updatedSaved = if (willSkip) {
            state.savedProgressBySegmentId - targetSegmentId
        } else {
            state.savedProgressBySegmentId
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

        val newPlan = TreeGrowthEngine.computeFlexSchedule(
            segments = routine.segments,
            currentIndex = state.currentSegmentIndex,
            remainingCurrentSegmentSeconds = liveRemainingSec,
            completedIds = state.completedSegmentIds,
            secondsUntilTargetDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap,
            skippedIds = updatedSkipped
        )
        val delta = computeScheduleDelta(
            segments = routine.segments,
            currentIndex = state.currentSegmentIndex,
            remainingCurrentSec = liveRemainingSec,
            completedIds = state.completedSegmentIds,
            flexPlan = newPlan,
            secondsUntilDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap,
            skippedIds = updatedSkipped
        )
        val banner = createBanner(
            message = if (willSkip) {
                "Skipping ${targetSeg.title} for this run"
            } else {
                "Brought ${targetSeg.title} back!"
            },
            kind = FeedbackKind.STEP_SKIPPED
        )
        scheduleBannerClear(banner.id)

        _uiState.update {
            it.copy(
                skippedSegmentIds = updatedSkipped,
                savedProgressBySegmentId = updatedSaved,
                flexSchedule = newPlan,
                scheduleDeltaSeconds = delta,
                feedbackBanner = banner
            )
        }
        persistCurrentSession()
        postFocusedNotification()
    }

    fun addLiveSegment(segment: RoutineSegment) {
        val state = _uiState.value
        val routine = state.routine ?: return
        if (state.isFinished) return

        val existingIds = routine.segments.map { it.segmentId }.toSet()
        val uniqueId = if (segment.segmentId.isNotBlank() && segment.segmentId !in existingIds) {
            segment.segmentId
        } else {
            "live_${java.util.UUID.randomUUID().toString().replace("-", "").take(8)}"
        }
        val sanitized = segment.copy(
            segmentId = uniqueId,
            title = segment.title.trim().take(40).ifBlank { "New Step" },
            durationSeconds = segment.durationSeconds.coerceIn(60, 7200)
        )
        val updatedSegments = (routine.segments + sanitized).take(25)
        val updatedRoutine = routine.copy(segments = updatedSegments)
        plannedRoutineMillis = updatedRoutine.totalDurationSeconds * 1000L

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
            segments = updatedSegments,
            currentIndex = state.currentSegmentIndex,
            remainingCurrentSegmentSeconds = liveRemainingSec,
            completedIds = state.completedSegmentIds,
            secondsUntilTargetDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap,
            skippedIds = state.skippedSegmentIds
        )
        val delta = computeScheduleDelta(
            segments = updatedSegments,
            currentIndex = state.currentSegmentIndex,
            remainingCurrentSec = liveRemainingSec,
            completedIds = state.completedSegmentIds,
            flexPlan = newPlan,
            secondsUntilDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap,
            skippedIds = state.skippedSegmentIds
        )
        val banner = createBanner(
            message = "Added ${sanitized.title} (${TreeGrowthEngine.formatDurationHuman(sanitized.effectivePlannedSeconds)})",
            kind = FeedbackKind.STEP_UPDATED
        )
        scheduleBannerClear(banner.id)

        _uiState.update {
            it.copy(
                routine = updatedRoutine,
                hasLiveRoutineChanges = true,
                flexSchedule = newPlan,
                scheduleDeltaSeconds = delta,
                feedbackBanner = banner
            )
        }
        persistCurrentSession()
        postFocusedNotification()
    }

    fun reorderLiveSegment(fromIndex: Int, toIndex: Int) {
        val state = _uiState.value
        val routine = state.routine ?: return
        if (state.isFinished) return
        if (fromIndex == toIndex) return
        if (fromIndex !in routine.segments.indices || toIndex !in routine.segments.indices) return

        val activeSegmentId = routine.segments.getOrNull(state.currentSegmentIndex)?.segmentId
        val mutable = routine.segments.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)

        val newCurrentIndex = if (activeSegmentId != null) {
            mutable.indexOfFirst { it.segmentId == activeSegmentId }.coerceAtLeast(0)
        } else {
            state.currentSegmentIndex.coerceIn(0, mutable.lastIndex)
        }
        val updatedRoutine = routine.copy(segments = mutable)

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
            segments = mutable,
            currentIndex = newCurrentIndex,
            remainingCurrentSegmentSeconds = liveRemainingSec,
            completedIds = state.completedSegmentIds,
            secondsUntilTargetDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap,
            skippedIds = state.skippedSegmentIds
        )
        val delta = computeScheduleDelta(
            segments = mutable,
            currentIndex = newCurrentIndex,
            remainingCurrentSec = liveRemainingSec,
            completedIds = state.completedSegmentIds,
            flexPlan = newPlan,
            secondsUntilDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap,
            skippedIds = state.skippedSegmentIds
        )

        _uiState.update {
            it.copy(
                routine = updatedRoutine,
                currentSegmentIndex = newCurrentIndex,
                hasLiveRoutineChanges = true,
                flexSchedule = newPlan,
                scheduleDeltaSeconds = delta
            )
        }
        persistCurrentSession()
        postFocusedNotification()
    }

    fun adjustSegmentDuration(segmentId: String, deltaSeconds: Int) {
        val state = _uiState.value
        val routine = state.routine ?: return
        val targetSeg = routine.segments.firstOrNull { it.segmentId == segmentId } ?: return
        val currentPlanned = targetSeg.effectivePlannedSeconds
        val desired = (currentPlanned + deltaSeconds).coerceIn(60, 7200)
        setSegmentDurationSeconds(segmentId, desired)
    }

    fun setSegmentDurationSeconds(segmentId: String, newDurationSeconds: Int) {
        val state = _uiState.value
        val routine = state.routine ?: return
        if (state.isFinished) return

        val targetIndex = routine.segments.indexOfFirst { it.segmentId == segmentId }
        if (targetIndex < 0) return
        val targetSeg = routine.segments[targetIndex]
        val clampedDuration = newDurationSeconds.coerceIn(60, 7200)
        val oldPlanned = targetSeg.effectivePlannedSeconds
        val actualDeltaSec = clampedDuration - oldPlanned
        if (actualDeltaSec == 0) return

        val updatedSeg = if (targetSeg.isCountedFlex) {
            val unitSecOriginal = targetSeg.flexUnitSeconds.coerceAtLeast(30)
            if (clampedDuration % unitSecOriginal == 0 && (clampedDuration / unitSecOriginal) in 1..20) {
                val newCount = (clampedDuration / unitSecOriginal).coerceIn(1, 20)
                targetSeg.copy(
                    flexUnitCount = newCount,
                    durationSeconds = (newCount * unitSecOriginal).coerceIn(60, 7200)
                )
            } else {
                val effectiveCount = targetSeg.flexUnitCount
                    .coerceAtLeast(1)
                    .coerceAtMost((clampedDuration / 30).coerceAtLeast(1))
                val unitSec = (clampedDuration / effectiveCount).coerceIn(30, 3600)
                targetSeg.copy(
                    flexUnitCount = effectiveCount,
                    flexUnitSeconds = unitSec,
                    durationSeconds = (unitSec * effectiveCount).coerceIn(60, 7200)
                )
            }
        } else {
            targetSeg.copy(durationSeconds = clampedDuration)
        }

        val updatedSegments = routine.segments.toMutableList().apply { set(targetIndex, updatedSeg) }
        val updatedRoutine = routine.copy(segments = updatedSegments)
        plannedRoutineMillis = updatedRoutine.totalDurationSeconds * 1000L

        val actualDeltaMs = (updatedSeg.effectivePlannedSeconds - oldPlanned) * 1000L
        val nowEpoch = System.currentTimeMillis()
        var nextRemainingMs = state.remainingMillisInSegment
        var nextOvertimeMs = state.overtimeMillisInSegment
        var nextTotalMs = state.totalMillisInSegment
        val updatedSaved = state.savedProgressBySegmentId.toMutableMap()

        if (targetIndex == state.currentSegmentIndex) {
            val newSignedRemaining = if (state.isRunning) {
                segmentEndEpochMillis += actualDeltaMs
                segmentEndEpochMillis - nowEpoch
            } else {
                (state.remainingMillisInSegment - state.overtimeMillisInSegment) + actualDeltaMs
            }
            if (newSignedRemaining > 0L) {
                nextRemainingMs = newSignedRemaining
                nextOvertimeMs = 0L
                overtimeChimePlayedSegmentId = null
            } else {
                nextRemainingMs = 0L
                nextOvertimeMs = (-newSignedRemaining).coerceAtLeast(1L)
            }
            nextTotalMs = (state.totalMillisInSegment + actualDeltaMs)
                .coerceAtLeast(nextRemainingMs)
                .coerceAtLeast(60_000L)
        } else {
            val saved = updatedSaved[segmentId]
            if (saved != null) {
                val signed = (saved.remainingMillis - saved.overtimeMillis) + actualDeltaMs
                val newRem = signed.coerceAtLeast(0L)
                val newOver = if (signed <= 0L) (-signed).coerceAtLeast(1L) else 0L
                val newTot = (saved.totalMillis + actualDeltaMs).coerceAtLeast(newRem).coerceAtLeast(60_000L)
                updatedSaved[segmentId] = saved.copy(
                    remainingMillis = newRem,
                    overtimeMillis = newOver,
                    totalMillis = newTot
                )
            }
        }

        val liveRemainingMs = if (targetIndex == state.currentSegmentIndex) {
            nextRemainingMs
        } else if (state.isRunning) {
            (segmentEndEpochMillis - nowEpoch).coerceAtLeast(0L)
        } else {
            state.remainingMillisInSegment
        }
        val liveRemainingSec = if (liveRemainingMs > 0L) ((liveRemainingMs + 999L) / 1000L).toInt() else 0
        val secondsUntilDeadline = computeSecondsUntilDeadline(state.effectiveTargetEpochMillis)
        val savedRemSecMap = buildSavedRemainingSecondsMap(updatedSaved)

        val newPlan = TreeGrowthEngine.computeFlexSchedule(
            segments = updatedSegments,
            currentIndex = state.currentSegmentIndex,
            remainingCurrentSegmentSeconds = liveRemainingSec,
            completedIds = state.completedSegmentIds,
            secondsUntilTargetDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap,
            skippedIds = state.skippedSegmentIds
        )
        val delta = computeScheduleDelta(
            segments = updatedSegments,
            currentIndex = state.currentSegmentIndex,
            remainingCurrentSec = liveRemainingSec,
            completedIds = state.completedSegmentIds,
            flexPlan = newPlan,
            secondsUntilDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap,
            skippedIds = state.skippedSegmentIds
        )
        val banner = createBanner(
            message = "${updatedSeg.title} set to ${TreeGrowthEngine.formatDurationHuman(updatedSeg.effectivePlannedSeconds)}",
            kind = FeedbackKind.STEP_UPDATED
        )
        scheduleBannerClear(banner.id)

        _uiState.update {
            it.copy(
                routine = updatedRoutine,
                currentSegmentActiveItemCount = if (targetIndex == state.currentSegmentIndex && updatedSeg.isCountedFlex) {
                    updatedSeg.flexUnitCount
                } else {
                    it.currentSegmentActiveItemCount
                },
                remainingMillisInSegment = nextRemainingMs,
                overtimeMillisInSegment = nextOvertimeMs,
                totalMillisInSegment = nextTotalMs,
                savedProgressBySegmentId = updatedSaved,
                hasLiveRoutineChanges = true,
                flexSchedule = newPlan,
                scheduleDeltaSeconds = delta,
                feedbackBanner = banner
            )
        }
        persistCurrentSession()
        postFocusedNotification()
    }

    fun setSaveChangesChecked(checked: Boolean) {
        _uiState.update { it.copy(saveChangesChecked = checked) }
    }

    fun previewChime(cueKey: String) {
        audioEngine.playCue(ChimeCue.fromKey(cueKey))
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
        val updatedSkipped = state.skippedSegmentIds - targetSeg.segmentId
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
            savedRemainingSecondsById = savedRemSecMap,
            skippedIds = updatedSkipped
        )
        val delta = computeScheduleDelta(
            segments = routine.segments,
            currentIndex = targetIndex,
            remainingCurrentSec = targetRemSec,
            completedIds = updatedCompleted,
            flexPlan = newPlan,
            secondsUntilDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap,
            skippedIds = updatedSkipped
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
                skippedSegmentIds = updatedSkipped,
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
        val updatedSkipped = state.skippedSegmentIds - targetSeg.segmentId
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
            savedRemainingSecondsById = savedRemSecMap,
            skippedIds = updatedSkipped
        )
        val delta = computeScheduleDelta(
            segments = routine.segments,
            currentIndex = state.currentSegmentIndex,
            remainingCurrentSec = liveRemainingSec,
            completedIds = updatedCompleted,
            flexPlan = recomputedPlan,
            secondsUntilDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap,
            skippedIds = updatedSkipped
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
                skippedSegmentIds = updatedSkipped,
                savedProgressBySegmentId = updatedSaved,
                segmentOvertimeMillisById = updatedOvertimeById,
                flexSchedule = recomputedPlan,
                scheduleDeltaSeconds = delta,
                starBurstCounter = it.starBurstCounter + 1,
                feedbackBanner = banner
            )
        }
        persistCurrentSession()
        postFocusedNotification()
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
            savedRemainingSecondsById = savedRemSecMap,
            skippedIds = state.skippedSegmentIds
        )
        val delta = computeScheduleDelta(
            segments = routine.segments,
            currentIndex = state.currentSegmentIndex,
            remainingCurrentSec = liveRemainingSec,
            completedIds = updatedCompleted,
            flexPlan = newPlan,
            secondsUntilDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap,
            skippedIds = state.skippedSegmentIds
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
        postFocusedNotification()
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
            postFocusedNotification()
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
        postFocusedNotification()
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
        val updatedSkipped = state.skippedSegmentIds - prevSeg.segmentId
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
            savedRemainingSecondsById = savedRemSecMap,
            skippedIds = updatedSkipped
        )
        val delta = computeScheduleDelta(
            segments = routine.segments,
            currentIndex = prevIndex,
            remainingCurrentSec = prevRemSec,
            completedIds = updatedCompleted,
            flexPlan = newPlan,
            secondsUntilDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap,
            skippedIds = updatedSkipped
        )

        _uiState.update {
            it.copy(
                currentSegmentIndex = prevIndex,
                currentSegmentActiveItemCount = prevItemCount,
                remainingMillisInSegment = prevRemainingMs,
                overtimeMillisInSegment = prevOvertimeMs,
                totalMillisInSegment = prevTotalMs,
                completedSegmentIds = updatedCompleted,
                skippedSegmentIds = updatedSkipped,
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

    /**
     * Real-time parent flexible star override on the late-completion Celebration screen.
     * Immediately animates the golden star burst, celebration chime, and updated tree stage so
     * the child sees adaptability rewarded live, while persisting cleanly via adjustChildStars
     * after the initial completion record finishes (zero race condition).
     */
    fun setParentAwardedStarOnCompletion(awarded: Boolean) {
        val state = _uiState.value
        val routine = state.routine ?: return
        if (!state.isFinished || state.finishedOnTime || routine.oneTime) return
        if (state.parentAwardedStarOnCompletion == awarded) return

        val priorTree = state.previousTreeState
        val targetOnTime = priorTree.totalOnTimeCompletions + if (awarded) 1 else 0
        val targetTotal = (priorTree.totalCompletions + 1).coerceAtLeast(targetOnTime)
        val afterTree = TreeGrowthEngine.evaluate(targetOnTime, targetTotal)
        val leveledUp = awarded && afterTree.stage != priorTree.stage

        _uiState.update {
            it.copy(
                parentAwardedStarOnCompletion = awarded,
                updatedTreeState = afterTree,
                leveledUpTree = leveledUp,
                starBurstCounter = if (awarded) it.starBurstCounter + 1 else it.starBurstCounter
            )
        }
        saveFocusedIntoSlot()
        refreshAllSessionsSnapshot()

        if (awarded) {
            audioEngine.playRoutineCelebration(onTime = true)
        }

        val repo = resolveStore()
        val ownerId = activeOwnerId
        val childId = state.childId
        val actor = activeCaregiverName
        val priorCompletionJob = completionRecordJob
        val priorAdjustJob = flexibleStarPersistJob
        val reasonKey = if (awarded) {
            com.example.domain.StarAdjustmentReason.OUTSIDE_FACTOR.key
        } else {
            com.example.domain.StarAdjustmentReason.CORRECTION.key
        }

        flexibleStarPersistJob = scope.launch {
            priorCompletionJob?.join()
            priorAdjustJob?.join()
            val result = repo.adjustChildStars(
                userId = ownerId,
                childId = childId,
                newOnTimeCompletions = targetOnTime,
                newTotalCompletions = targetTotal,
                reasonKey = reasonKey,
                actorName = actor
            )
            if (result.isFailure) {
                _uiState.update {
                    it.copy(syncError = "Star adjustment saved locally — cloud sync will retry when online.")
                }
            }
        }
    }

    internal fun hasPendingCompletionJobsForTest(): Boolean =
        completionRecordJob?.isActive == true || flexibleStarPersistJob?.isActive == true

    internal suspend fun awaitPendingCompletionJobsForTest() {
        completionRecordJob?.join()
        flexibleStarPersistJob?.join()
    }

    fun keepOneTimeAsDaily() {
        val state = _uiState.value
        val routine = state.routine ?: return
        if (!routine.oneTime || state.oneTimeKeptAsDaily) return

        val promoted = routine.copy(oneTime = false)
        val priorTree = state.previousTreeState
        val afterTree = TreeGrowthEngine.evaluate(
            priorTree.totalOnTimeCompletions + if (state.finishedOnTime) 1 else 0,
            priorTree.totalCompletions + 1
        )
        val leveledUp = state.finishedOnTime && afterTree.stage != priorTree.stage
        _uiState.update {
            it.copy(
                routine = promoted,
                oneTimeKeptAsDaily = true,
                liveChangesSaved = true,
                updatedTreeState = afterTree,
                leveledUpTree = leveledUp,
                updatedRoutineOnTimeCount = promoted.onTimeCountFor(state.childId) + if (state.finishedOnTime) 1 else 0
            )
        }

        val repo = resolveStore()
        val ownerId = activeOwnerId
        val childId = state.childId
        scope.launch {
            if (promoted.id.isNotBlank()) {
                repo.updateRoutine(ownerId, promoted)
                repo.recordRoutineCompletion(ownerId, promoted.id, state.finishedOnTime, childId)
            } else {
                val created = repo.createRoutine(ownerId, promoted)
                val newId = created.getOrNull()
                if (!newId.isNullOrBlank()) {
                    repo.recordRoutineCompletion(ownerId, newId, state.finishedOnTime, childId)
                }
            }
        }
    }

    fun exitRoutine() {
        val state = _uiState.value
        val routine = state.routine
        if (state.isFinished && routine != null) {
            val repo = resolveStore()
            val ownerId = activeOwnerId
            when {
                routine.oneTime && !state.oneTimeKeptAsDaily && routine.id.isNotBlank() -> {
                    scope.launch {
                        repo.deleteRoutine(ownerId, routine.id)
                    }
                }
                !routine.oneTime &&
                    state.hasLiveRoutineChanges &&
                    state.saveChangesChecked &&
                    !state.liveChangesSaved &&
                    routine.id.isNotBlank() -> {
                    scope.launch {
                        repo.updateRoutine(ownerId, routine)
                    }
                }
            }
        }
        stopRoutine(state.childId)
    }

    fun stopAllRoutines(clearRemoteLiveSession: Boolean = true) {
        bannerClearJob?.cancel()
        tickerJob?.cancel()
        val childIdsToClear = childSlots.keys.toList()
        if (clearRemoteLiveSession && activeIsCloudMode && activeOwnerId.isNotBlank() && _isLiveSyncEnabled.value) {
            val ownerId = activeOwnerId
            childIdsToClear.forEach { cid ->
                enqueueLiveOp(cid, PendingLiveOp.Clear(ownerId, cid))
            }
        }
        childSlots.clear()
        lastKnownRevisionByChild.clear()
        lastKnownWatermarkByChild.clear()
        lastBgFlexTickSecByChild.clear()
        pauseStartedEpochMillis = null
        totalPausedMillis = 0L
        currentLastUpdatedByDeviceId = ""
        currentLastRemoteUpdatedAtMillis = 0L
        currentRunId = ""
        currentWatermarkEpochMillis = 0L
        currentServerSegmentEndEpochMillis = 0L
        currentServerEffectiveTargetEpochMillis = 0L
        currentIsServerClockAnchored = false
        lastFallbackNotifTickSec = -1L
        _focusedChildId.value = null
        _allSessions.value = emptyMap()
        _uiState.value = ActiveTimerUiState(isMuted = audioEngine.isMuted)
        ioScope.launch {
            diskWriteMutex.withLock {
                runCatching { sessionStore.clear() }
                    .onFailure { Log.w(TAG, "Could not clear active timer sessions", it) }
            }
        }
        RoutineTimerService.stop(appContext)
        RoutineNotificationHelper.cancelActiveNotification(appContext)
    }

    fun stopRoutine(targetChildId: String? = null) {
        // Save the currently focused child's live state BEFORE modifying childSlots
        // so stopping a non-focused child never discards the focused child's progress.
        saveFocusedIntoSlot()
        val focusedBefore = _focusedChildId.value
        val childToStop = targetChildId ?: focusedBefore
        if (childToStop == null) {
            stopAllRoutines(clearRemoteLiveSession = true)
            return
        }

        val stoppingFocused = (childToStop == focusedBefore)
        if (stoppingFocused) {
            bannerClearJob?.cancel()
        }

        childSlots.remove(childToStop)
        lastBgFlexTickSecByChild.remove(childToStop)
        if (activeIsCloudMode && activeOwnerId.isNotBlank() && _isLiveSyncEnabled.value) {
            enqueueLiveOp(childToStop, PendingLiveOp.Clear(activeOwnerId, childToStop))
        }

        if (!stoppingFocused && focusedBefore != null && childSlots.containsKey(focusedBefore)) {
            refreshAllSessionsSnapshot()
            persistAllSlotsToDisk()
            postFocusedNotification()
            return
        }

        val nextActive = childSlots.values.firstOrNull { it.uiState.routine != null && !it.uiState.isFinished }
        if (nextActive != null) {
            loadSlotIntoFocused(nextActive)
            refreshAllSessionsSnapshot()
            persistAllSlotsToDisk()
            if (childSlots.values.any { it.uiState.isRunning && !it.uiState.isFinished }) {
                startTicker()
            }
            RoutineTimerService.startOrUpdate(appContext)
        } else {
            tickerJob?.cancel()
            pauseStartedEpochMillis = null
            totalPausedMillis = 0L
            currentLastUpdatedByDeviceId = ""
            currentLastRemoteUpdatedAtMillis = 0L
            currentRunId = ""
            currentWatermarkEpochMillis = 0L
            currentServerSegmentEndEpochMillis = 0L
            currentServerEffectiveTargetEpochMillis = 0L
            currentIsServerClockAnchored = false
            lastFallbackNotifTickSec = -1L
            _focusedChildId.value = null
            childSlots.clear()
            lastBgFlexTickSecByChild.clear()
            _allSessions.value = emptyMap()
            ioScope.launch {
                diskWriteMutex.withLock {
                    runCatching { sessionStore.clear() }
                        .onFailure { Log.w(TAG, "Could not clear active timer sessions", it) }
                }
            }
            _uiState.value = ActiveTimerUiState(isMuted = audioEngine.isMuted)
            RoutineTimerService.stop(appContext)
            RoutineNotificationHelper.cancelActiveNotification(appContext)
        }
    }

    fun recomputeTimingNow() {
        tickAllActiveSlots(now = System.currentTimeMillis())
    }

    private fun tickAllActiveSlots(now: Long): Boolean {
        // 1. Tick background running child slots so switcher pills, chimes, & flex plans stay live
        val focusedId = _focusedChildId.value
        var anyChanged = false
        var backgroundNeedsPersist = false
        for (slot in childSlots.values) {
            if (slot.childId == focusedId) continue
            val slotState = slot.uiState
            val bgRoutine = slotState.routine
            if (bgRoutine == null || !slotState.isRunning || slotState.isFinished) continue
            val signed = slot.segmentEndEpochMillis - now
            val rem = signed.coerceAtLeast(0L)
            val over = if (signed <= 0L) (-signed).coerceAtLeast(1L) else 0L
            val bgSeg = bgRoutine.segments.getOrNull(slotState.currentSegmentIndex)
            val remSec = if (rem > 0L) ((rem + 999L) / 1000L).toInt() else 0
            if (bgSeg != null) {
                if (signed > 0L) {
                    if (slotState.totalMillisInSegment > 45_000L &&
                        remSec in 1..30 &&
                        slot.warningPlayedSegmentId != bgSeg.segmentId
                    ) {
                        slot.warningPlayedSegmentId = bgSeg.segmentId
                        audioEngine.playWarningChime()
                        backgroundNeedsPersist = true
                    }
                } else if (slot.overtimeChimePlayedSegmentId != bgSeg.segmentId) {
                    slot.overtimeChimePlayedSegmentId = bgSeg.segmentId
                    audioEngine.playOvertimeStartChime()
                    RoutineNotificationHelper.postStepOvertimeNotification(
                        context = appContext,
                        stepTitle = bgSeg.title,
                        routineTitle = bgRoutine.title,
                        childName = slotState.childName
                    )
                    backgroundNeedsPersist = true
                }
            }

            // Refresh flex schedule & schedule delta once per second for background children with deadlines
            var nextFlex = slotState.flexSchedule
            var nextDelta = slotState.scheduleDeltaSeconds
            val secBucket = (now / 1000L).toInt()
            if (slotState.effectiveTargetEpochMillis != null &&
                lastBgFlexTickSecByChild[slot.childId] != secBucket
            ) {
                lastBgFlexTickSecByChild[slot.childId] = secBucket
                val secondsUntilDeadline = computeSecondsUntilDeadline(slotState.effectiveTargetEpochMillis)
                val savedRemSecMap = buildSavedRemainingSecondsMap(slotState.savedProgressBySegmentId)
                nextFlex = TreeGrowthEngine.computeFlexSchedule(
                    segments = bgRoutine.segments,
                    currentIndex = slotState.currentSegmentIndex,
                    remainingCurrentSegmentSeconds = remSec,
                    completedIds = slotState.completedSegmentIds,
                    secondsUntilTargetDeadline = secondsUntilDeadline,
                    savedRemainingSecondsById = savedRemSecMap,
                    skippedIds = slotState.skippedSegmentIds
                )
                nextDelta = computeScheduleDelta(
                    segments = bgRoutine.segments,
                    currentIndex = slotState.currentSegmentIndex,
                    remainingCurrentSec = remSec,
                    completedIds = slotState.completedSegmentIds,
                    flexPlan = nextFlex,
                    secondsUntilDeadline = secondsUntilDeadline,
                    savedRemainingSecondsById = savedRemSecMap,
                    skippedIds = slotState.skippedSegmentIds
                )
            }

            slot.uiState = slotState.copy(
                remainingMillisInSegment = rem,
                overtimeMillisInSegment = over,
                flexSchedule = nextFlex,
                scheduleDeltaSeconds = nextDelta
            )
            anyChanged = true
        }
        if (backgroundNeedsPersist) {
            persistAllSlotsToDisk()
        }

        // 2. Tick the focused child slot
        val state = _uiState.value
        val routine = state.routine
        if (routine != null && state.isRunning && !state.isFinished) {
            val signedRemainingMs = segmentEndEpochMillis - now
            val currentSeg = routine.segments.getOrNull(state.currentSegmentIndex)
            if (currentSeg != null) {
                if (signedRemainingMs > 0L) {
                    val remainingSec = ((signedRemainingMs + 999L) / 1000L).toInt()
                    if (state.totalMillisInSegment > 45_000L &&
                        remainingSec in 1..30 &&
                        warningPlayedSegmentId != currentSeg.segmentId
                    ) {
                        warningPlayedSegmentId = currentSeg.segmentId
                        audioEngine.playWarningChime()
                        persistCurrentSession(publishLive = false)
                    }
                    updateTimingAndFlex(remainingMs = signedRemainingMs, overtimeMs = 0L)
                } else {
                    val overtimeMs = (-signedRemainingMs).coerceAtLeast(1L)
                    var overtimeBanner: TimerFeedbackBanner? = null
                    if (overtimeChimePlayedSegmentId != currentSeg.segmentId) {
                        overtimeChimePlayedSegmentId = currentSeg.segmentId
                        audioEngine.playOvertimeStartChime()
                        RoutineNotificationHelper.postStepOvertimeNotification(
                            context = appContext,
                            stepTitle = currentSeg.title,
                            routineTitle = routine.title,
                            childName = state.childName
                        )
                        overtimeBanner = createBanner(
                            message = "Time's up for ${currentSeg.title} — tap All Done when ready!",
                            kind = FeedbackKind.OVERTIME_STARTED
                        )
                        scheduleBannerClear(overtimeBanner.id)
                        persistCurrentSession(publishLive = false)
                    }
                    updateTimingAndFlex(
                        remainingMs = 0L,
                        overtimeMs = overtimeMs,
                        fallbackBanner = overtimeBanner
                    )
                }
            }
            anyChanged = true
        }

        if (anyChanged) {
            refreshAllSessionsSnapshot()
        }
        return anyChanged
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                delay(150L)
                val now = System.currentTimeMillis()
                tickAllActiveSlots(now)

                // If RoutineTimerService could not enter foreground (e.g. Android 12+ background FGS restriction),
                // keep the direct notification refreshed once per second while this process is awake.
                val state = _uiState.value
                if (state.routine != null && state.isRunning && !state.isFinished && !RoutineTimerService.isForegroundRunning) {
                    val secBucket = now / 1000L
                    if (secBucket != lastFallbackNotifTickSec) {
                        lastFallbackNotifTickSec = secBucket
                        postFocusedNotification()
                    }
                }

                if (childSlots.values.none { it.uiState.isRunning && !it.uiState.isFinished } &&
                    !(state.isRunning && !state.isFinished)
                ) {
                    break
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
            savedRemainingSecondsById = savedRemSecMap,
            skippedIds = state.skippedSegmentIds
        )
        val delta = computeScheduleDelta(
            segments = routine.segments,
            currentIndex = state.currentSegmentIndex,
            remainingCurrentSec = remainingSec,
            completedIds = state.completedSegmentIds,
            flexPlan = newPlan,
            secondsUntilDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMap,
            skippedIds = state.skippedSegmentIds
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
            savedRemainingSecondsById = savedRemSecMapBeforeNext,
            skippedIds = state.skippedSegmentIds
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
            trimmedIds = recomputedPlan.trimmedSegmentIds,
            skippedIds = state.skippedSegmentIds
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
            savedRemainingSecondsById = savedRemSecMapAfterNext,
            skippedIds = state.skippedSegmentIds
        )
        val delta = computeScheduleDelta(
            segments = routine.segments,
            currentIndex = nextIndex,
            remainingCurrentSec = nextRemSec,
            completedIds = updatedCompleted,
            flexPlan = finalPlan,
            secondsUntilDeadline = secondsUntilDeadline,
            savedRemainingSecondsById = savedRemSecMapAfterNext,
            skippedIds = state.skippedSegmentIds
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
            postFocusedNotification()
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

        // One-time routines do not mutate tree growth unless the parent opts to keep them as daily
        val countsForTree = !routine.oneTime
        val afterTree = if (countsForTree) {
            val newTotalOnTime = priorTree.totalOnTimeCompletions + if (onTime) 1 else 0
            val newTotalCompletions = priorTree.totalCompletions + 1
            TreeGrowthEngine.evaluate(newTotalOnTime, newTotalCompletions)
        } else {
            priorTree
        }
        val leveledUp = countsForTree && onTime && afterTree.stage != priorTree.stage
        val finishedChildId = _uiState.value.childId
        val finishedChildName = _uiState.value.childName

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
                updatedRoutineOnTimeCount = routine.onTimeCountFor(finishedChildId) + if (countsForTree && onTime) 1 else 0,
                feedbackBanner = null
            )
        }

        // Update slot & publish terminal finished state to other caregivers via Pro Live Sync
        saveFocusedIntoSlot()
        publishFocusedLiveSessionIfEnabled()
        // Remove finished child from persisted disk sessions so reboot won't resurrect it
        persistAllSlotsToDisk()
        refreshAllSessionsSnapshot()

        // Keep the ticker alive if any OTHER child slot is still running!
        if (childSlots.values.any { it.uiState.isRunning && !it.uiState.isFinished }) {
            if (tickerJob == null || tickerJob?.isActive != true) {
                startTicker()
            }
        } else {
            tickerJob?.cancel()
        }

        if (childSlots.values.none { it.uiState.routine != null && !it.uiState.isFinished }) {
            RoutineTimerService.stop(appContext)
            RoutineNotificationHelper.cancelActiveNotification(appContext)
        } else {
            val another = childSlots.values.firstOrNull { it.uiState.routine != null && !it.uiState.isFinished }
            if (another != null) {
                RoutineNotificationHelper.postOrUpdateDirect(
                    context = appContext,
                    state = another.uiState,
                    segmentEndEpochMillis = another.segmentEndEpochMillis,
                    otherActiveCount = (childSlots.values.count { !it.uiState.isFinished } - 1).coerceAtLeast(0)
                )
            }
        }

        audioEngine.playRoutineCelebration(onTime)
        if (fromNotification) {
            RoutineNotificationHelper.postCompletionNotification(
                context = appContext,
                routineTitle = routine.title,
                finishedOnTime = onTime,
                childName = finishedChildName
            )
        }

        if (routine.id.isNotBlank() && !routine.oneTime) {
            val repo = resolveStore()
            val ownerId = activeOwnerId
            completionRecordJob = scope.launch {
                val result = repo.recordRoutineCompletion(
                    userId = ownerId,
                    routineId = routine.id,
                    finishedOnTime = onTime,
                    childId = finishedChildId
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

    private fun persistCurrentSession(publishLive: Boolean = true) {
        if (publishLive) {
            // A local mutation (pause, resume, step switch, advance, time edit) rewrote
            // segmentEndEpochMillis. The old server anchor describes the previous timing and
            // would be re-applied on the next clock calibration, so drop it. Publishing
            // re-establishes a fresh anchor when the clock is calibrated and the timer runs.
            currentServerSegmentEndEpochMillis = 0L
            currentServerEffectiveTargetEpochMillis = 0L
            currentIsServerClockAnchored = false
        }
        saveFocusedIntoSlot()
        refreshAllSessionsSnapshot()
        persistAllSlotsToDisk()
        if (publishLive) {
            publishFocusedLiveSessionIfEnabled()
        }
    }

    private fun publishFocusedLiveSessionIfEnabled() {
        if (!activeIsCloudMode || activeOwnerId.isBlank() || !_isLiveSyncEnabled.value) return
        val focusedId = _focusedChildId.value ?: return
        val slot = childSlots[focusedId] ?: return
        if (slot.uiState.routine == null) return

        val nowMs = System.currentTimeMillis()
        val estimatedServerNow = if (isServerClockCalibrated) nowMs + serverClockOffsetMillis else nowMs
        val nextRev = maxOf(slot.revision, lastKnownRevisionByChild[focusedId] ?: 0L) + 1L
        val nextWm = LiveTimerSyncPolicy.nextMonotonicWatermark(
            estimatedServerNowMs = estimatedServerNow,
            previousHighWaterMs = maxOf(slot.watermarkEpochMillis, lastKnownWatermarkByChild[focusedId] ?: 0L)
        )
        val resolvedRunId = slot.runId.ifBlank { currentRunId.ifBlank { LiveTimerSyncPolicy.newRunId() } }

        slot.revision = nextRev
        slot.watermarkEpochMillis = nextWm
        slot.runId = resolvedRunId
        slot.lastUpdatedByDeviceId = localDeviceId
        slot.lastRemoteUpdatedAtMillis = estimatedServerNow
        currentRevision = nextRev
        currentWatermarkEpochMillis = nextWm
        currentRunId = resolvedRunId
        currentLastUpdatedByDeviceId = localDeviceId
        currentLastRemoteUpdatedAtMillis = estimatedServerNow
        lastKnownRevisionByChild[focusedId] = nextRev
        lastKnownWatermarkByChild[focusedId] = nextWm

        val liveDoc = LiveTimerSyncBridge.toLiveSession(
            slot = slot,
            deviceId = localDeviceId,
            caregiverName = activeCaregiverName,
            nowLocalEpochMillis = nowMs,
            serverClockOffsetMillis = serverClockOffsetMillis,
            isServerClockCalibrated = isServerClockCalibrated
        ) ?: return

        if (isServerClockCalibrated && liveDoc.status == LiveRoutineSession.STATUS_RUNNING) {
            slot.serverSegmentEndEpochMillis = liveDoc.segmentEndEpochMillis
            slot.serverEffectiveTargetEpochMillis = liveDoc.effectiveTargetEpochMillis
            slot.isServerClockAnchored = true
            currentServerSegmentEndEpochMillis = liveDoc.segmentEndEpochMillis
            currentServerEffectiveTargetEpochMillis = liveDoc.effectiveTargetEpochMillis
            currentIsServerClockAnchored = true
        }

        enqueueLiveOp(focusedId, PendingLiveOp.Publish(activeOwnerId, liveDoc))
    }

    private fun enqueueLiveOp(childId: String, op: PendingLiveOp) {
        synchronized(publishQueueLock) {
            pendingLiveOpByChild[childId] = op
            if (activePublishDrainJobByChild[childId]?.isActive == true) {
                return
            }
            activePublishDrainJobByChild[childId] = scope.launch {
                try {
                    while (true) {
                        val nextOp = synchronized(publishQueueLock) {
                            pendingLiveOpByChild.remove(childId)
                        } ?: break
                        val repo = resolveStore()
                        when (nextOp) {
                            is PendingLiveOp.Publish -> {
                                val result = repo.publishLiveSessionConflictAware(nextOp.ownerId, nextOp.session)
                                if (result.isFailure) {
                                    val err = result.exceptionOrNull()
                                    if (err is CancellationException) throw err
                                    Log.w(TAG, "Failed to publish live timer session for child=$childId", err)
                                    SyncDiagnosticsLogger.error(
                                        category = SyncLogCategory.LIVE_TIMER,
                                        action = "publish_live_session_failed",
                                        message = err?.message ?: "Live timer publish failed for child=$childId (rev=${nextOp.session.revision}, wm=${nextOp.session.watermarkEpochMillis})",
                                        errorCode = err?.javaClass?.simpleName
                                    )
                                } else {
                                    val superseding = result.getOrNull()
                                    if (superseding != null) {
                                        applyRemoteLiveSessions(
                                            remoteSessions = listOf(superseding),
                                            snapshotFromCache = false,
                                            snapshotHasPendingWrites = false
                                        )
                                    }
                                }
                            }
                            is PendingLiveOp.Clear -> {
                                repo.clearLiveSession(nextOp.ownerId, nextOp.childId)
                            }
                        }
                    }
                } finally {
                    synchronized(publishQueueLock) {
                        activePublishDrainJobByChild.remove(childId)
                    }
                }
            }
        }
    }

    private fun persistAllSlotsToDisk() {
        if (activeOwnerId.isBlank()) {
            ioScope.launch {
                diskWriteMutex.withLock {
                    runCatching { sessionStore.clear() }
                        .onFailure { Log.w(TAG, "Could not clear active timer sessions", it) }
                }
            }
            return
        }
        val focusedIdSnapshot = _focusedChildId.value
        val activePersisted = childSlots.values
            .filter { it.uiState.routine != null && !it.uiState.isFinished }
            .mapNotNull { slot ->
                val routine = slot.uiState.routine ?: return@mapNotNull null
                PersistedTimerSession(
                    childId = slot.childId,
                    childName = slot.childName,
                    childColorKey = slot.childColorKey,
                    routine = routine,
                    currentSegmentIndex = slot.uiState.currentSegmentIndex,
                    currentSegmentActiveItemCount = slot.uiState.currentSegmentActiveItemCount,
                    totalMillisInSegment = slot.uiState.totalMillisInSegment,
                    segmentEndEpochMillis = slot.segmentEndEpochMillis,
                    pausedRemainingMillis = slot.uiState.remainingMillisInSegment,
                    pausedOvertimeMillis = slot.uiState.overtimeMillisInSegment,
                    isRunning = slot.uiState.isRunning,
                    isMuted = slot.uiState.isMuted,
                    routineStartEpochMillis = slot.routineStartEpochMillis,
                    pauseStartedEpochMillis = slot.pauseStartedEpochMillis,
                    totalPausedMillis = slot.totalPausedMillis,
                    effectiveTargetEpochMillis = slot.uiState.effectiveTargetEpochMillis,
                    completedSegmentIds = slot.uiState.completedSegmentIds,
                    skippedSegmentIds = slot.uiState.skippedSegmentIds,
                    hasLiveRoutineChanges = slot.uiState.hasLiveRoutineChanges,
                    savedProgressBySegmentId = slot.uiState.savedProgressBySegmentId,
                    segmentOvertimeMillisById = slot.uiState.segmentOvertimeMillisById,
                    warningPlayedSegmentId = slot.warningPlayedSegmentId,
                    overtimeChimePlayedSegmentId = slot.overtimeChimePlayedSegmentId,
                    priorTreeOnTime = slot.uiState.previousTreeState.totalOnTimeCompletions,
                    priorTreeTotal = slot.uiState.previousTreeState.totalCompletions,
                    sessionOwnerId = activeOwnerId,
                    isCloudMode = activeIsCloudMode,
                    revision = slot.revision,
                    runId = slot.runId,
                    watermarkEpochMillis = slot.watermarkEpochMillis,
                    lastUpdatedByDeviceId = slot.lastUpdatedByDeviceId,
                    lastRemoteUpdatedAtMillis = slot.lastRemoteUpdatedAtMillis,
                    serverSegmentEndEpochMillis = slot.serverSegmentEndEpochMillis,
                    serverEffectiveTargetEpochMillis = slot.serverEffectiveTargetEpochMillis,
                    isServerClockAnchored = slot.isServerClockAnchored,
                    savedAtEpochMillis = System.currentTimeMillis()
                )
            }
        ioScope.launch {
            diskWriteMutex.withLock {
                try {
                    if (activePersisted.isEmpty()) {
                        sessionStore.clear()
                    } else {
                        sessionStore.saveAll(focusedIdSnapshot, activePersisted)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Could not persist active timer sessions", e)
                }
            }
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
        savedRemainingSecondsById: Map<String, Int>,
        skippedIds: Set<String> = emptySet()
    ): Int? {
        if (secondsUntilDeadline == null) return null
        val otherUnfinished = segments.indices
            .filter { idx ->
                idx != currentIndex &&
                    segments[idx].segmentId !in completedIds &&
                    segments[idx].segmentId !in skippedIds &&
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
