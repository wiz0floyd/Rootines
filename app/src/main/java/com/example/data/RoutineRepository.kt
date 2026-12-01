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
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * Local-first Cloud Firestore RoutineStore with accurate multi-signal sync status tracking.
 *
 * Writes commit immediately to Firestore's on-device cache while Cloud Firestore syncs asynchronously
 * in the background. Sync status combines:
 * - Firestore snapshot metadata across routines & customIcons (`hasPendingWrites`, `isFromCache`)
 * - Firestore `addSnapshotsInSyncListener` server confirmation
 * - Leak-proof `addOnCompleteListener` in-flight write accounting
 * - Device `ConnectivityManager` online detection
 * - Explicit `syncNow()` server verification round-trip
 */
class RoutineRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
    appContext: Context? = null
) : RoutineStore {
    constructor(context: Context) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        appContext = context.applicationContext
    )

    private val pendingWriteTasks = AtomicInteger(0)

    @Volatile
    private var routinesHasPendingWrites: Boolean = false

    @Volatile
    private var iconsHasPendingWrites: Boolean = false

    @Volatile
    private var routinesFromCache: Boolean = false

    @Volatile
    private var iconsFromCache: Boolean = false

    @Volatile
    private var hasReceivedAnySnapshot: Boolean = false

    @Volatile
    private var isDeviceOnline: Boolean = true

    @Volatile
    private var isManualSyncRunning: Boolean = false

    @Volatile
    private var lastSyncedAtMillis: Long? = null

    @Volatile
    private var persistentSyncError: String? = null

    private val _syncStatus = MutableStateFlow(CloudSyncStatus())

    private val connectivityManager: ConnectivityManager? =
        appContext?.applicationContext?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var snapshotsInSyncRegistration: ListenerRegistration? = null

    init {
        isDeviceOnline = queryDeviceOnline()
        registerNetworkMonitor()
        registerSnapshotsInSyncListener()
        publishSyncStatus()
    }

    fun release() {
        snapshotsInSyncRegistration?.remove()
        snapshotsInSyncRegistration = null
        val cb = networkCallback
        if (cb != null) {
            runCatching { connectivityManager?.unregisterNetworkCallback(cb) }
            networkCallback = null
        }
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
                isDeviceOnline = true
                runCatching { db.enableNetwork() }
                publishSyncStatus()
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                val hasInternet = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                if (isDeviceOnline != hasInternet) {
                    isDeviceOnline = hasInternet
                    if (hasInternet) {
                        runCatching { db.enableNetwork() }
                    }
                    publishSyncStatus()
                }
            }

            override fun onLost(network: Network) {
                isDeviceOnline = queryDeviceOnline()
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
                // Fired whenever all active snapshot listeners are in sync and local events settled.
                val hasPending = routinesHasPendingWrites || iconsHasPendingWrites || pendingWriteTasks.get() > 0
                val fromCache = routinesFromCache || iconsFromCache
                if (hasReceivedAnySnapshot && !hasPending && !fromCache && isDeviceOnline) {
                    persistentSyncError = null
                    lastSyncedAtMillis = System.currentTimeMillis()
                }
                publishSyncStatus()
            }
        }.getOrNull()
    }

    override fun observeSyncStatus(): Flow<CloudSyncStatus> = _syncStatus.asStateFlow()

    override fun clearSyncError() {
        persistentSyncError = null
        _syncStatus.update { it.copy(lastError = null, snackbarError = null) }
        publishSyncStatus()
    }

    override fun clearSnackbarError() {
        _syncStatus.update { it.copy(snackbarError = null) }
    }

    private fun publishSyncStatus(snackbarError: String? = _syncStatus.value.snackbarError) {
        val inFlightCount = pendingWriteTasks.get().coerceAtLeast(0)
        val hasPending = routinesHasPendingWrites || iconsHasPendingWrites || inFlightCount > 0
        val fromCache = routinesFromCache || iconsFromCache
        val err = persistentSyncError

        val state = when {
            err != null -> CloudSyncState.ERROR
            isManualSyncRunning -> CloudSyncState.SYNCING
            hasPending -> {
                if (!isDeviceOnline || fromCache) {
                    CloudSyncState.WAITING_FOR_CONNECTION
                } else {
                    CloudSyncState.SYNCING
                }
            }
            fromCache && hasReceivedAnySnapshot -> CloudSyncState.WAITING_FOR_CONNECTION
            !hasReceivedAnySnapshot && !isDeviceOnline -> CloudSyncState.WAITING_FOR_CONNECTION
            else -> CloudSyncState.SYNCED
        }

        _syncStatus.value = CloudSyncStatus(
            state = state,
            hasPendingWrites = hasPending,
            isFromCache = fromCache,
            isOnline = isDeviceOnline,
            pendingWriteCount = inFlightCount,
            lastSyncedAtMillis = lastSyncedAtMillis,
            lastError = err,
            snackbarError = snackbarError
        )
    }

    private fun trackBackgroundSync(
        task: Task<Void>,
        operationType: OperationType,
        path: String
    ) {
        pendingWriteTasks.incrementAndGet()
        publishSyncStatus()
        task.addOnCompleteListener { completed ->
            pendingWriteTasks.updateAndGet { current -> (current - 1).coerceAtLeast(0) }
            when {
                completed.isSuccessful -> {
                    persistentSyncError = null
                    if (!routinesHasPendingWrites && !iconsHasPendingWrites) {
                        lastSyncedAtMillis = System.currentTimeMillis()
                    }
                    publishSyncStatus(snackbarError = null)
                }

                completed.isCanceled -> {
                    publishSyncStatus()
                }

                else -> {
                    val error = completed.exception ?: RuntimeException("Unknown Firestore sync error")
                    handleFirestoreError(error, operationType, path)
                    val firestoreError = generateSequence<Throwable>(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    val code = firestoreError?.code
                    val isTransient = code == FirebaseFirestoreException.Code.UNAVAILABLE ||
                        code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED
                    if (isTransient) {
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

    private fun buildFriendlySyncError(code: FirebaseFirestoreException.Code?): String = when (code) {
        FirebaseFirestoreException.Code.PERMISSION_DENIED ->
            "Cloud sync was rejected (permission denied). Try signing out and back in."
        FirebaseFirestoreException.Code.UNAUTHENTICATED ->
            "Your Google sign-in session expired. Please sign in again to resume cloud sync."
        FirebaseFirestoreException.Code.NOT_FOUND ->
            "Cloud database was not found. Your routines remain safely stored on this device."
        FirebaseFirestoreException.Code.FAILED_PRECONDITION ->
            "Cloud sync precondition failed. Tap Sync Now to retry."
        else ->
            "Saved on this device, but cloud sync failed${code?.let { " (${it.name})" } ?: ""}. Tap Sync Now to retry."
    }

    override suspend fun syncNow(userId: String): Result<Unit> {
        val path = "users/$userId/routines"
        isManualSyncRunning = true
        persistentSyncError = null
        isDeviceOnline = queryDeviceOnline()
        publishSyncStatus(snackbarError = null)

        return try {
            val uid = requireUserId(userId)
            if (!isDeviceOnline) {
                isManualSyncRunning = false
                publishSyncStatus()
                return Result.failure(
                    IllegalStateException("Device appears offline. Routines stay saved on this device until connected.")
                )
            }

            withTimeout(SYNC_NOW_TIMEOUT_MS) {
                db.enableNetwork().await()
                db.waitForPendingWrites().await()
                // Verify live server reachability (bypasses local cache)
                val serverSnap = routinesCollection(uid).limit(1).get(Source.SERVER).await()
                routinesHasPendingWrites = serverSnap.metadata.hasPendingWrites()
                routinesFromCache = serverSnap.metadata.isFromCache
            }

            // Server confirmed all pending writes flushed! Clear any stale counters.
            pendingWriteTasks.set(0)
            iconsHasPendingWrites = false
            iconsFromCache = false
            hasReceivedAnySnapshot = true
            persistentSyncError = null
            lastSyncedAtMillis = System.currentTimeMillis()
            isManualSyncRunning = false
            publishSyncStatus(snackbarError = null)
            Result.success(Unit)
        } catch (e: CancellationException) {
            isManualSyncRunning = false
            publishSyncStatus()
            if (e is TimeoutCancellationException) {
                val msg = "Cloud sync timed out — check your internet connection and try again."
                Result.failure(IllegalStateException(msg, e))
            } else {
                throw e
            }
        } catch (e: Exception) {
            isManualSyncRunning = false
            handleFirestoreError(e, OperationType.GET, path)
            val firestoreError = generateSequence<Throwable>(e) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            val code = firestoreError?.code
            if (code == FirebaseFirestoreException.Code.UNAVAILABLE ||
                code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED
            ) {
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

    private fun requireUserId(expectedUserId: String? = null): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        if (expectedUserId != null && uid != expectedUserId) {
            throw IllegalStateException("Signed-in user changed; refusing cross-user operation.")
        }
        return uid
    }

    private fun routinesCollection(userId: String) =
        db.collection("users").document(userId).collection("routines")

    private fun customIconsCollection(userId: String) =
        db.collection("users").document(userId).collection("customIcons")

    override fun observeRoutines(userId: String): Flow<List<Routine>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/routines"
        emitAll(
            routinesCollection(uid)
                .orderBy("sortOrder", Query.Direction.ASCENDING)
                .snapshots(MetadataChanges.INCLUDE)
                .map { snapshot ->
                    hasReceivedAnySnapshot = true
                    routinesHasPendingWrites = snapshot.metadata.hasPendingWrites()
                    routinesFromCache = snapshot.metadata.isFromCache
                    if (!routinesHasPendingWrites && !routinesFromCache) {
                        isDeviceOnline = true
                        if (pendingWriteTasks.get() == 0 && !iconsHasPendingWrites) {
                            persistentSyncError = null
                            lastSyncedAtMillis = System.currentTimeMillis()
                        }
                    }
                    publishSyncStatus()
                    snapshot.toObjects(
                        Routine::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                        persistentSyncError = buildFriendlySyncError(firestoreError?.code)
                        publishSyncStatus()
                    }
                    throw error
                }
        )
    }

    override fun observeCustomIcons(userId: String): Flow<List<CustomSketchIcon>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/customIcons"
        emitAll(
            customIconsCollection(uid)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots(MetadataChanges.INCLUDE)
                .map { snapshot ->
                    iconsHasPendingWrites = snapshot.metadata.hasPendingWrites()
                    iconsFromCache = snapshot.metadata.isFromCache
                    if (!iconsHasPendingWrites && !iconsFromCache && !routinesHasPendingWrites && !routinesFromCache && pendingWriteTasks.get() == 0) {
                        persistentSyncError = null
                        lastSyncedAtMillis = System.currentTimeMillis()
                    }
                    publishSyncStatus()
                    snapshot.toObjects(
                        CustomSketchIcon::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    iconsFromCache = false
                    iconsHasPendingWrites = false
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    publishSyncStatus()
                    emit(emptyList())
                }
        )
    }

    override suspend fun seedSampleRoutinesIfEmpty(userId: String): Result<Unit> {
        val path = "users/$userId/routines"
        return try {
            val uid = requireUserId(userId)
            val existing = routinesCollection(uid).limit(1).get().await()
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
        var docPath = "users/$userId/routines"
        return try {
            val uid = requireUserId(userId)
            val validatedTitle = routine.title.trim().take(60)
            require(validatedTitle.isNotEmpty()) { "Routine title cannot be blank" }
            require(routine.segments.isNotEmpty()) { "Routine must have at least 1 step" }

            val docId = "routine_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val docRef = routinesCollection(uid).document(docId)
            docPath = docRef.path

            val payload = buildCreatePayload(uid, validatedTitle, routine)
            trackBackgroundSync(docRef.set(payload), OperationType.CREATE, docPath)
            Result.success(docId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun updateRoutine(userId: String, routine: Routine): Result<Unit> {
        var docPath = "users/$userId/routines/${routine.id}"
        return try {
            val uid = requireUserId(userId)
            require(routine.id.isNotBlank()) { "Routine ID is required for update" }
            val validatedTitle = routine.title.trim().take(60)
            require(validatedTitle.isNotEmpty()) { "Routine title cannot be blank" }
            require(routine.segments.isNotEmpty()) { "Routine must have at least 1 step" }

            val docRef = routinesCollection(uid).document(routine.id)
            docPath = docRef.path

            val updates = mapOf(
                "title" to validatedTitle,
                "themeKey" to sanitizeThemeKey(routine.themeKey),
                "targetTimeEnabled" to routine.targetTimeEnabled,
                "targetHour" to routine.targetHour.coerceIn(0, 23),
                "targetMinute" to routine.targetMinute.coerceIn(0, 59),
                "sortOrder" to routine.sortOrder.coerceIn(0, 1000),
                "oneTime" to routine.oneTime,
                "segments" to routine.segments.take(25).map { it.toFirestoreMap() },
                "updatedAt" to FieldValue.serverTimestamp()
            )
            trackBackgroundSync(docRef.update(updates), OperationType.UPDATE, docPath)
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
        val path = "users/$userId/routines"
        return try {
            val uid = requireUserId(userId)
            val batch = db.batch()
            var hasChanges = false
            orderedRoutines.forEachIndexed { index, routine ->
                val targetOrder = index.coerceIn(0, 1000)
                if (routine.id.isNotBlank() && routine.sortOrder != targetOrder) {
                    val docRef = routinesCollection(uid).document(routine.id)
                    batch.update(
                        docRef,
                        mapOf(
                            "sortOrder" to targetOrder,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    hasChanges = true
                }
            }
            if (hasChanges) {
                trackBackgroundSync(batch.commit(), OperationType.UPDATE, path)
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
        finishedOnTime: Boolean
    ): Result<Unit> {
        var docPath = "users/$userId/routines/$routineId"
        return try {
            val uid = requireUserId(userId)
            require(routineId.isNotBlank()) { "Routine ID is required" }
            val docRef = routinesCollection(uid).document(routineId)
            docPath = docRef.path

            val updates = mutableMapOf<String, Any>(
                "totalCompletions" to FieldValue.increment(1L),
                "lastCompletedOnTime" to finishedOnTime,
                "lastCompletedAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (finishedOnTime) {
                updates["onTimeCompletions"] = FieldValue.increment(1L)
            }
            trackBackgroundSync(docRef.update(updates), OperationType.UPDATE, docPath)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun deleteRoutine(userId: String, routineId: String): Result<Unit> {
        var docPath = "users/$userId/routines/$routineId"
        return try {
            val uid = requireUserId(userId)
            require(routineId.isNotBlank()) { "Routine ID is required for delete" }
            val docRef = routinesCollection(uid).document(routineId)
            docPath = docRef.path
            trackBackgroundSync(docRef.delete(), OperationType.DELETE, docPath)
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
        var docPath = "users/$userId/customIcons"
        return try {
            val uid = requireUserId(userId)
            val validatedLabel = icon.label.trim().take(30).ifBlank { "My Drawing" }
            val validatedStrokes = icon.strokesData.trim().take(SketchStrokeCodec.MAX_ENCODED_LENGTH)
            require(validatedStrokes.isNotEmpty()) { "Drawing cannot be empty." }

            val docId = if (icon.id.matches(Regex("^[a-zA-Z0-9_\\-]{1,30}$"))) {
                icon.id
            } else {
                "drw_${UUID.randomUUID().toString().replace("-", "").take(10)}"
            }
            val docRef = customIconsCollection(uid).document(docId)
            docPath = docRef.path

            val existsInCache = runCatching {
                docRef.get(Source.CACHE).await().exists()
            }.getOrDefault(false)

            if (existsInCache) {
                val updates = mapOf(
                    "label" to validatedLabel,
                    "strokesData" to validatedStrokes,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                trackBackgroundSync(docRef.update(updates), OperationType.UPDATE, docPath)
            } else {
                val payload = mapOf(
                    "userId" to uid,
                    "label" to validatedLabel,
                    "strokesData" to validatedStrokes,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                trackBackgroundSync(docRef.set(payload), OperationType.CREATE, docPath)
            }
            Result.success(
                CustomSketchIcon(
                    id = docId,
                    userId = uid,
                    label = validatedLabel,
                    strokesData = validatedStrokes
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun deleteCustomIcon(userId: String, iconId: String): Result<Unit> {
        var docPath = "users/$userId/customIcons/$iconId"
        return try {
            val uid = requireUserId(userId)
            require(iconId.isNotBlank()) { "Icon ID is required for delete" }
            val docRef = customIconsCollection(uid).document(iconId)
            docPath = docRef.path
            trackBackgroundSync(docRef.delete(), OperationType.DELETE, docPath)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun exportBackupJson(userId: String): Result<String> {
        val path = "users/$userId/routines"
        return try {
            val uid = requireUserId(userId)
            val query = routinesCollection(uid).orderBy("sortOrder", Query.Direction.ASCENDING)
            val snapshot = try {
                val cached = query.get(Source.CACHE).await()
                if (!cached.isEmpty) cached else query.get().await()
            } catch (_: Exception) {
                query.get().await()
            }
            val routines = snapshot.toObjects(
                Routine::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            val iconsQuery = customIconsCollection(uid).orderBy("createdAt", Query.Direction.DESCENDING)
            val customIcons = try {
                val cachedIcons = iconsQuery.get(Source.CACHE).await()
                val snap = if (!cachedIcons.isEmpty) cachedIcons else iconsQuery.get().await()
                snap.toObjects(
                    CustomSketchIcon::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            } catch (_: Exception) {
                emptyList()
            }
            Result.success(RoutineBackupCodec.encode(routines, customIcons))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    override suspend fun importBackupJson(userId: String, json: String): Result<Int> {
        val path = "users/$userId/routines"
        return try {
            val uid = requireUserId(userId)
            val bundle = RoutineBackupCodec.decodeBundle(json, uid)
            bundle.routines.chunked(400).forEach { chunk ->
                val batch = db.batch()
                for (routine in chunk) {
                    val validatedTitle = routine.title.trim().take(60)
                    if (validatedTitle.isEmpty() || routine.segments.isEmpty()) continue
                    val docId = "routine_${UUID.randomUUID().toString().replace("-", "").take(16)}"
                    val docRef = routinesCollection(uid).document(docId)
                    batch.set(docRef, buildCreatePayload(uid, validatedTitle, routine))
                }
                trackBackgroundSync(batch.commit(), OperationType.CREATE, path)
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
        val path = "users/$userId/customIcons"
        return try {
            val uid = requireUserId(userId)
            val iconsQuery = customIconsCollection(uid).orderBy("createdAt", Query.Direction.DESCENDING)
            val snap = try {
                val cached = iconsQuery.get(Source.CACHE).await()
                if (!cached.isEmpty) cached else iconsQuery.get().await()
            } catch (_: Exception) {
                iconsQuery.get().await()
            }
            val icons = snap.toObjects(
                CustomSketchIcon::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            Result.success(RoutineBackupCodec.encodeCustomIconsOnly(icons))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    override suspend fun importCustomIconsJson(userId: String, json: String): Result<Int> {
        val path = "users/$userId/customIcons"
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

    private fun buildCreatePayload(
        uid: String,
        validatedTitle: String,
        routine: Routine
    ): Map<String, Any> = mapOf(
        "userId" to uid,
        "title" to validatedTitle,
        "themeKey" to sanitizeThemeKey(routine.themeKey),
        "targetTimeEnabled" to routine.targetTimeEnabled,
        "targetHour" to routine.targetHour.coerceIn(0, 23),
        "targetMinute" to routine.targetMinute.coerceIn(0, 59),
        "sortOrder" to routine.sortOrder.coerceIn(0, 1000),
        "oneTime" to routine.oneTime,
        "onTimeCompletions" to 0,
        "totalCompletions" to 0,
        "lastCompletedOnTime" to false,
        "segments" to routine.segments.take(25).map { it.toFirestoreMap() },
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )

    private fun sanitizeThemeKey(raw: String): String {
        val allowed = setOf("sunrise", "twilight", "meadow", "ocean", "berry", "sunshine")
        return if (raw in allowed) raw else "meadow"
    }

    private companion object {
        const val TAG = "RoutineRepository"
        const val SYNC_NOW_TIMEOUT_MS = 12_000L
    }
}
