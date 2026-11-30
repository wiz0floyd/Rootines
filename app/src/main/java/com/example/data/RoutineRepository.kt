package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

class RoutineRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) : RoutineStore {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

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

    override fun observeRoutines(userId: String): Flow<List<Routine>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/routines"
        emitAll(
            routinesCollection(uid)
                .orderBy("sortOrder", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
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

            val payload = mapOf(
                "userId" to uid,
                "title" to validatedTitle,
                "themeKey" to sanitizeThemeKey(routine.themeKey),
                "targetTimeEnabled" to routine.targetTimeEnabled,
                "targetHour" to routine.targetHour.coerceIn(0, 23),
                "targetMinute" to routine.targetMinute.coerceIn(0, 59),
                "sortOrder" to routine.sortOrder.coerceIn(0, 1000),
                "onTimeCompletions" to 0,
                "totalCompletions" to 0,
                "lastCompletedOnTime" to false,
                "segments" to routine.segments.take(25).map { it.toFirestoreMap() },
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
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
                "segments" to routine.segments.take(25).map { it.toFirestoreMap() },
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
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
            docRef.update(updates).await()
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
            docRef.delete().await()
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
            val snapshot = routinesCollection(uid)
                .orderBy("sortOrder", Query.Direction.ASCENDING)
                .get()
                .await()
            val routines = snapshot.toObjects(
                Routine::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            Result.success(RoutineBackupCodec.encode(routines))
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
            val decoded = RoutineBackupCodec.decode(json, uid)
            var importedCount = 0
            for (routine in decoded) {
                createRoutine(uid, routine).getOrThrow()
                importedCount++
            }
            Result.success(importedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    private fun sanitizeThemeKey(raw: String): String {
        val allowed = setOf("sunrise", "twilight", "meadow", "ocean", "berry", "sunshine")
        return if (raw in allowed) raw else "meadow"
    }
}
