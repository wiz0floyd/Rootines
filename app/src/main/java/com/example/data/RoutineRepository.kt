package com.example.data

import android.content.Context
import com.example.R
import com.google.android.gms.tasks.Task
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.tasks.await
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * Local-first Cloud Firestore RoutineStore.
 *
 * Writes immediately commit to Firestore's on-device persistent cache (updating active snapshot
 * listeners right away without holding the UI on network latency) while Cloud Firestore syncs
 * changes asynchronously in the background with automatic offline retry.
 */
class RoutineRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) : RoutineStore {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val pendingWriteTasks = AtomicInteger(0)
    @Volatile
    private var snapshotHasPendingWrites: Boolean = false

    private val _syncStatus = MutableStateFlow(CloudSyncStatus())

    override fun observeSyncStatus(): Flow<CloudSyncStatus> = _syncStatus.asStateFlow()

    override fun clearSyncError() {
        _syncStatus.update { it.copy(lastError = null) }
    }

    private fun refreshSyncIndicator() {
        val pending = snapshotHasPendingWrites || pendingWriteTasks.get() > 0
        _syncStatus.update { it.copy(hasPendingWrites = pending) }
    }

    private fun trackBackgroundSync(
        task: Task<Void>,
        operationType: OperationType,
        path: String
    ) {
        pendingWriteTasks.incrementAndGet()
        refreshSyncIndicator()
        task.addOnSuccessListener {
            pendingWriteTasks.updateAndGet { current -> (current - 1).coerceAtLeast(0) }
            _syncStatus.update {
                it.copy(
                    hasPendingWrites = snapshotHasPendingWrites || pendingWriteTasks.get() > 0,
                    lastError = null
                )
            }
        }.addOnFailureListener { error ->
            pendingWriteTasks.updateAndGet { current -> (current - 1).coerceAtLeast(0) }
            handleFirestoreError(error, operationType, path)
            val firestoreError = generateSequence<Throwable>(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            // Transient network/offline failures stay queued in Firestore's local cache and retry automatically.
            val isTransient = firestoreError?.code == FirebaseFirestoreException.Code.UNAVAILABLE ||
                firestoreError?.code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED
            _syncStatus.update {
                it.copy(
                    hasPendingWrites = snapshotHasPendingWrites || pendingWriteTasks.get() > 0,
                    lastError = if (isTransient) {
                        it.lastError
                    } else {
                        "Saved locally, but cloud sync failed. Please check your sign-in."
                    }
                )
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
                    snapshotHasPendingWrites = snapshot.metadata.hasPendingWrites()
                    refreshSyncIndicator()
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
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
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
            // Write to local persistent cache immediately and sync to Cloud Firestore in background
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

            // Action 1 partial update: preserves immutable createdAt, userId, and completion stats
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
            // Write to local persistent cache immediately and sync to Cloud Firestore in background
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

            // Action 2 partial update: atomic server increment matching firestore.rules Action 2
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

            val payload = mapOf(
                "userId" to uid,
                "label" to validatedLabel,
                "strokesData" to validatedStrokes,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            trackBackgroundSync(docRef.set(payload), OperationType.CREATE, docPath)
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
}
