package com.example.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import com.example.R
import com.google.android.gms.tasks.Task
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Household-scoped Cloud Firestore RoutineStore with reliable multi-device sync, shared
 * caregiver households, per-child Growing Trees, and Pro Live Routine Sync.
 *
 * Key reliability guarantees:
 * - **Non-destructive cloud sync by default**: Every signed-in account keeps a durable local vault
 *   (`CloudLocalVault`). A bad, empty, partial, or stale cloud snapshot NEVER deletes local
 *   routines, Growing Tree progress, children, or custom drawings. Deletes are ONLY executed when
 *   an explicit delete tombstone is recorded in the Cloud Delete Register
 *   (`/households/{hhId}/deleteRegister`).
 * - **Monotonic progress protection**: Growing Tree completions and routine completions never
 *   decrease when merging cloud state.
 * - Zero composite indexes required: all subcollection queries filter solely by
 *   `whereArrayContains("memberUids", uid)` and sort in Kotlin.
 * - Persists `lastSyncedAtMillis` across app restarts and verifies live `Source.SERVER`
 *   reachability in `syncNow()` without hanging on stale write queues.
 * - Watches `/users/{uid}` in real time so joining or switching households on a phone
 *   updates a tablet signed into the same Google account automatically.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RoutineRepository(
    private val dbLazy: Lazy<FirebaseFirestore>,
    private val authLazy: Lazy<FirebaseAuth> = lazy { Firebase.auth },
    private val appContext: Context? = null
) : RoutineStore {

    constructor(
        db: FirebaseFirestore,
        auth: FirebaseAuth = Firebase.auth,
        appContext: Context? = null
    ) : this(
        dbLazy = lazyOf(db),
        authLazy = lazyOf(auth),
        appContext = appContext
    )

    constructor(context: Context) : this(
        dbLazy = lazy {
            FirebaseFirestore.getInstance(
                context.applicationContext.getString(R.string.firestore_database_id)
            )
        },
        appContext = context.applicationContext
    )

    override val isCloudBacked: Boolean = true

    private val db: FirebaseFirestore
        get() = dbLazy.value

    private val auth: FirebaseAuth
        get() = authLazy.value

    private val coordinator: HouseholdSyncCoordinator by lazy {
        HouseholdSyncCoordinator(db, appContext)
    }
    private val reconciler: CloudVaultReconciler by lazy {
        CloudVaultReconciler(db, appContext)
    }
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val listenerLock = Any()
    private val bootstrapMutex = Mutex()
    private val vaultMutex = Mutex()
    private val reconcileMutex = Mutex()
    private val pendingWriteTasks = AtomicInteger(0)

    private val activeHouseholdIdFlow = MutableStateFlow<String?>(null)
    private val listenerGeneration = MutableStateFlow(0)
    private val latestHousehold = MutableStateFlow<Household?>(null)
    private val liveSyncEnabledFlow = MutableStateFlow(true)
    private val vaultStateFlow = MutableStateFlow<CloudVaultSnapshot?>(null)
    private val routinesSnapshotReadyFlow = MutableStateFlow(false)
    private val knownIconIds: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())
    private val knownSessionIds: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())
    private val knownDeleteRegisterIds: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())
    private val protectedChildIds: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())
    private val protectedRoutineIds: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())
    private val protectedIconIds: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())
    private val listenerStatusMap = ConcurrentHashMap<String, String>()

    @Volatile
    private var vaultStorage: CloudLocalVault? = null

    @Volatile
    private var vaultLoadedUid: String? = null

    @Volatile
    private var isReleased: Boolean = false

    @Volatile
    private var bootstrapVerifiedThisSession: Boolean = false

    @Volatile
    private var routinesHasPendingWrites: Boolean = false

    @Volatile
    private var childrenHasPendingWrites: Boolean = false

    @Volatile
    private var iconsHasPendingWrites: Boolean = false

    @Volatile
    private var routinesFromCache: Boolean = false

    @Volatile
    private var childrenFromCache: Boolean = false

    @Volatile
    private var iconsFromCache: Boolean = false

    @Volatile
    private var hasReceivedAnySnapshot: Boolean = false

    @Volatile
    private var hasServerDeleteRegisterSnapshot: Boolean = false

    @Volatile
    private var hasPendingProgressPush: Boolean = false

    @Volatile
    private var protectedLocalItemCount: Int = 0

    @Volatile
    private var isDeviceOnline: Boolean = true

    @Volatile
    private var isManualSyncRunning: Boolean = false

    @Volatile
    private var lastSyncedAtMillis: Long? = null

    @Volatile
    private var persistentSyncError: String? = null

    private val _syncStatus = MutableStateFlow(CloudSyncStatus())

    private val connectivityManager: ConnectivityManager? by lazy {
        appContext?.applicationContext?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    }

    @Volatile
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    @Volatile
    private var snapshotsInSyncRegistration: ListenerRegistration? = null

    @Volatile
    private var userProfileRegistration: ListenerRegistration? = null

    @Volatile
    private var deleteRegisterRegistration: ListenerRegistration? = null

    @Volatile
    private var deleteRegisterHouseholdId: String? = null

    @Volatile
    private var autoReconcileJob: Job? = null

    init {
        // Defer Firestore SDK startup, SharedPreferences reads, and ConnectivityManager IPC
        // off the main thread so first-frame composition never blocks SurfaceSyncGroup.
        repoScope.launch {
            if (isReleased) return@launch
            isDeviceOnline = queryDeviceOnline()
            val initialUid = runCatching { auth.currentUser?.uid }.getOrNull()
            if (initialUid != null && !isReleased) {
                ensureVaultLoaded(initialUid)
                if (lastSyncedAtMillis == null) {
                    lastSyncedAtMillis = coordinator.getLastSyncedAtMillis(initialUid)
                }
                val cachedHh = coordinator.getCachedHouseholdId(initialUid)
                if (cachedHh != null && activeHouseholdIdFlow.value == null) {
                    activeHouseholdIdFlow.value = cachedHh
                }
                SyncDiagnosticsLogger.info(
                    category = SyncLogCategory.BOOTSTRAP,
                    action = "repo_init",
                    message = "Cloud repo started (uid=${SyncDiagnosticsLogger.shortUid(initialUid)}, cachedHh=${cachedHh ?: "none"}, online=$isDeviceOnline)"
                )
                attachUserProfileListener(initialUid)
            }
            if (!isReleased) {
                registerNetworkMonitor()
                registerSnapshotsInSyncListener()
                publishSyncStatus()
            }
        }
    }

    fun release() {
        isReleased = true
        autoReconcileJob?.cancel()
        autoReconcileJob = null
        repoScope.cancel()
        synchronized(listenerLock) {
            userProfileRegistration?.remove()
            userProfileRegistration = null
            deleteRegisterRegistration?.remove()
            deleteRegisterRegistration = null
            deleteRegisterHouseholdId = null
            snapshotsInSyncRegistration?.remove()
            snapshotsInSyncRegistration = null
            val cb = networkCallback
            if (cb != null) {
                runCatching { connectivityManager?.unregisterNetworkCallback(cb) }
                networkCallback = null
            }
        }
    }

    private suspend fun ensureVaultLoaded(uid: String): CloudVaultSnapshot =
        vaultMutex.withLock { ensureVaultLoadedLocked(uid) }

    private fun ensureVaultLoadedLocked(uid: String): CloudVaultSnapshot {
        val current = vaultStateFlow.value
        if (vaultLoadedUid == uid && vaultStorage != null && current != null) {
            return current
        }
        val storage = CloudLocalVault(appContext, uid)
        val loaded = storage.load(uid)
        val (withLocalMode, absorbed) = reconciler.absorbLocalModeDataIfModified(uid, loaded)
        if (absorbed) {
            storage.save(withLocalMode)
        }
        vaultStorage = storage
        vaultLoadedUid = uid
        vaultStateFlow.value = withLocalMode
        return withLocalMode
    }

    private suspend fun mutateVault(
        uid: String,
        transform: (CloudVaultSnapshot) -> CloudVaultSnapshot
    ): CloudVaultSnapshot = vaultMutex.withLock {
        val current = ensureVaultLoadedLocked(uid)
        val next = transform(current)
        vaultStateFlow.value = next
        vaultStorage?.save(next)
        next
    }

    private suspend fun applyCloudSnapshotToVault(
        uid: String,
        hhId: String,
        bundle: CloudSnapshotBundle,
        isFromServer: Boolean
    ): NonDestructiveMergeResult {
        val result = vaultMutex.withLock {
            val current = ensureVaultLoadedLocked(uid)
            val merged = NonDestructiveSyncMerger.merge(
                localVault = current,
                cloudBundle = bundle,
                householdId = hhId
            )
            vaultStateFlow.value = merged.mergedVault
            vaultStorage?.save(merged.mergedVault)
            merged
        }

        if (bundle.children != null) {
            protectedChildIds.clear()
            protectedChildIds.addAll(result.protectedMissingChildIds)
        }
        if (bundle.routines != null) {
            protectedRoutineIds.clear()
            protectedRoutineIds.addAll(result.protectedMissingRoutineIds)
        }
        if (bundle.customIcons != null) {
            protectedIconIds.clear()
            protectedIconIds.addAll(result.protectedMissingIconIds)
        }
        if (result.childrenNeedingProgressPush.isNotEmpty() || result.routinesNeedingProgressPush.isNotEmpty()) {
            hasPendingProgressPush = true
        }
        protectedLocalItemCount = protectedChildIds.size + protectedRoutineIds.size + protectedIconIds.size

        if (result.executedExplicitDeletes.isNotEmpty()) {
            SyncDiagnosticsLogger.info(
                category = SyncLogCategory.SYNC,
                action = "explicit_cloud_deletes_applied",
                message = "Applied ${result.executedExplicitDeletes.size} explicit delete(s) from Cloud Delete Register",
                path = "households/$hhId/deleteRegister"
            )
        }
        if (result.totalProtectedItems > 0 || result.childrenNeedingProgressPush.isNotEmpty() || result.routinesNeedingProgressPush.isNotEmpty()) {
            SyncDiagnosticsLogger.warn(
                category = SyncLogCategory.SYNC,
                action = "non_destructive_sync_protected_local",
                message = "Protected local data missing or ahead of cloud snapshot (children=${result.protectedMissingChildIds.size}, routines=${result.protectedMissingRoutineIds.size}, icons=${result.protectedMissingIconIds.size}, childProgressAhead=${result.childrenNeedingProgressPush.size}, routineProgressAhead=${result.routinesNeedingProgressPush.size})",
                path = "households/$hhId"
            )
        }

        if (isFromServer && hasServerDeleteRegisterSnapshot) {
            scheduleAutoReconcileIfReady(uid, hhId)
        }
        return result
    }

    private fun attachDeleteRegisterListenerIfNeeded(uid: String, hhId: String) {
        synchronized(listenerLock) {
            if (isReleased) return
            if (deleteRegisterRegistration != null && deleteRegisterHouseholdId == hhId) return
            deleteRegisterRegistration?.remove()
            deleteRegisterHouseholdId = hhId
            hasServerDeleteRegisterSnapshot = false
            listenerStatusMap["deleteRegister"] = "ATTACHING"
            val path = "households/$hhId/deleteRegister"
            deleteRegisterRegistration = db.collection("households").document(hhId)
                .collection("deleteRegister")
                .whereArrayContains("memberUids", uid)
                .addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
                    if (err != null) {
                        listenerStatusMap["deleteRegister"] = "ERR(${err.code.name})"
                        if (auth.currentUser?.uid == uid) {
                            handleFirestoreError(err, OperationType.LIST, path)
                        }
                        return@addSnapshotListener
                    }
                    if (snap == null) return@addSnapshotListener
                    val entries = snap.toObjects(
                        CloudDeleteEntry::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                    knownDeleteRegisterIds.clear()
                    entries.forEach { entry ->
                        val key = entry.id.ifBlank { CloudDeleteEntry.entryId(entry.entityType, entry.entityId) }
                        if (key.isNotBlank()) knownDeleteRegisterIds.add(key)
                    }
                    val isServer = !snap.metadata.isFromCache
                    if (isServer) {
                        hasServerDeleteRegisterSnapshot = true
                    }
                    listenerStatusMap["deleteRegister"] = "OK(${if (isServer) "srv" else "cache"},${entries.size})"
                    repoScope.launch {
                        applyCloudSnapshotToVault(
                            uid = uid,
                            hhId = hhId,
                            bundle = CloudSnapshotBundle(deleteRegister = entries),
                            isFromServer = isServer
                        )
                        publishSyncStatus()
                    }
                }
        }
    }

    private fun detachDeleteRegisterListener() {
        synchronized(listenerLock) {
            deleteRegisterRegistration?.remove()
            deleteRegisterRegistration = null
            deleteRegisterHouseholdId = null
            hasServerDeleteRegisterSnapshot = false
        }
    }

    private fun scheduleAutoReconcileIfReady(uid: String, hhId: String) {
        if (isReleased || !isDeviceOnline || !hasServerDeleteRegisterSnapshot || isManualSyncRunning) return
        val vault = vaultStateFlow.value ?: return
        val needsWork = protectedLocalItemCount > 0 ||
            hasPendingProgressPush ||
            vault.pendingChildUpserts.isNotEmpty() ||
            vault.pendingRoutineUpserts.isNotEmpty() ||
            vault.pendingIconUpserts.isNotEmpty() ||
            vault.tombstones.values.any { it.pendingCloudSync }
        if (!needsWork) return

        autoReconcileJob?.cancel()
        autoReconcileJob = repoScope.launch {
            delay(AUTO_RECONCILE_DEBOUNCE_MS)
            if (isReleased || !isDeviceOnline || isManualSyncRunning) return@launch
            runServerReconcile(uid, hhId)
        }
    }

    private suspend fun runServerReconcile(uid: String, hhId: String): VaultReconcileResult? =
        reconcileMutex.withLock {
            if (isReleased || !isDeviceOnline) return@withLock null
            try {
                val hhRef = db.collection("households").document(hhId)
                val members = latestHousehold.value?.takeIf { it.id == hhId && uid in it.memberUids }?.memberUids
                    ?: runCatching {
                        val snap = hhRef.get(Source.SERVER).await()
                        (snap.get("memberUids") as? List<*>)?.filterIsInstance<String>()
                    }.getOrNull()?.takeIf { uid in it }
                    ?: listOf(uid)

                // Always fetch authoritative Cloud Delete Register FIRST before healing local items
                val serverDeletes = withTimeout(10_000L) {
                    hhRef.collection("deleteRegister")
                        .whereArrayContains("memberUids", uid)
                        .get(Source.SERVER)
                        .await()
                        .toObjects(CloudDeleteEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                val serverChildren = withTimeout(10_000L) {
                    hhRef.collection("children")
                        .whereArrayContains("memberUids", uid)
                        .get(Source.SERVER)
                        .await()
                        .toObjects(ChildProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                val serverRoutines = withTimeout(10_000L) {
                    hhRef.collection("routines")
                        .whereArrayContains("memberUids", uid)
                        .get(Source.SERVER)
                        .await()
                        .toObjects(Routine::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                val serverIcons = withTimeout(10_000L) {
                    hhRef.collection("customIcons")
                        .whereArrayContains("memberUids", uid)
                        .get(Source.SERVER)
                        .await()
                        .toObjects(CustomSketchIcon::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }

                hasServerDeleteRegisterSnapshot = true
                val currentVault = ensureVaultLoaded(uid)
                val reconcileResult = reconciler.reconcileWithServer(
                    uid = uid,
                    householdId = hhId,
                    members = members,
                    currentVault = currentVault,
                    serverChildren = serverChildren,
                    serverRoutines = serverRoutines,
                    serverIcons = serverIcons,
                    serverDeleteRegister = serverDeletes,
                    knownIconIds = knownIconIds,
                    knownDeleteRegisterIds = knownDeleteRegisterIds
                )
                vaultMutex.withLock {
                    vaultStateFlow.value = reconcileResult.updatedVault
                    vaultStorage?.save(reconcileResult.updatedVault)
                }
                protectedLocalItemCount = reconcileResult.protectedMissingCount
                if (reconcileResult.protectedMissingCount == 0) {
                    protectedChildIds.clear()
                    protectedRoutineIds.clear()
                    protectedIconIds.clear()
                }
                hasPendingProgressPush = false
                publishSyncStatus()
                reconcileResult
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SyncDiagnosticsLogger.warn(
                    category = SyncLogCategory.SYNC,
                    action = "auto_reconcile_deferred",
                    message = "Deferred vault reconciliation (local data remains safe): ${e.message}",
                    path = "households/$hhId"
                )
                null
            }
        }

    private fun attachUserProfileListener(uid: String) {
        synchronized(listenerLock) {
            if (isReleased) return
            userProfileRegistration?.remove()
            listenerStatusMap["userProfile"] = "ATTACHING"
            userProfileRegistration = db.collection("users").document(uid)
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        listenerStatusMap["userProfile"] = "ERR(${err.code.name})"
                        Log.w(TAG, "User profile listener error: ${err.code}", err)
                        SyncDiagnosticsLogger.error(
                            category = SyncLogCategory.LISTENER,
                            action = "user_profile_listener_error",
                            message = err.message ?: "User profile listener failed",
                            path = "users/$uid",
                            errorCode = err.code.name
                        )
                        return@addSnapshotListener
                    }
                    if (snap != null && snap.exists()) {
                        val src = if (snap.metadata.isFromCache) "cache" else "srv"
                        listenerStatusMap["userProfile"] = "OK($src)"
                        val hhId = snap.getString("activeHouseholdId")?.takeIf { it.isNotBlank() }
                        if (hhId != null && hhId != activeHouseholdIdFlow.value) {
                            SyncDiagnosticsLogger.info(
                                category = SyncLogCategory.LISTENER,
                                action = "active_household_switched",
                                message = "Profile switched activeHouseholdId from ${activeHouseholdIdFlow.value ?: "none"} to $hhId",
                                path = "users/$uid"
                            )
                            knownIconIds.clear()
                            knownSessionIds.clear()
                            knownDeleteRegisterIds.clear()
                            detachDeleteRegisterListener()
                            activeHouseholdIdFlow.value = hhId
                            coordinator.saveCachedHouseholdId(uid, hhId)
                        }
                        snap.getBoolean("liveSyncEnabled")?.let { enabled ->
                            if (liveSyncEnabledFlow.value != enabled) {
                                SyncDiagnosticsLogger.info(
                                    category = SyncLogCategory.LIVE_TIMER,
                                    action = "live_sync_pref_changed",
                                    message = "Profile updated liveSyncEnabled=$enabled",
                                    path = "users/$uid"
                                )
                            }
                            liveSyncEnabledFlow.value = enabled
                        }
                    } else {
                        listenerStatusMap["userProfile"] = "OK(missing)"
                    }
                }
        }
    }

    override suspend fun ensureHouseholdReady(
        userId: String,
        displayName: String?
    ): Result<Unit> = ensureHouseholdReadyInternal(
        userId = userId,
        displayName = displayName,
        forceRefresh = false
    )

    private suspend fun ensureHouseholdReadyInternal(
        userId: String,
        displayName: String?,
        forceRefresh: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        try {
            val uid = requireUserId(userId)
            val hhId = bootstrapMutex.withLock {
                if (userProfileRegistration == null) {
                    attachUserProfileListener(uid)
                }
                if (lastSyncedAtMillis == null) {
                    lastSyncedAtMillis = coordinator.getLastSyncedAtMillis(uid)
                }
                val alreadyActive = activeHouseholdIdFlow.value
                if (!forceRefresh && bootstrapVerifiedThisSession && alreadyActive != null) {
                    return@withLock alreadyActive
                }
                val resolved = coordinator.ensureHouseholdReady(
                    uid = uid,
                    displayName = displayName ?: auth.currentUser?.displayName
                )
                bootstrapVerifiedThisSession = true
                resolved
            }
            if (activeHouseholdIdFlow.value != hhId) {
                activeHouseholdIdFlow.value = hhId
            }
            persistentSyncError = null
            publishSyncStatus()
            if (forceRefresh) {
                SyncDiagnosticsLogger.info(
                    category = SyncLogCategory.BOOTSTRAP,
                    action = "household_ready_refresh",
                    message = "Verified household $hhId",
                    path = "households/$hhId",
                    durationMs = System.currentTimeMillis() - startedAt
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, "users/$userId")
            val code = extractFirestoreCode(e)
            if (!isTransientCode(code)) {
                persistentSyncError = buildFriendlySyncError(code)
            }
            publishSyncStatus()
            Result.failure(e)
        }
    }

    private suspend fun requireHouseholdContext(userId: String): Pair<String, List<String>> {
        val uid = requireUserId(userId)
        val hhId = activeHouseholdIdFlow.value ?: run {
            ensureHouseholdReady(uid, auth.currentUser?.displayName).getOrThrow()
            activeHouseholdIdFlow.value
                ?: throw IllegalStateException("Household could not be initialized.")
        }
        val cached = latestHousehold.value
        val members = if (cached != null && cached.id == hhId && uid in cached.memberUids) {
            cached.memberUids
        } else {
            val snap = runCatching {
                db.collection("households").document(hhId).get().await()
            }.getOrNull()
            val list = (snap?.get("memberUids") as? List<*>)?.filterIsInstance<String>().orEmpty()
            if (uid in list) list else listOf(uid)
        }
        return hhId to members.distinct().take(10)
    }

    override fun observeSyncStatus(): Flow<CloudSyncStatus> = _syncStatus.asStateFlow()

    override fun observeLiveSyncEnabled(userId: String): Flow<Boolean> =
        liveSyncEnabledFlow.asStateFlow()

    override fun clearSyncError() {
        persistentSyncError = null
        _syncStatus.update { it.copy(lastError = null, snackbarError = null) }
        publishSyncStatus()
    }

    override fun clearSnackbarError() {
        _syncStatus.update { it.copy(snackbarError = null) }
    }

    override fun observeHousehold(userId: String): Flow<Household?> =
        householdIdFlowFor(userId).flatMapLatest { hhId ->
            val uid = requireUserId(userId)
            val path = "households/$hhId"
            listenerStatusMap["household"] = "ATTACHING"
            db.collection("households").document(hhId)
                .snapshots(MetadataChanges.INCLUDE)
                .map { snap ->
                    val household = if (snap.exists()) {
                        snap.toObject(
                            Household::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else null
                    val src = if (snap.metadata.isFromCache) "cache" else "srv"
                    listenerStatusMap["household"] = "OK($src,${household?.memberUids?.size ?: 0}m)"
                    latestHousehold.value = household
                    if (household != null) {
                        hasReceivedAnySnapshot = true
                        if (!snap.metadata.isFromCache && !snap.metadata.hasPendingWrites()) {
                            markSyncedNow(uid)
                        }
                        publishSyncStatus()
                    }
                    household
                }
                .catch { error ->
                    val firestoreError = extractFirestoreException(error)
                    if (firestoreError == null && error is CancellationException) throw error
                    listenerStatusMap["household"] = "ERR(${firestoreError?.code?.name ?: "UNKNOWN"})"
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(firestoreError ?: error, OperationType.GET, path)
                    }
                    emit(latestHousehold.value)
                }
        }

    override fun observeChildren(userId: String): Flow<List<ChildProfile>> = channelFlow {
        val uid = requireUserId(userId)
        val initialVault = ensureVaultLoaded(uid)
        if (initialVault.children.isNotEmpty()) {
            send(initialVault.children)
        }
        val emitterJob = launch {
            vaultStateFlow.filterNotNull()
                .map { it.children }
                .distinctUntilChanged()
                .collect { send(it) }
        }
        try {
            householdIdFlowFor(uid).collectLatest { hhId ->
                attachDeleteRegisterListenerIfNeeded(uid, hhId)
                val path = "households/$hhId/children"
                listenerStatusMap["children"] = "ATTACHING"
                db.collection("households").document(hhId).collection("children")
                    .whereArrayContains("memberUids", uid)
                    .snapshots(MetadataChanges.INCLUDE)
                    .catch { error ->
                        val firestoreError = extractFirestoreException(error)
                        if (firestoreError == null && error is CancellationException) throw error
                        listenerStatusMap["children"] = "ERR(${firestoreError?.code?.name ?: "UNKNOWN"})"
                        childrenHasPendingWrites = false
                        childrenFromCache = false
                        if (auth.currentUser?.uid == uid) {
                            handleFirestoreError(firestoreError ?: error, OperationType.LIST, path)
                        }
                        publishSyncStatus()
                        // Non-destructive: never emit emptyList() on error; keep local vault children safe.
                    }
                    .collect { snap ->
                        hasReceivedAnySnapshot = true
                        childrenHasPendingWrites = snap.metadata.hasPendingWrites()
                        childrenFromCache = snap.metadata.isFromCache
                        val src = if (childrenFromCache) "cache" else "srv"
                        val pendingTag = if (childrenHasPendingWrites) ",pending" else ""
                        listenerStatusMap["children"] = "OK($src,${snap.size()}$pendingTag)"
                        val cloudChildren = snap.toObjects(
                            ChildProfile::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ).sortedWith(compareBy<ChildProfile> { it.sortOrder }.thenBy { it.name.lowercase() })
                        applyCloudSnapshotToVault(
                            uid = uid,
                            hhId = hhId,
                            bundle = CloudSnapshotBundle(children = cloudChildren),
                            isFromServer = !childrenFromCache && !childrenHasPendingWrites
                        )
                        if (!childrenHasPendingWrites && !childrenFromCache) {
                            isDeviceOnline = true
                            markSyncedNow(uid)
                        }
                        publishSyncStatus()
                    }
            }
        } finally {
            emitterJob.cancel()
        }
    }

    override fun observeRoutines(userId: String): Flow<List<Routine>> = channelFlow {
        val uid = requireUserId(userId)
        val initialVault = ensureVaultLoaded(uid)
        if (initialVault.routines.isNotEmpty()) {
            send(initialVault.routines)
        }
        val emitterJob = launch {
            combine(vaultStateFlow.filterNotNull(), routinesSnapshotReadyFlow) { vault, snapshotReady ->
                if (vault.routines.isNotEmpty() || snapshotReady) vault.routines else null
            }.filterNotNull().distinctUntilChanged().collect { send(it) }
        }
        try {
            householdIdFlowFor(uid).collectLatest { hhId ->
                attachDeleteRegisterListenerIfNeeded(uid, hhId)
                val path = "households/$hhId/routines"
                listenerStatusMap["routines"] = "ATTACHING"
                db.collection("households").document(hhId).collection("routines")
                    .whereArrayContains("memberUids", uid)
                    .snapshots(MetadataChanges.INCLUDE)
                    .catch { error ->
                        val firestoreError = extractFirestoreException(error)
                        if (firestoreError == null && error is CancellationException) throw error
                        listenerStatusMap["routines"] = "ERR(${firestoreError?.code?.name ?: "UNKNOWN"})"
                        if (auth.currentUser?.uid == uid) {
                            handleFirestoreError(firestoreError ?: error, OperationType.LIST, path)
                            persistentSyncError = buildFriendlySyncError(firestoreError?.code)
                            publishSyncStatus()
                        }
                        // Non-destructive: only fail stream when local vault has no routines at all.
                        if (vaultStateFlow.value?.routines.isNullOrEmpty()) {
                            throw error
                        }
                    }
                    .collect { snap ->
                        val prevStatus = listenerStatusMap["routines"]
                        hasReceivedAnySnapshot = true
                        routinesHasPendingWrites = snap.metadata.hasPendingWrites()
                        routinesFromCache = snap.metadata.isFromCache
                        val src = if (routinesFromCache) "cache" else "srv"
                        val pendingTag = if (routinesHasPendingWrites) ",pending" else ""
                        val nextStatus = "OK($src,${snap.size()}$pendingTag)"
                        listenerStatusMap["routines"] = nextStatus
                        if (prevStatus != nextStatus) {
                            SyncDiagnosticsLogger.info(
                                category = SyncLogCategory.LISTENER,
                                action = "routines_snapshot",
                                message = "Routines listener -> $nextStatus",
                                path = path
                            )
                        }
                        val cloudRoutines = snap.toObjects(
                            Routine::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ).sortedWith(compareBy<Routine> { it.sortOrder }.thenBy { it.title.lowercase() })
                        applyCloudSnapshotToVault(
                            uid = uid,
                            hhId = hhId,
                            bundle = CloudSnapshotBundle(routines = cloudRoutines),
                            isFromServer = !routinesFromCache && !routinesHasPendingWrites
                        )
                        routinesSnapshotReadyFlow.value = true
                        if (!routinesHasPendingWrites && !routinesFromCache) {
                            isDeviceOnline = true
                            markSyncedNow(uid)
                        }
                        publishSyncStatus()
                    }
            }
        } finally {
            emitterJob.cancel()
        }
    }

    override fun observeCustomIcons(userId: String): Flow<List<CustomSketchIcon>> = channelFlow {
        val uid = requireUserId(userId)
        val initialVault = ensureVaultLoaded(uid)
        if (initialVault.customIcons.isNotEmpty()) {
            send(initialVault.customIcons)
        }
        val emitterJob = launch {
            vaultStateFlow.filterNotNull()
                .map { it.customIcons }
                .distinctUntilChanged()
                .collect { send(it) }
        }
        try {
            householdIdFlowFor(uid).collectLatest { hhId ->
                attachDeleteRegisterListenerIfNeeded(uid, hhId)
                val path = "households/$hhId/customIcons"
                listenerStatusMap["customIcons"] = "ATTACHING"
                db.collection("households").document(hhId).collection("customIcons")
                    .whereArrayContains("memberUids", uid)
                    .snapshots(MetadataChanges.INCLUDE)
                    .catch { error ->
                        val firestoreError = extractFirestoreException(error)
                        if (firestoreError == null && error is CancellationException) throw error
                        listenerStatusMap["customIcons"] = "ERR(${firestoreError?.code?.name ?: "UNKNOWN"})"
                        iconsFromCache = false
                        iconsHasPendingWrites = false
                        if (auth.currentUser?.uid == uid) {
                            handleFirestoreError(firestoreError ?: error, OperationType.LIST, path)
                        }
                        publishSyncStatus()
                        // Non-destructive: never wipe local drawings on listener error.
                    }
                    .collect { snap ->
                        iconsHasPendingWrites = snap.metadata.hasPendingWrites()
                        iconsFromCache = snap.metadata.isFromCache
                        val src = if (iconsFromCache) "cache" else "srv"
                        listenerStatusMap["customIcons"] = "OK($src,${snap.size()})"
                        val icons = snap.toObjects(
                            CustomSketchIcon::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ).sortedByDescending { it.createdAt?.seconds ?: 0L }
                        knownIconIds.clear()
                        icons.forEach { if (it.id.isNotBlank()) knownIconIds.add(it.id) }
                        applyCloudSnapshotToVault(
                            uid = uid,
                            hhId = hhId,
                            bundle = CloudSnapshotBundle(customIcons = icons),
                            isFromServer = !iconsFromCache && !iconsHasPendingWrites
                        )
                        if (!iconsHasPendingWrites && !iconsFromCache) {
                            markSyncedNow(uid)
                        }
                        publishSyncStatus()
                    }
            }
        } finally {
            emitterJob.cancel()
        }
    }

    override fun observeLiveSessions(userId: String): Flow<List<LiveRoutineSession>> =
        householdIdFlowFor(userId).flatMapLatest { hhId ->
            val uid = requireUserId(userId)
            val path = "households/$hhId/activeSessions"
            listenerStatusMap["activeSessions"] = "ATTACHING"
            db.collection("households").document(hhId).collection("activeSessions")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    val prevStatus = listenerStatusMap["activeSessions"]
                    val src = if (snap.metadata.isFromCache) "cache" else "srv"
                    val nextStatus = "OK($src,${snap.size()})"
                    listenerStatusMap["activeSessions"] = nextStatus
                    if (prevStatus != nextStatus) {
                        SyncDiagnosticsLogger.info(
                            category = SyncLogCategory.LIVE_TIMER,
                            action = "live_sessions_snapshot",
                            message = "ActiveSessions listener -> $nextStatus",
                            path = path
                        )
                    }
                    val sessions = snap.documents.mapNotNull { doc ->
                        FirestorePayloadCodec.decodeLiveSession(doc)
                    }
                    knownSessionIds.clear()
                    sessions.forEach { if (it.childId.isNotBlank()) knownSessionIds.add(it.childId) }
                    sessions
                }
                .catch { error ->
                    val firestoreError = extractFirestoreException(error)
                    if (firestoreError == null && error is CancellationException) throw error
                    listenerStatusMap["activeSessions"] = "ERR(${firestoreError?.code?.name ?: "UNKNOWN"})"
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(firestoreError ?: error, OperationType.LIST, path)
                    }
                    emit(emptyList())
                }
        }

    private fun householdIdFlowFor(userId: String): Flow<String> = flow {
        val uid = requireUserId(userId)
        if (activeHouseholdIdFlow.value == null) {
            ensureHouseholdReadyInternal(uid, auth.currentUser?.displayName, forceRefresh = false)
        }
        emitAll(
            combine(activeHouseholdIdFlow.filterNotNull(), listenerGeneration) { hhId, _ -> hhId }
        )
    }

    override fun restartSyncListeners() {
        val uid = runCatching { auth.currentUser?.uid }.getOrNull()
        persistentSyncError = null
        bootstrapVerifiedThisSession = false
        detachDeleteRegisterListener()
        runCatching { db.enableNetwork() }
        if (uid != null) {
            attachUserProfileListener(uid)
            activeHouseholdIdFlow.value?.let { hhId ->
                attachDeleteRegisterListenerIfNeeded(uid, hhId)
            }
        }
        val nextGen = listenerGeneration.value + 1
        listenerGeneration.value = nextGen
        SyncDiagnosticsLogger.info(
            category = SyncLogCategory.LISTENER,
            action = "restart_listeners",
            message = "Restarted Firestore listeners (gen=$nextGen, hh=${activeHouseholdIdFlow.value ?: "none"})"
        )
        publishSyncStatus(snackbarError = null)
    }

    override suspend fun runSyncDiagnostics(userId: String): SyncCheckReport = withContext(Dispatchers.IO) {
        SyncDiagnosticsProbe(db, auth, appContext).run(
            expectedUserId = userId,
            activeHouseholdId = activeHouseholdIdFlow.value,
            liveSyncEnabled = liveSyncEnabledFlow.value,
            listenerSummary = formatListenerSummary(),
            cachedPendingWrites = pendingWriteTasks.get().coerceAtLeast(0),
            lastSyncedAtMillis = lastSyncedAtMillis
        )
    }

    private fun formatListenerSummary(): String {
        if (listenerStatusMap.isEmpty()) return "none attached"
        return listenerStatusMap.entries
            .sortedBy { it.key }
            .joinToString(", ") { "${it.key}=${it.value}" }
    }

    override suspend fun syncNow(userId: String): Result<Unit> {
        val startedAt = System.currentTimeMillis()
        var path = "users/$userId"
        isManualSyncRunning = true
        persistentSyncError = null
        isDeviceOnline = queryDeviceOnline()
        publishSyncStatus(snackbarError = null)
        SyncDiagnosticsLogger.info(
            category = SyncLogCategory.SYNC,
            action = "sync_now_start",
            message = "Manual Sync Now requested (online=$isDeviceOnline, hh=${activeHouseholdIdFlow.value ?: "none"}, listeners=[${formatListenerSummary()}])"
        )

        return try {
            val uid = requireUserId(userId)
            if (!isDeviceOnline) {
                isManualSyncRunning = false
                publishSyncStatus()
                SyncDiagnosticsLogger.warn(
                    category = SyncLogCategory.SYNC,
                    action = "sync_now_offline",
                    message = "Device offline during Sync Now",
                    durationMs = System.currentTimeMillis() - startedAt
                )
                return Result.failure(
                    IllegalStateException("Device appears offline. Changes stay saved on this device until connected.")
                )
            }

            var flushedPending = false
            var childCount = 0
            var routineCount = 0
            var iconCount = 0
            var sessionCount = 0
            var deleteEntryCount = 0
            var healedCount = 0
            var resolvedHhId = ""

            withTimeout(SYNC_NOW_TIMEOUT_MS) {
                runCatching { db.enableNetwork().await() }
                ensureHouseholdReadyInternal(uid, auth.currentUser?.displayName, forceRefresh = true).getOrThrow()
                val hhId = activeHouseholdIdFlow.value
                    ?: throw IllegalStateException("Household not ready yet.")
                resolvedHhId = hhId
                path = "households/$hhId/routines"
                attachDeleteRegisterListenerIfNeeded(uid, hhId)

                // Flush pending writes with a bounded wait so a stale write never deadlocks Sync Now
                flushedPending = withTimeoutOrNull(PENDING_WRITES_FLUSH_TIMEOUT_MS) {
                    db.waitForPendingWrites().await()
                    true
                } ?: false
                if (!flushedPending) {
                    SyncDiagnosticsLogger.warn(
                        category = SyncLogCategory.SYNC,
                        action = "pending_writes_timeout",
                        message = "waitForPendingWrites did not finish within ${PENDING_WRITES_FLUSH_TIMEOUT_MS}ms; continuing with server fetch",
                        path = path
                    )
                }

                // Force authoritative server reads: fetch Cloud Delete Register FIRST before reconciling collections
                val hhRef = db.collection("households").document(hhId)
                val serverHh = hhRef.get(Source.SERVER).await()
                val householdObj = if (serverHh.exists()) {
                    serverHh.toObject(
                        Household::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                } else null
                if (householdObj != null) {
                    latestHousehold.value = householdObj
                }
                val members = householdObj?.memberUids?.takeIf { uid in it } ?: listOf(uid)

                val serverDeleteSnap = hhRef.collection("deleteRegister")
                    .whereArrayContains("memberUids", uid)
                    .get(Source.SERVER)
                    .await()
                val serverChildren = hhRef.collection("children")
                    .whereArrayContains("memberUids", uid)
                    .get(Source.SERVER)
                    .await()
                val serverRoutines = hhRef.collection("routines")
                    .whereArrayContains("memberUids", uid)
                    .get(Source.SERVER)
                    .await()
                val serverIcons = hhRef.collection("customIcons")
                    .whereArrayContains("memberUids", uid)
                    .get(Source.SERVER)
                    .await()
                val serverSessions = hhRef.collection("activeSessions")
                    .whereArrayContains("memberUids", uid)
                    .get(Source.SERVER)
                    .await()

                val serverDeleteList = serverDeleteSnap.toObjects(
                    CloudDeleteEntry::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                val serverChildrenList = serverChildren.toObjects(
                    ChildProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                val serverRoutinesList = serverRoutines.toObjects(
                    Routine::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                val serverIconsList = serverIcons.toObjects(
                    CustomSketchIcon::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )

                knownIconIds.clear()
                serverIconsList.forEach { if (it.id.isNotBlank()) knownIconIds.add(it.id) }

                val reconcileResult = reconcileMutex.withLock {
                    val currentVault = ensureVaultLoaded(uid)
                    val res = reconciler.reconcileWithServer(
                        uid = uid,
                        householdId = hhId,
                        members = members,
                        currentVault = currentVault,
                        serverChildren = serverChildrenList,
                        serverRoutines = serverRoutinesList,
                        serverIcons = serverIconsList,
                        serverDeleteRegister = serverDeleteList,
                        knownIconIds = knownIconIds,
                        knownDeleteRegisterIds = knownDeleteRegisterIds
                    )
                    vaultMutex.withLock {
                        vaultStateFlow.value = res.updatedVault
                        vaultStorage?.save(res.updatedVault)
                    }
                    res
                }

                hasServerDeleteRegisterSnapshot = true
                routinesSnapshotReadyFlow.value = true
                protectedLocalItemCount = reconcileResult.protectedMissingCount
                if (reconcileResult.protectedMissingCount == 0) {
                    protectedChildIds.clear()
                    protectedRoutineIds.clear()
                    protectedIconIds.clear()
                }
                hasPendingProgressPush = false

                childCount = reconcileResult.updatedVault.children.size
                routineCount = reconcileResult.updatedVault.routines.size
                iconCount = reconcileResult.updatedVault.customIcons.size
                sessionCount = serverSessions.size()
                deleteEntryCount = serverDeleteList.size
                healedCount = reconcileResult.healedItemCount

                childrenHasPendingWrites = serverChildren.metadata.hasPendingWrites()
                childrenFromCache = serverChildren.metadata.isFromCache
                routinesHasPendingWrites = serverRoutines.metadata.hasPendingWrites()
                routinesFromCache = serverRoutines.metadata.isFromCache
                iconsHasPendingWrites = serverIcons.metadata.hasPendingWrites()
                iconsFromCache = serverIcons.metadata.isFromCache
            }

            // Self-heal any listener that previously terminated on error
            if (listenerStatusMap.values.any { it.startsWith("ERR") }) {
                detachDeleteRegisterListener()
                activeHouseholdIdFlow.value?.let { attachDeleteRegisterListenerIfNeeded(uid, it) }
                val nextGen = listenerGeneration.value + 1
                listenerGeneration.value = nextGen
                SyncDiagnosticsLogger.info(
                    category = SyncLogCategory.LISTENER,
                    action = "sync_now_healed_listeners",
                    message = "Re-attached errored snapshot listeners (gen=$nextGen)"
                )
            }

            pendingWriteTasks.set(0)
            hasReceivedAnySnapshot = true
            persistentSyncError = null
            markSyncedNow(uid)
            isManualSyncRunning = false
            publishSyncStatus(snackbarError = null)
            SyncDiagnosticsLogger.info(
                category = SyncLogCategory.SYNC,
                action = "sync_now_success",
                message = "Sync Now succeeded (hh=$resolvedHhId, flushed=$flushedPending, children=$childCount, routines=$routineCount, icons=$iconCount, deletes=$deleteEntryCount, healed=$healedCount, liveSessions=$sessionCount)",
                path = "households/$resolvedHhId",
                durationMs = System.currentTimeMillis() - startedAt
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            isManualSyncRunning = false
            publishSyncStatus()
            if (e is TimeoutCancellationException) {
                SyncDiagnosticsLogger.error(
                    category = SyncLogCategory.SYNC,
                    action = "sync_now_timeout",
                    message = "Sync Now timed out after ${SYNC_NOW_TIMEOUT_MS}ms",
                    path = path,
                    errorCode = "TIMEOUT",
                    durationMs = System.currentTimeMillis() - startedAt
                )
                Result.failure(
                    IllegalStateException("Cloud sync timed out — check your internet connection and try again.", e)
                )
            } else {
                throw e
            }
        } catch (e: Exception) {
            isManualSyncRunning = false
            handleFirestoreError(e, OperationType.GET, path)
            val code = extractFirestoreCode(e)
            SyncDiagnosticsLogger.error(
                category = SyncLogCategory.SYNC,
                action = "sync_now_failed",
                message = e.message ?: "Sync Now failed",
                path = path,
                errorCode = code?.name ?: e::class.java.simpleName,
                durationMs = System.currentTimeMillis() - startedAt
            )
            if (isTransientCode(code)) {
                isDeviceOnline = queryDeviceOnline()
                publishSyncStatus()
                Result.failure(
                    IllegalStateException("Could not reach Cloud Firestore right now. Will keep retrying automatically.", e)
                )
            } else {
                val friendly = buildFriendlySyncError(code)
                persistentSyncError = friendly
                publishSyncStatus()
                Result.failure(IllegalStateException(friendly, e))
            }
        }
    }

    override suspend fun setLiveSyncEnabled(userId: String, enabled: Boolean): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId(userId)
            liveSyncEnabledFlow.value = enabled
            val (hhId, _) = requireHouseholdContext(uid)
            val batch = db.batch()
            batch.update(
                db.collection("users").document(uid),
                mapOf(
                    "liveSyncEnabled" to enabled,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.update(
                db.collection("households").document(hhId),
                mapOf(
                    "proLiveSyncEnabled" to enabled,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            trackBackgroundSync(uid, batch.commit(), OperationType.UPDATE, path)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    override suspend fun updateHouseholdName(userId: String, name: String): Result<Unit> {
        var path = "households"
        return try {
            val uid = requireUserId(userId)
            val cleanName = FirestorePayloadCodec.sanitizeHouseholdName(name)
            val (hhId, _) = requireHouseholdContext(uid)
            val hhRef = db.collection("households").document(hhId)
            path = hhRef.path

            val batch = db.batch()
            batch.update(
                hhRef,
                mapOf(
                    "name" to cleanName,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val joinCode = latestHousehold.value?.joinCode.orEmpty()
            if (FirestorePayloadCodec.isValidJoinCode(joinCode)) {
                batch.update(
                    db.collection("householdInvites").document(joinCode),
                    mapOf(
                        "householdName" to cleanName,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            trackBackgroundSync(uid, batch.commit(), OperationType.UPDATE, path)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    override suspend fun regenerateJoinCode(userId: String): Result<String> {
        return try {
            val uid = requireUserId(userId)
            val (hhId, _) = requireHouseholdContext(uid)
            val hh = latestHousehold.value?.takeIf { it.id == hhId }
                ?: db.collection("households").document(hhId).get().await()
                    .toObject(Household::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: throw IllegalStateException("Household not found.")
            val newCode = coordinator.regenerateJoinCode(uid, hh)
            markSyncedNow(uid)
            publishSyncStatus()
            Result.success(newCode)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "householdInvites")
            Result.failure(e)
        }
    }

    override suspend fun joinHouseholdByCode(
        userId: String,
        joinCode: String,
        displayName: String?
    ): Result<Household> {
        return try {
            val uid = requireUserId(userId)
            val joined = coordinator.joinHouseholdByCode(
                uid = uid,
                rawCode = joinCode,
                displayName = displayName ?: auth.currentUser?.displayName
            )
            knownIconIds.clear()
            knownSessionIds.clear()
            knownDeleteRegisterIds.clear()
            detachDeleteRegisterListener()
            latestHousehold.value = joined
            activeHouseholdIdFlow.value = joined.id
            bootstrapVerifiedThisSession = true
            markSyncedNow(uid)
            publishSyncStatus()
            SyncDiagnosticsLogger.info(
                category = SyncLogCategory.BOOTSTRAP,
                action = "join_household_done",
                message = "Switched active household to ${joined.id} (${joined.memberUids.size} members)",
                path = "households/${joined.id}"
            )
            Result.success(joined)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "householdInvites")
            Result.failure(e)
        }
    }

    override suspend fun leaveHousehold(userId: String, displayName: String?): Result<Unit> {
        return try {
            val uid = requireUserId(userId)
            val (hhId, _) = requireHouseholdContext(uid)
            val current = latestHousehold.value?.takeIf { it.id == hhId }
                ?: db.collection("households").document(hhId).get().await()
                    .toObject(Household::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: throw IllegalStateException("Household not found.")
            val newHhId = coordinator.leaveHouseholdAndCreatePersonal(
                uid = uid,
                currentHousehold = current,
                displayName = displayName ?: auth.currentUser?.displayName
            )
            knownIconIds.clear()
            knownSessionIds.clear()
            knownDeleteRegisterIds.clear()
            detachDeleteRegisterListener()
            activeHouseholdIdFlow.value = newHhId
            bootstrapVerifiedThisSession = true
            markSyncedNow(uid)
            publishSyncStatus()
            SyncDiagnosticsLogger.info(
                category = SyncLogCategory.BOOTSTRAP,
                action = "leave_household_done",
                message = "Left household $hhId and switched to personal household $newHhId",
                path = "households/$newHhId"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "households")
            Result.failure(e)
        }
    }

    private fun writeExplicitDeleteRegisterToBatch(
        batch: com.google.firebase.firestore.WriteBatch,
        hhRef: com.google.firebase.firestore.DocumentReference,
        hhId: String,
        members: List<String>,
        uid: String,
        entityType: String,
        entityId: String,
        deletedAtEpochMillis: Long
    ): String {
        val entryId = CloudDeleteEntry.entryId(entityType, entityId)
        val regRef = hhRef.collection("deleteRegister").document(entryId)
        if (entryId in knownDeleteRegisterIds) {
            batch.update(
                regRef,
                FirestorePayloadCodec.buildDeleteRegisterUpdatePayload(
                    deletedByUid = uid,
                    deletedAtEpochMillis = deletedAtEpochMillis
                )
            )
        } else {
            batch.set(
                regRef,
                FirestorePayloadCodec.buildDeleteRegisterCreatePayload(
                    householdId = hhId,
                    memberUids = members,
                    entityType = entityType,
                    entityId = entityId,
                    deletedByUid = uid,
                    deletedAtEpochMillis = deletedAtEpochMillis
                )
            )
        }
        return entryId
    }

    override suspend fun createChild(userId: String, child: ChildProfile): Result<String> {
        var path = "households/children"
        return try {
            val uid = requireUserId(userId)
            val (hhId, members) = requireHouseholdContext(uid)
            val cleanName = child.name.trim().take(30)
            require(cleanName.isNotEmpty()) { "Child name cannot be blank" }

            val childId = "child_${UUID.randomUUID().toString().replace("-", "").take(12)}"
            val hhRef = db.collection("households").document(hhId)
            val childRef = hhRef.collection("children").document(childId)
            path = childRef.path

            val createdChild = child.copy(
                id = childId,
                householdId = hhId,
                memberUids = members,
                name = cleanName
            )
            mutateVault(uid) { vault ->
                val nextChildren = (vault.children.filterNot { it.id == childId } + createdChild)
                    .sortedWith(compareBy<ChildProfile> { it.sortOrder }.thenBy { it.name.lowercase() })
                vault.copy(
                    householdId = hhId,
                    children = nextChildren,
                    tombstones = vault.tombstones - CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_CHILD, childId),
                    pendingChildUpserts = vault.pendingChildUpserts + childId
                )
            }

            val batch = db.batch()
            batch.set(
                childRef,
                FirestorePayloadCodec.buildChildCreatePayload(
                    householdId = hhId,
                    memberUids = members,
                    child = createdChild
                )
            )
            batch.update(
                hhRef,
                mapOf(
                    "childIds" to FieldValue.arrayUnion(childId),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            trackBackgroundSync(
                uid = uid,
                task = batch.commit(),
                operationType = OperationType.CREATE,
                path = path,
                onSuccess = {
                    mutateVault(uid) { v -> v.copy(pendingChildUpserts = v.pendingChildUpserts - childId) }
                }
            )
            Result.success(childId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    override suspend fun updateChild(userId: String, child: ChildProfile): Result<Unit> {
        var path = "households/children/${child.id}"
        return try {
            val uid = requireUserId(userId)
            require(child.id.isNotBlank()) { "Child ID is required" }
            val (hhId, _) = requireHouseholdContext(uid)
            val childRef = db.collection("households").document(hhId)
                .collection("children").document(child.id)
            path = childRef.path

            mutateVault(uid) { vault ->
                val existing = vault.children.firstOrNull { it.id == child.id }
                val updated = if (existing != null) {
                    val (mono, _) = NonDestructiveSyncMerger.mergeChildProgressMonotonically(
                        local = child,
                        cloud = existing,
                        useLocalMetadata = true
                    )
                    mono
                } else {
                    child.copy(householdId = hhId)
                }
                val nextChildren = (vault.children.filterNot { it.id == child.id } + updated)
                    .sortedWith(compareBy<ChildProfile> { it.sortOrder }.thenBy { it.name.lowercase() })
                vault.copy(
                    householdId = hhId,
                    children = nextChildren,
                    pendingChildUpserts = vault.pendingChildUpserts + child.id
                )
            }

            trackBackgroundSync(
                uid = uid,
                task = childRef.update(FirestorePayloadCodec.buildChildUpdatePayload(child)),
                operationType = OperationType.UPDATE,
                path = path,
                onSuccess = {
                    mutateVault(uid) { v -> v.copy(pendingChildUpserts = v.pendingChildUpserts - child.id) }
                }
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    override suspend fun deleteChild(userId: String, childId: String): Result<Unit> {
        var path = "households/children/$childId"
        return try {
            val uid = requireUserId(userId)
            require(childId.isNotBlank()) { "Child ID is required" }
            val (hhId, members) = requireHouseholdContext(uid)
            val hhRef = db.collection("households").document(hhId)
            val childRef = hhRef.collection("children").document(childId)
            path = childRef.path

            val deletedAt = System.currentTimeMillis()
            val entryId = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_CHILD, childId)
            val tombstone = LocalTombstone(
                entityType = CloudDeleteEntry.TYPE_CHILD,
                entityId = childId,
                deletedAtEpochMillis = deletedAt,
                deletedByUid = uid,
                pendingCloudSync = true
            )
            mutateVault(uid) { vault ->
                vault.copy(
                    householdId = hhId,
                    children = vault.children.filterNot { it.id == childId },
                    tombstones = vault.tombstones + (entryId to tombstone),
                    pendingChildUpserts = vault.pendingChildUpserts - childId
                )
            }
            protectedChildIds.remove(childId)
            protectedLocalItemCount = protectedChildIds.size + protectedRoutineIds.size + protectedIconIds.size

            val batch = db.batch()
            writeExplicitDeleteRegisterToBatch(
                batch = batch,
                hhRef = hhRef,
                hhId = hhId,
                members = members,
                uid = uid,
                entityType = CloudDeleteEntry.TYPE_CHILD,
                entityId = childId,
                deletedAtEpochMillis = deletedAt
            )
            batch.delete(childRef)
            batch.update(
                hhRef,
                mapOf(
                    "childIds" to FieldValue.arrayRemove(childId),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            trackBackgroundSync(
                uid = uid,
                task = batch.commit(),
                operationType = OperationType.DELETE,
                path = path,
                onSuccess = {
                    knownDeleteRegisterIds.add(entryId)
                    mutateVault(uid) { v ->
                        val cur = v.tombstones[entryId]
                        if (cur != null) {
                            v.copy(tombstones = v.tombstones + (entryId to cur.copy(pendingCloudSync = false)))
                        } else v
                    }
                }
            )
            if (childId in knownSessionIds) {
                runCatching { clearLiveSession(uid, childId) }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    override suspend fun seedSampleRoutinesIfEmpty(userId: String): Result<Unit> {
        var path = "households/routines"
        return try {
            val uid = requireUserId(userId)
            val currentVault = ensureVaultLoaded(uid)
            if (currentVault.routines.isNotEmpty() ||
                currentVault.tombstones.values.any { it.entityType == CloudDeleteEntry.TYPE_ROUTINE }
            ) {
                return Result.success(Unit)
            }
            val (hhId, _) = requireHouseholdContext(uid)
            val routinesRef = db.collection("households").document(hhId).collection("routines")
            path = routinesRef.path

            // Check server first when online so a second device doesn't seed duplicate samples
            val existing = runCatching {
                withTimeout(4_000L) {
                    routinesRef.whereArrayContains("memberUids", uid).get(Source.SERVER).await()
                }
            }.getOrElse {
                routinesRef.whereArrayContains("memberUids", uid).get().await()
            }
            if (!existing.isEmpty) {
                return Result.success(Unit)
            }
            val samples = listOf(
                DefaultRoutines.morningPreschool(uid),
                DefaultRoutines.bedtimeRoutine(uid)
            )
            for (sample in samples) {
                createRoutine(uid, sample).getOrThrow()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    override suspend fun createRoutine(userId: String, routine: Routine): Result<String> {
        var docPath = "households/routines"
        return try {
            val uid = requireUserId(userId)
            val (hhId, members) = requireHouseholdContext(uid)
            val validatedTitle = routine.title.trim().take(60)
            require(validatedTitle.isNotEmpty()) { "Routine title cannot be blank" }
            require(routine.segments.isNotEmpty()) { "Routine must have at least 1 step" }

            val docId = "routine_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val hhRef = db.collection("households").document(hhId)
            val docRef = hhRef.collection("routines").document(docId)
            docPath = docRef.path

            val createdRoutine = routine.copy(
                id = docId,
                householdId = hhId,
                memberUids = members,
                userId = uid,
                title = validatedTitle,
                onTimeCompletions = 0,
                totalCompletions = 0,
                lastCompletedOnTime = false,
                childOnTimeCounts = emptyMap(),
                childTotalCounts = emptyMap()
            )
            mutateVault(uid) { vault ->
                val nextRoutines = (vault.routines.filterNot { it.id == docId } + createdRoutine)
                    .sortedWith(compareBy<Routine> { it.sortOrder }.thenBy { it.title.lowercase() })
                vault.copy(
                    householdId = hhId,
                    routines = nextRoutines,
                    tombstones = vault.tombstones - CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ROUTINE, docId),
                    pendingRoutineUpserts = vault.pendingRoutineUpserts + docId
                )
            }

            val payload = FirestorePayloadCodec.buildRoutineCreatePayload(
                householdId = hhId,
                memberUids = members,
                uid = uid,
                routine = createdRoutine,
                preserveCompletions = false
            )
            val batch = db.batch()
            batch.set(docRef, payload)
            batch.update(
                hhRef,
                mapOf(
                    "routineIds" to FieldValue.arrayUnion(docId),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            trackBackgroundSync(
                uid = uid,
                task = batch.commit(),
                operationType = OperationType.CREATE,
                path = docPath,
                onSuccess = {
                    mutateVault(uid) { v -> v.copy(pendingRoutineUpserts = v.pendingRoutineUpserts - docId) }
                }
            )
            Result.success(docId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun updateRoutine(userId: String, routine: Routine): Result<Unit> {
        var docPath = "households/routines/${routine.id}"
        return try {
            val uid = requireUserId(userId)
            require(routine.id.isNotBlank()) { "Routine ID is required for update" }
            val (hhId, _) = requireHouseholdContext(uid)
            val docRef = db.collection("households").document(hhId)
                .collection("routines").document(routine.id)
            docPath = docRef.path

            mutateVault(uid) { vault ->
                val existing = vault.routines.firstOrNull { it.id == routine.id }
                val updated = if (existing != null) {
                    val (mono, _) = NonDestructiveSyncMerger.mergeRoutineProgressMonotonically(
                        local = routine,
                        cloud = existing,
                        useLocalMetadata = true
                    )
                    mono
                } else {
                    routine.copy(householdId = hhId)
                }
                val nextRoutines = (vault.routines.filterNot { it.id == routine.id } + updated)
                    .sortedWith(compareBy<Routine> { it.sortOrder }.thenBy { it.title.lowercase() })
                vault.copy(
                    householdId = hhId,
                    routines = nextRoutines,
                    pendingRoutineUpserts = vault.pendingRoutineUpserts + routine.id
                )
            }

            val updates = FirestorePayloadCodec.buildRoutineUpdatePayload(routine)
            trackBackgroundSync(
                uid = uid,
                task = docRef.update(updates),
                operationType = OperationType.UPDATE,
                path = docPath,
                onSuccess = {
                    mutateVault(uid) { v -> v.copy(pendingRoutineUpserts = v.pendingRoutineUpserts - routine.id) }
                }
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun updateRoutineOrder(
        userId: String,
        orderedRoutines: List<Routine>
    ): Result<Unit> {
        var path = "households/routines"
        return try {
            val uid = requireUserId(userId)
            val (hhId, _) = requireHouseholdContext(uid)
            val routinesRef = db.collection("households").document(hhId).collection("routines")
            path = routinesRef.path

            val batch = db.batch()
            val changedOrders = linkedMapOf<String, Int>()
            orderedRoutines.forEachIndexed { index, routine ->
                val targetOrder = index.coerceIn(0, 1000)
                if (routine.id.isNotBlank() && routine.sortOrder != targetOrder) {
                    batch.update(
                        routinesRef.document(routine.id),
                        mapOf(
                            "sortOrder" to targetOrder,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    changedOrders[routine.id] = targetOrder
                }
            }
            if (changedOrders.isNotEmpty()) {
                mutateVault(uid) { vault ->
                    val updatedList = vault.routines.map { r ->
                        val nextOrder = changedOrders[r.id]
                        if (nextOrder != null) r.copy(sortOrder = nextOrder) else r
                    }.sortedWith(compareBy<Routine> { it.sortOrder }.thenBy { it.title.lowercase() })
                    vault.copy(
                        householdId = hhId,
                        routines = updatedList,
                        pendingRoutineUpserts = vault.pendingRoutineUpserts + changedOrders.keys
                    )
                }
                trackBackgroundSync(
                    uid = uid,
                    task = batch.commit(),
                    operationType = OperationType.UPDATE,
                    path = path,
                    onSuccess = {
                        mutateVault(uid) { v -> v.copy(pendingRoutineUpserts = v.pendingRoutineUpserts - changedOrders.keys) }
                    }
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    override suspend fun recordRoutineCompletion(
        userId: String,
        routineId: String,
        finishedOnTime: Boolean,
        childId: String?
    ): Result<Unit> {
        var docPath = "households/routines/$routineId"
        return try {
            val uid = requireUserId(userId)
            val (hhId, _) = requireHouseholdContext(uid)
            val hhRef = db.collection("households").document(hhId)
            val batch = db.batch()
            var hasWrites = false

            val safeChildId = childId?.trim()?.takeIf { it.matches(Regex("^[a-zA-Z0-9_\\-]{1,128}$")) }

            // Monotonically persist completion in CloudLocalVault immediately so progress is never lost
            if (routineId.isNotBlank() || safeChildId != null) {
                mutateVault(uid) { vault ->
                    val nextRoutines = if (routineId.isNotBlank()) {
                        vault.routines.map { r ->
                            if (r.id != routineId) r else {
                                val nextTotal = (r.totalCompletions + 1).coerceAtMost(100000)
                                val nextOnTime = if (finishedOnTime) {
                                    (r.onTimeCompletions + 1).coerceAtMost(nextTotal)
                                } else {
                                    r.onTimeCompletions.coerceAtMost(nextTotal)
                                }
                                val nextChildTotal = r.childTotalCounts.toMutableMap()
                                val nextChildOnTime = r.childOnTimeCounts.toMutableMap()
                                if (safeChildId != null) {
                                    val cTot = ((nextChildTotal[safeChildId] ?: 0) + 1).coerceAtMost(100000)
                                    nextChildTotal[safeChildId] = cTot
                                    if (finishedOnTime) {
                                        val cOn = ((nextChildOnTime[safeChildId] ?: 0) + 1).coerceAtMost(cTot)
                                        nextChildOnTime[safeChildId] = cOn
                                    }
                                }
                                r.copy(
                                    totalCompletions = nextTotal,
                                    onTimeCompletions = nextOnTime,
                                    lastCompletedOnTime = finishedOnTime,
                                    childTotalCounts = nextChildTotal,
                                    childOnTimeCounts = nextChildOnTime
                                )
                            }
                        }
                    } else vault.routines

                    val nextChildren = if (safeChildId != null) {
                        vault.children.map { c ->
                            if (c.id != safeChildId) c else {
                                val nextTotal = (c.totalCompletions + 1).coerceAtMost(100000)
                                val nextOnTime = if (finishedOnTime) {
                                    (c.onTimeCompletions + 1).coerceAtMost(nextTotal)
                                } else {
                                    c.onTimeCompletions.coerceAtMost(nextTotal)
                                }
                                c.copy(totalCompletions = nextTotal, onTimeCompletions = nextOnTime)
                            }
                        }
                    } else vault.children

                    vault.copy(householdId = hhId, routines = nextRoutines, children = nextChildren)
                }
            }

            if (routineId.isNotBlank()) {
                val routineRef = hhRef.collection("routines").document(routineId)
                docPath = routineRef.path
                val routineUpdates = mutableMapOf<String, Any>(
                    "totalCompletions" to FieldValue.increment(1L),
                    "lastCompletedOnTime" to finishedOnTime,
                    "lastCompletedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (finishedOnTime) {
                    routineUpdates["onTimeCompletions"] = FieldValue.increment(1L)
                }
                if (safeChildId != null) {
                    routineUpdates["childTotalCounts.$safeChildId"] = FieldValue.increment(1L)
                    if (finishedOnTime) {
                        routineUpdates["childOnTimeCounts.$safeChildId"] = FieldValue.increment(1L)
                    }
                }
                batch.update(routineRef, routineUpdates)
                hasWrites = true
            }

            if (safeChildId != null) {
                val childRef = hhRef.collection("children").document(safeChildId)
                val childUpdates = mutableMapOf<String, Any>(
                    "totalCompletions" to FieldValue.increment(1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (finishedOnTime) {
                    childUpdates["onTimeCompletions"] = FieldValue.increment(1L)
                }
                batch.update(childRef, childUpdates)
                hasWrites = true
            }

            if (hasWrites) {
                trackBackgroundSync(uid, batch.commit(), OperationType.UPDATE, docPath)
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun deleteRoutine(userId: String, routineId: String): Result<Unit> {
        var docPath = "households/routines/$routineId"
        return try {
            val uid = requireUserId(userId)
            require(routineId.isNotBlank()) { "Routine ID is required for delete" }
            val (hhId, members) = requireHouseholdContext(uid)
            val hhRef = db.collection("households").document(hhId)
            val docRef = hhRef.collection("routines").document(routineId)
            docPath = docRef.path

            val deletedAt = System.currentTimeMillis()
            val entryId = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ROUTINE, routineId)
            val tombstone = LocalTombstone(
                entityType = CloudDeleteEntry.TYPE_ROUTINE,
                entityId = routineId,
                deletedAtEpochMillis = deletedAt,
                deletedByUid = uid,
                pendingCloudSync = true
            )
            mutateVault(uid) { vault ->
                vault.copy(
                    householdId = hhId,
                    routines = vault.routines.filterNot { it.id == routineId },
                    tombstones = vault.tombstones + (entryId to tombstone),
                    pendingRoutineUpserts = vault.pendingRoutineUpserts - routineId
                )
            }
            protectedRoutineIds.remove(routineId)
            protectedLocalItemCount = protectedChildIds.size + protectedRoutineIds.size + protectedIconIds.size

            val batch = db.batch()
            writeExplicitDeleteRegisterToBatch(
                batch = batch,
                hhRef = hhRef,
                hhId = hhId,
                members = members,
                uid = uid,
                entityType = CloudDeleteEntry.TYPE_ROUTINE,
                entityId = routineId,
                deletedAtEpochMillis = deletedAt
            )
            batch.delete(docRef)
            batch.update(
                hhRef,
                mapOf(
                    "routineIds" to FieldValue.arrayRemove(routineId),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            trackBackgroundSync(
                uid = uid,
                task = batch.commit(),
                operationType = OperationType.DELETE,
                path = docPath,
                onSuccess = {
                    knownDeleteRegisterIds.add(entryId)
                    mutateVault(uid) { v ->
                        val cur = v.tombstones[entryId]
                        if (cur != null) {
                            v.copy(tombstones = v.tombstones + (entryId to cur.copy(pendingCloudSync = false)))
                        } else v
                    }
                }
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun publishLiveSession(
        userId: String,
        session: LiveRoutineSession
    ): Result<Unit> {
        val startedAt = System.currentTimeMillis()
        var docPath = "households/activeSessions/${session.childId}"
        return try {
            val uid = requireUserId(userId)
            if (!liveSyncEnabledFlow.value) return Result.success(Unit)
            val safeChildId = session.childId.trim()
            require(safeChildId.matches(Regex("^[a-zA-Z0-9_\\-]{1,128}$"))) {
                "Invalid childId for live session"
            }
            val (hhId, members) = requireHouseholdContext(uid)
            val docRef = db.collection("households").document(hhId)
                .collection("activeSessions").document(safeChildId)
            docPath = docRef.path

            val updatePayload = FirestorePayloadCodec.buildLiveSessionMap(
                householdId = hhId,
                memberUids = members,
                session = session,
                includeCreateImmutableFields = false
            )
            val createPayload = FirestorePayloadCodec.buildLiveSessionMap(
                householdId = hhId,
                memberUids = members,
                session = session,
                includeCreateImmutableFields = true
            )

            // Prefer update when doc is known to exist; recover cleanly from NOT_FOUND,
            // stale memberUids, stale revision, or finished-session clock skew on PERMISSION_DENIED.
            val primaryError: Exception? = try {
                if (safeChildId in knownSessionIds) {
                    docRef.update(updatePayload).await()
                } else {
                    docRef.set(createPayload).await()
                    knownSessionIds.add(safeChildId)
                }
                null
            } catch (err: Exception) {
                if (err is CancellationException) throw err
                err
            }

            if (primaryError != null) {
                val errCode = extractFirestoreCode(primaryError)
                if (errCode == FirebaseFirestoreException.Code.NOT_FOUND) {
                    docRef.set(createPayload).await()
                    knownSessionIds.add(safeChildId)
                } else if (errCode == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                    recoverAndPublishLiveSession(
                        uid = uid,
                        hhId = hhId,
                        fallbackMembers = members,
                        docRef = docRef,
                        safeChildId = safeChildId,
                        session = session,
                        createPayload = createPayload
                    )
                } else {
                    throw primaryError
                }
            }

            SyncDiagnosticsLogger.info(
                category = SyncLogCategory.LIVE_TIMER,
                action = "publish_live_session",
                message = "Published live timer (child=$safeChildId, status=${session.status}, seg=${session.currentSegmentIndex}, rev=${session.revision})",
                path = docPath,
                durationMs = System.currentTimeMillis() - startedAt
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    private suspend fun recoverAndPublishLiveSession(
        uid: String,
        hhId: String,
        fallbackMembers: List<String>,
        docRef: com.google.firebase.firestore.DocumentReference,
        safeChildId: String,
        session: LiveRoutineSession,
        createPayload: Map<String, Any?>
    ) {
        // Step 1: Read authoritative server state. If reading fails with PERMISSION_DENIED,
        // our UID may be missing from existing().memberUids after a household join — sync memberUids first (Action 2).
        var serverSnap: DocumentSnapshot? = try {
            docRef.get(Source.SERVER).await()
        } catch (readErr: Exception) {
            if (readErr is CancellationException) throw readErr
            if (extractFirestoreCode(readErr) == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                val hhSnap = db.collection("households").document(hhId).get(Source.SERVER).await()
                val authoritativeMembers = (hhSnap.get("memberUids") as? List<*>)
                    ?.filterIsInstance<String>()
                    ?.takeIf { uid in it }
                    ?: fallbackMembers
                docRef.update(
                    mapOf(
                        "memberUids" to authoritativeMembers,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                SyncDiagnosticsLogger.info(
                    category = SyncLogCategory.LIVE_TIMER,
                    action = "live_session_members_repaired",
                    message = "Repaired activeSessions memberUids (${authoritativeMembers.size} members) before retry",
                    path = docRef.path
                )
                docRef.get(Source.SERVER).await()
            } else {
                throw readErr
            }
        }

        if (serverSnap == null || !serverSnap.exists()) {
            docRef.set(createPayload).await()
            knownSessionIds.add(safeChildId)
            return
        }

        val serverMembers = (serverSnap.get("memberUids") as? List<*>)
            ?.filterIsInstance<String>()
            .orEmpty()
        if (uid !in serverMembers) {
            val hhSnap = db.collection("households").document(hhId).get(Source.SERVER).await()
            val authoritativeMembers = (hhSnap.get("memberUids") as? List<*>)
                ?.filterIsInstance<String>()
                ?.takeIf { uid in it }
                ?: fallbackMembers
            docRef.update(
                mapOf(
                    "memberUids" to authoritativeMembers,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            serverSnap = docRef.get(Source.SERVER).await()
        }

        val serverRev = serverSnap?.getLong("revision") ?: 0L
        val serverStatus = serverSnap?.getString("status").orEmpty()
        val serverStart = serverSnap?.getLong("routineStartEpochMillis") ?: 0L

        val safeRev = maxOf(session.revision, serverRev + 1L)
        val safeStartEpoch = if (
            serverStatus == LiveRoutineSession.STATUS_FINISHED &&
            session.status == LiveRoutineSession.STATUS_RUNNING &&
            session.routineStartEpochMillis <= serverStart
        ) {
            serverStart + 1L
        } else {
            session.routineStartEpochMillis
        }

        val adjustedSession = session.copy(
            revision = safeRev,
            routineStartEpochMillis = safeStartEpoch
        )
        val retryPayload = FirestorePayloadCodec.buildLiveSessionMap(
            householdId = hhId,
            memberUids = serverMembers.ifEmpty { fallbackMembers },
            session = adjustedSession,
            includeCreateImmutableFields = false
        )
        docRef.update(retryPayload).await()
        knownSessionIds.add(safeChildId)
        SyncDiagnosticsLogger.warn(
            category = SyncLogCategory.LIVE_TIMER,
            action = "live_session_conflict_recovered",
            message = "Recovered live session conflict (serverRev=$serverRev->$safeRev, serverStatus=$serverStatus, startAdjusted=${safeStartEpoch != session.routineStartEpochMillis})",
            path = docRef.path
        )
    }

    override suspend fun clearLiveSession(userId: String, childId: String): Result<Unit> {
        var docPath = "households/activeSessions/$childId"
        return try {
            val uid = requireUserId(userId)
            if (childId.isBlank()) return Result.success(Unit)
            val (hhId, _) = requireHouseholdContext(uid)
            val docRef = db.collection("households").document(hhId)
                .collection("activeSessions").document(childId)
            docPath = docRef.path
            knownSessionIds.remove(childId)
            val deleteResult = runCatching { docRef.delete().await() }
            if (deleteResult.isFailure) {
                SyncDiagnosticsLogger.warn(
                    category = SyncLogCategory.LIVE_TIMER,
                    action = "clear_live_session_warn",
                    message = deleteResult.exceptionOrNull()?.message ?: "Delete live session failed",
                    path = docPath,
                    errorCode = deleteResult.exceptionOrNull()?.let { extractFirestoreCode(it)?.name }
                )
            } else {
                SyncDiagnosticsLogger.info(
                    category = SyncLogCategory.LIVE_TIMER,
                    action = "clear_live_session",
                    message = "Cleared live session for child=$childId",
                    path = docPath
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun saveCustomIcon(
        userId: String,
        icon: CustomSketchIcon
    ): Result<CustomSketchIcon> {
        var docPath = "households/customIcons"
        return try {
            val uid = requireUserId(userId)
            val (hhId, members) = requireHouseholdContext(uid)
            val validatedLabel = icon.label.trim().take(30).ifBlank { "My Drawing" }
            val validatedStrokes = icon.strokesData.trim().take(SketchStrokeCodec.MAX_ENCODED_LENGTH)
            require(validatedStrokes.isNotEmpty()) { "Drawing cannot be empty." }

            val docId = if (icon.id.matches(Regex("^[a-zA-Z0-9_\\-]{1,30}$"))) {
                icon.id
            } else {
                "drw_${UUID.randomUUID().toString().replace("-", "").take(10)}"
            }
            val hhRef = db.collection("households").document(hhId)
            val docRef = hhRef.collection("customIcons").document(docId)
            docPath = docRef.path

            val savedIcon = CustomSketchIcon(
                id = docId,
                householdId = hhId,
                memberUids = members,
                userId = uid,
                label = validatedLabel,
                strokesData = validatedStrokes
            )
            val deleteEntryId = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ICON, docId)
            mutateVault(uid) { vault ->
                vault.copy(
                    householdId = hhId,
                    customIcons = listOf(savedIcon) + vault.customIcons.filterNot { it.id == docId },
                    tombstones = vault.tombstones - deleteEntryId,
                    pendingIconUpserts = vault.pendingIconUpserts + docId
                )
            }

            val updatePayload = mapOf(
                "label" to validatedLabel,
                "strokesData" to validatedStrokes,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val createPayload = mapOf(
                "householdId" to hhId,
                "memberUids" to members,
                "userId" to uid,
                "label" to validatedLabel,
                "strokesData" to validatedStrokes,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            if (docId in knownIconIds) {
                trackBackgroundSync(
                    uid = uid,
                    task = docRef.update(updatePayload),
                    operationType = OperationType.UPDATE,
                    path = docPath,
                    onSuccess = {
                        mutateVault(uid) { v -> v.copy(pendingIconUpserts = v.pendingIconUpserts - docId) }
                    }
                )
            } else {
                val batch = db.batch()
                batch.set(docRef, createPayload)
                batch.update(
                    hhRef,
                    mapOf(
                        "iconIds" to FieldValue.arrayUnion(docId),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                if (deleteEntryId in knownDeleteRegisterIds) {
                    batch.delete(hhRef.collection("deleteRegister").document(deleteEntryId))
                    knownDeleteRegisterIds.remove(deleteEntryId)
                }
                knownIconIds.add(docId)
                trackBackgroundSync(
                    uid = uid,
                    task = batch.commit(),
                    operationType = OperationType.CREATE,
                    path = docPath,
                    onSuccess = {
                        mutateVault(uid) { v -> v.copy(pendingIconUpserts = v.pendingIconUpserts - docId) }
                    }
                )
            }

            Result.success(savedIcon)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun deleteCustomIcon(userId: String, iconId: String): Result<Unit> {
        var docPath = "households/customIcons/$iconId"
        return try {
            val uid = requireUserId(userId)
            require(iconId.isNotBlank()) { "Icon ID is required for delete" }
            val (hhId, members) = requireHouseholdContext(uid)
            val hhRef = db.collection("households").document(hhId)
            val docRef = hhRef.collection("customIcons").document(iconId)
            docPath = docRef.path

            val deletedAt = System.currentTimeMillis()
            val entryId = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_ICON, iconId)
            val tombstone = LocalTombstone(
                entityType = CloudDeleteEntry.TYPE_ICON,
                entityId = iconId,
                deletedAtEpochMillis = deletedAt,
                deletedByUid = uid,
                pendingCloudSync = true
            )
            mutateVault(uid) { vault ->
                vault.copy(
                    householdId = hhId,
                    customIcons = vault.customIcons.filterNot { it.id == iconId },
                    tombstones = vault.tombstones + (entryId to tombstone),
                    pendingIconUpserts = vault.pendingIconUpserts - iconId
                )
            }
            protectedIconIds.remove(iconId)
            protectedLocalItemCount = protectedChildIds.size + protectedRoutineIds.size + protectedIconIds.size

            knownIconIds.remove(iconId)
            val batch = db.batch()
            writeExplicitDeleteRegisterToBatch(
                batch = batch,
                hhRef = hhRef,
                hhId = hhId,
                members = members,
                uid = uid,
                entityType = CloudDeleteEntry.TYPE_ICON,
                entityId = iconId,
                deletedAtEpochMillis = deletedAt
            )
            batch.delete(docRef)
            batch.update(
                hhRef,
                mapOf(
                    "iconIds" to FieldValue.arrayRemove(iconId),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            trackBackgroundSync(
                uid = uid,
                task = batch.commit(),
                operationType = OperationType.DELETE,
                path = docPath,
                onSuccess = {
                    knownDeleteRegisterIds.add(entryId)
                    mutateVault(uid) { v ->
                        val cur = v.tombstones[entryId]
                        if (cur != null) {
                            v.copy(tombstones = v.tombstones + (entryId to cur.copy(pendingCloudSync = false)))
                        } else v
                    }
                }
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun exportBackupJson(userId: String): Result<String> {
        var path = "households/routines"
        return try {
            val uid = requireUserId(userId)
            val vault = ensureVaultLoaded(uid)
            val (hhId, _) = requireHouseholdContext(uid)
            val hhRef = db.collection("households").document(hhId)
            path = "${hhRef.path}/routines"

            val cloudRoutines = runCatching {
                hhRef.collection("routines")
                    .whereArrayContains("memberUids", uid)
                    .get()
                    .await()
                    .toObjects(Routine::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }.getOrNull()

            val cloudChildren = runCatching {
                hhRef.collection("children")
                    .whereArrayContains("memberUids", uid)
                    .get()
                    .await()
                    .toObjects(ChildProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }.getOrNull()

            val cloudIcons = runCatching {
                hhRef.collection("customIcons")
                    .whereArrayContains("memberUids", uid)
                    .get()
                    .await()
                    .toObjects(CustomSketchIcon::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }.getOrNull()

            val merged = NonDestructiveSyncMerger.merge(
                localVault = vault,
                cloudBundle = CloudSnapshotBundle(
                    children = cloudChildren,
                    routines = cloudRoutines,
                    customIcons = cloudIcons
                ),
                householdId = hhId
            ).mergedVault

            Result.success(
                RoutineBackupCodec.encode(
                    routines = merged.routines.sortedBy { it.sortOrder },
                    customIcons = merged.customIcons,
                    children = merged.children.sortedBy { it.sortOrder }
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    override suspend fun importBackupJson(userId: String, json: String): Result<Int> {
        var path = "households/routines"
        return try {
            val uid = requireUserId(userId)
            val (hhId, members) = requireHouseholdContext(uid)
            val hhRef = db.collection("households").document(hhId)
            path = "${hhRef.path}/children"

            val bundle = RoutineBackupCodec.decodeBundle(json, uid)
            val vaultBefore = ensureVaultLoaded(uid)

            val cloudChildren = runCatching {
                hhRef.collection("children")
                    .whereArrayContains("memberUids", uid)
                    .get()
                    .await()
                    .toObjects(ChildProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }.getOrDefault(emptyList())
            val existingChildren = NonDestructiveSyncMerger.merge(
                localVault = vaultBefore,
                cloudBundle = CloudSnapshotBundle(children = cloudChildren),
                householdId = hhId
            ).mergedVault.children

            val childPlan = BackupMergePlanner.planChildMerge(existingChildren, bundle)
            if (
                childPlan.childrenToCreate.isNotEmpty() ||
                childPlan.childrenToUpdate.isNotEmpty() ||
                childPlan.childIdsToDelete.isNotEmpty()
            ) {
                val deletedAt = System.currentTimeMillis()
                val newTombstones = linkedMapOf<String, LocalTombstone>()
                val childBatch = db.batch()
                childPlan.childrenToCreate.forEach { child ->
                    childBatch.set(
                        hhRef.collection("children").document(child.id),
                        FirestorePayloadCodec.buildChildCreatePayload(
                            householdId = hhId,
                            memberUids = members,
                            child = child
                        )
                    )
                    val staleEntryId = CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_CHILD, child.id)
                    if (staleEntryId in knownDeleteRegisterIds) {
                        childBatch.delete(hhRef.collection("deleteRegister").document(staleEntryId))
                        knownDeleteRegisterIds.remove(staleEntryId)
                    }
                }
                childPlan.childrenToUpdate.forEach { child ->
                    childBatch.update(
                        hhRef.collection("children").document(child.id),
                        FirestorePayloadCodec.buildChildRestorePayload(child)
                    )
                }
                childPlan.childIdsToDelete.forEach { deleteId ->
                    val entryId = writeExplicitDeleteRegisterToBatch(
                        batch = childBatch,
                        hhRef = hhRef,
                        hhId = hhId,
                        members = members,
                        uid = uid,
                        entityType = CloudDeleteEntry.TYPE_CHILD,
                        entityId = deleteId,
                        deletedAtEpochMillis = deletedAt
                    )
                    newTombstones[entryId] = LocalTombstone(
                        entityType = CloudDeleteEntry.TYPE_CHILD,
                        entityId = deleteId,
                        deletedAtEpochMillis = deletedAt,
                        deletedByUid = uid,
                        pendingCloudSync = true
                    )
                    childBatch.delete(hhRef.collection("children").document(deleteId))
                }
                childBatch.update(
                    hhRef,
                    mapOf(
                        "childIds" to childPlan.mergedChildren.map { it.id }.distinct().take(20),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                mutateVault(uid) { vault ->
                    val revivedEntryIds = childPlan.mergedChildren.map {
                        CloudDeleteEntry.entryId(CloudDeleteEntry.TYPE_CHILD, it.id)
                    }.toSet()
                    vault.copy(
                        householdId = hhId,
                        children = childPlan.mergedChildren.map { it.copy(householdId = hhId) },
                        tombstones = (vault.tombstones - revivedEntryIds) + newTombstones
                    )
                }
                trackBackgroundSync(
                    uid = uid,
                    task = childBatch.commit(),
                    operationType = OperationType.UPDATE,
                    path = path,
                    onSuccess = {
                        if (newTombstones.isNotEmpty()) {
                            knownDeleteRegisterIds.addAll(newTombstones.keys)
                            mutateVault(uid) { v ->
                                val updatedMap = v.tombstones.toMutableMap()
                                newTombstones.keys.forEach { key ->
                                    updatedMap[key]?.let { updatedMap[key] = it.copy(pendingCloudSync = false) }
                                }
                                v.copy(tombstones = updatedMap)
                            }
                        }
                    }
                )
            }

            path = "${hhRef.path}/routines"
            val importedRoutinesForVault = mutableListOf<Routine>()
            bundle.routines.chunked(350).forEach { chunk ->
                val batch = db.batch()
                val chunkRoutineIds = mutableListOf<String>()
                for (routine in chunk) {
                    val validatedTitle = routine.title.trim().take(60)
                    if (validatedTitle.isEmpty() || routine.segments.isEmpty()) continue
                    val docId = "routine_${UUID.randomUUID().toString().replace("-", "").take(16)}"
                    chunkRoutineIds.add(docId)
                    val importedRoutine = routine.copy(
                        id = docId,
                        householdId = hhId,
                        memberUids = members,
                        userId = uid,
                        title = validatedTitle
                    )
                    importedRoutinesForVault.add(importedRoutine)
                    batch.set(
                        hhRef.collection("routines").document(docId),
                        FirestorePayloadCodec.buildRoutineCreatePayload(
                            householdId = hhId,
                            memberUids = members,
                            uid = uid,
                            routine = importedRoutine,
                            preserveCompletions = true
                        )
                    )
                }
                if (chunkRoutineIds.isNotEmpty()) {
                    batch.update(
                        hhRef,
                        mapOf(
                            "routineIds" to FieldValue.arrayUnion(*chunkRoutineIds.toTypedArray()),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    trackBackgroundSync(uid, batch.commit(), OperationType.CREATE, path)
                }
            }
            if (importedRoutinesForVault.isNotEmpty()) {
                mutateVault(uid) { vault ->
                    val mergedRoutines = (vault.routines + importedRoutinesForVault)
                        .distinctBy { it.id }
                        .sortedWith(compareBy<Routine> { it.sortOrder }.thenBy { it.title.lowercase() })
                    vault.copy(householdId = hhId, routines = mergedRoutines)
                }
            }
            bundle.customIcons.forEach { icon ->
                saveCustomIcon(uid, icon)
            }
            Result.success(bundle.routines.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    override suspend fun exportCustomIconsJson(userId: String): Result<String> {
        var path = "households/customIcons"
        return try {
            val uid = requireUserId(userId)
            val vault = ensureVaultLoaded(uid)
            val (hhId, _) = requireHouseholdContext(uid)
            val hhRef = db.collection("households").document(hhId)
            path = "${hhRef.path}/customIcons"
            val cloudIcons = runCatching {
                hhRef.collection("customIcons")
                    .whereArrayContains("memberUids", uid)
                    .get()
                    .await()
                    .toObjects(CustomSketchIcon::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }.getOrNull()
            val merged = NonDestructiveSyncMerger.merge(
                localVault = vault,
                cloudBundle = CloudSnapshotBundle(customIcons = cloudIcons),
                householdId = hhId
            ).mergedVault
            Result.success(RoutineBackupCodec.encodeCustomIconsOnly(merged.customIcons))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    override suspend fun importCustomIconsJson(userId: String, json: String): Result<Int> {
        var path = "households/customIcons"
        return try {
            val uid = requireUserId(userId)
            val imported = RoutineBackupCodec.decodeCustomIconsOnly(json, uid)
            var savedCount = 0
            for (icon in imported) {
                if (saveCustomIcon(uid, icon).isSuccess) {
                    savedCount++
                }
            }
            Result.success(savedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    // ---- Sync Status & Network Helpers ----

    private fun markSyncedNow(uid: String) {
        val now = System.currentTimeMillis()
        lastSyncedAtMillis = now
        persistentSyncError = null
        coordinator.saveLastSyncedAtMillis(uid, now)
    }

    private fun queryDeviceOnline(): Boolean {
        val cm = connectivityManager ?: return true
        return runCatching {
            val active = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(active) ?: return@runCatching false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
    }

    private fun registerNetworkMonitor() {
        val cm = connectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val wasOffline = !isDeviceOnline
                isDeviceOnline = true
                runCatching { db.enableNetwork() }
                if (wasOffline) {
                    SyncDiagnosticsLogger.info(
                        category = SyncLogCategory.NETWORK,
                        action = "network_available",
                        message = "Network reconnected; enabled Firestore network"
                    )
                    if (listenerStatusMap.values.any { it.startsWith("ERR") }) {
                        listenerGeneration.value = listenerGeneration.value + 1
                    }
                    val activeUid = runCatching { auth.currentUser?.uid }.getOrNull()
                    val activeHh = activeHouseholdIdFlow.value
                    if (activeUid != null && activeHh != null) {
                        scheduleAutoReconcileIfReady(activeUid, activeHh)
                    }
                }
                publishSyncStatus()
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                val hasInternet = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                if (isDeviceOnline != hasInternet) {
                    isDeviceOnline = hasInternet
                    if (hasInternet) runCatching { db.enableNetwork() }
                    SyncDiagnosticsLogger.info(
                        category = SyncLogCategory.NETWORK,
                        action = "network_capability_changed",
                        message = "Network internet capability -> $hasInternet"
                    )
                    publishSyncStatus()
                }
            }

            override fun onLost(network: Network) {
                val nowOnline = queryDeviceOnline()
                val changed = isDeviceOnline != nowOnline
                isDeviceOnline = nowOnline
                if (changed && !nowOnline) {
                    SyncDiagnosticsLogger.warn(
                        category = SyncLogCategory.NETWORK,
                        action = "network_lost",
                        message = "Device went offline"
                    )
                }
                publishSyncStatus()
            }
        }
        networkCallback = callback
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(request, callback)
        }.onFailure { err ->
            Log.w(TAG, "Unable to register network monitor; defaulting to online", err)
            networkCallback = null
        }
    }

    private fun registerSnapshotsInSyncListener() {
        snapshotsInSyncRegistration = runCatching {
            db.addSnapshotsInSyncListener {
                val hasPending = routinesHasPendingWrites || childrenHasPendingWrites ||
                    iconsHasPendingWrites || pendingWriteTasks.get() > 0
                val fromCache = routinesFromCache || childrenFromCache || iconsFromCache
                val uid = auth.currentUser?.uid
                if (uid != null && hasReceivedAnySnapshot && !hasPending && !fromCache && isDeviceOnline) {
                    markSyncedNow(uid)
                }
                publishSyncStatus()
            }
        }.getOrNull()
    }

    private fun publishSyncStatus(snackbarError: String? = _syncStatus.value.snackbarError) {
        val inFlightCount = pendingWriteTasks.get().coerceAtLeast(0)
        val hasPending = routinesHasPendingWrites || childrenHasPendingWrites ||
            iconsHasPendingWrites || inFlightCount > 0
        val fromCache = routinesFromCache || childrenFromCache || iconsFromCache
        val err = persistentSyncError

        val state = when {
            err != null -> CloudSyncState.ERROR
            isManualSyncRunning -> CloudSyncState.SYNCING
            hasPending -> if (!isDeviceOnline || fromCache) {
                CloudSyncState.WAITING_FOR_CONNECTION
            } else {
                CloudSyncState.SYNCING
            }
            fromCache && hasReceivedAnySnapshot && !isDeviceOnline -> CloudSyncState.WAITING_FOR_CONNECTION
            !hasReceivedAnySnapshot && !isDeviceOnline -> CloudSyncState.WAITING_FOR_CONNECTION
            else -> CloudSyncState.SYNCED
        }

        _syncStatus.value = CloudSyncStatus(
            state = state,
            hasPendingWrites = hasPending,
            isFromCache = fromCache,
            isOnline = isDeviceOnline,
            pendingWriteCount = inFlightCount,
            protectedLocalItemCount = protectedLocalItemCount.coerceAtLeast(0),
            lastSyncedAtMillis = lastSyncedAtMillis,
            lastError = err,
            snackbarError = snackbarError
        )
    }

    private fun trackBackgroundSync(
        uid: String,
        task: Task<Void>,
        operationType: OperationType,
        path: String,
        onSuccess: (suspend () -> Unit)? = null
    ) {
        val startedAt = System.currentTimeMillis()
        pendingWriteTasks.incrementAndGet()
        publishSyncStatus()
        task.addOnCompleteListener { completed ->
            pendingWriteTasks.updateAndGet { current -> (current - 1).coerceAtLeast(0) }
            val elapsed = System.currentTimeMillis() - startedAt
            when {
                completed.isSuccessful -> {
                    if (onSuccess != null && !isReleased) {
                        repoScope.launch {
                            runCatching { onSuccess() }
                        }
                    }
                    markSyncedNow(uid)
                    publishSyncStatus(snackbarError = null)
                    SyncDiagnosticsLogger.info(
                        category = SyncLogCategory.WRITE,
                        action = "write_${operationType.name.lowercase()}_ok",
                        message = "Committed ${operationType.name} write",
                        path = path,
                        durationMs = elapsed
                    )
                }

                completed.isCanceled -> {
                    SyncDiagnosticsLogger.warn(
                        category = SyncLogCategory.WRITE,
                        action = "write_${operationType.name.lowercase()}_canceled",
                        message = "Background write canceled",
                        path = path,
                        durationMs = elapsed
                    )
                    publishSyncStatus()
                }

                else -> {
                    val error = completed.exception ?: RuntimeException("Unknown Firestore sync error")
                    handleFirestoreError(error, operationType, path)
                    val code = extractFirestoreCode(error)
                    if (isTransientCode(code)) {
                        isDeviceOnline = queryDeviceOnline()
                        publishSyncStatus()
                    } else {
                        val friendlyMessage = buildFriendlySyncError(code)
                        persistentSyncError = friendlyMessage
                        publishSyncStatus(snackbarError = friendlyMessage)
                    }
                }
            }
        }
    }

    private fun extractFirestoreException(error: Throwable): FirebaseFirestoreException? =
        generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()

    private fun extractFirestoreCode(error: Throwable): FirebaseFirestoreException.Code? =
        extractFirestoreException(error)?.code

    private fun isTransientCode(code: FirebaseFirestoreException.Code?): Boolean =
        code == FirebaseFirestoreException.Code.UNAVAILABLE ||
            code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED

    private fun buildFriendlySyncError(code: FirebaseFirestoreException.Code?): String = when (code) {
        FirebaseFirestoreException.Code.PERMISSION_DENIED ->
            "Cloud sync was rejected (permission denied). Tap Sync Now or sign out and back in."
        FirebaseFirestoreException.Code.UNAUTHENTICATED ->
            "Your Google sign-in session expired. Please sign in again to resume cloud sync."
        FirebaseFirestoreException.Code.NOT_FOUND ->
            "Cloud database was not found. Your routines remain safely stored on this device."
        FirebaseFirestoreException.Code.FAILED_PRECONDITION ->
            "Cloud sync needs a quick refresh. Tap Sync Now to retry."
        else ->
            "Saved on this device, but cloud sync failed${code?.let { " (${it.name})" } ?: ""}. Tap Sync Now to retry."
    }

    private fun requireUserId(expectedUserId: String? = null): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        if (expectedUserId != null && uid != expectedUserId) {
            throw IllegalStateException("Signed-in user changed; refusing cross-user operation.")
        }
        return uid
    }

    private companion object {
        const val TAG = "RoutineRepository"
        const val SYNC_NOW_TIMEOUT_MS = 18_000L
        const val PENDING_WRITES_FLUSH_TIMEOUT_MS = 5_000L
        const val AUTO_RECONCILE_DEBOUNCE_MS = 1_500L
    }
}
