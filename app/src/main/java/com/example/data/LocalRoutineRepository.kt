package com.example.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Pure on-device file-backed RoutineStore used when the parent skips Google Sign-In.
 * Never touches Firebase Auth or Cloud Firestore.
 */
class LocalRoutineRepository(
    context: Context
) : RoutineStore {

    private val storageFile = File(context.applicationContext.filesDir, FILE_NAME)
    private val mutex = Mutex()
    private val routinesFlow = MutableStateFlow<List<Routine>>(loadInitialFromDisk())

    override fun observeRoutines(userId: String): Flow<List<Routine>> = routinesFlow.asStateFlow()

    override suspend fun seedSampleRoutinesIfEmpty(userId: String): Result<Unit> =
        mutate { current ->
            if (current.isNotEmpty() || storageFile.exists()) {
                return@mutate current
            }
            listOf(
                DefaultRoutines.morningPreschool(LOCAL_USER_ID).copy(id = "local_morning_preschool"),
                DefaultRoutines.bedtimeRoutine(LOCAL_USER_ID).copy(id = "local_bedtime_routine")
            )
        }

    override suspend fun createRoutine(userId: String, routine: Routine): Result<String> {
        val newId = "local_${UUID.randomUUID().toString().replace("-", "").take(14)}"
        val title = routine.title.trim().take(60)
        if (title.isEmpty() || routine.segments.isEmpty()) {
            return Result.failure(IllegalArgumentException("Routine requires a title and at least one step."))
        }
        val toAdd = routine.copy(
            id = newId,
            userId = LOCAL_USER_ID,
            title = title,
            onTimeCompletions = 0,
            totalCompletions = 0,
            lastCompletedOnTime = false
        )
        val res = mutate { current -> (current + toAdd).sortedBy { it.sortOrder } }
        return res.map { newId }
    }

    override suspend fun updateRoutine(userId: String, routine: Routine): Result<Unit> {
        val title = routine.title.trim().take(60)
        if (routine.id.isBlank() || title.isEmpty() || routine.segments.isEmpty()) {
            return Result.failure(IllegalArgumentException("Invalid routine update payload."))
        }
        return mutate { current ->
            current.map { existing ->
                if (existing.id == routine.id) {
                    existing.copy(
                        title = title,
                        themeKey = routine.themeKey,
                        targetTimeEnabled = routine.targetTimeEnabled,
                        targetHour = routine.targetHour.coerceIn(0, 23),
                        targetMinute = routine.targetMinute.coerceIn(0, 59),
                        sortOrder = routine.sortOrder.coerceIn(0, 1000),
                        segments = routine.segments.take(25)
                    )
                } else {
                    existing
                }
            }.sortedBy { it.sortOrder }
        }
    }

    override suspend fun updateRoutineOrder(
        userId: String,
        orderedRoutines: List<Routine>
    ): Result<Unit> {
        val orderById = orderedRoutines.mapIndexedNotNull { index, routine ->
            if (routine.id.isNotBlank()) routine.id to index.coerceIn(0, 1000) else null
        }.toMap()
        if (orderById.isEmpty()) return Result.success(Unit)
        return mutate { current ->
            current.map { existing ->
                val nextOrder = orderById[existing.id]
                if (nextOrder != null) existing.copy(sortOrder = nextOrder) else existing
            }.sortedBy { it.sortOrder }
        }
    }

    override suspend fun recordRoutineCompletion(
        userId: String,
        routineId: String,
        finishedOnTime: Boolean
    ): Result<Unit> = mutate { current ->
        current.map { existing ->
            if (existing.id == routineId) {
                existing.copy(
                    onTimeCompletions = existing.onTimeCompletions + if (finishedOnTime) 1 else 0,
                    totalCompletions = existing.totalCompletions + 1,
                    lastCompletedOnTime = finishedOnTime
                )
            } else {
                existing
            }
        }
    }

    override suspend fun deleteRoutine(userId: String, routineId: String): Result<Unit> =
        mutate { current -> current.filterNot { it.id == routineId } }

    override suspend fun exportBackupJson(userId: String): Result<String> = try {
        val snapshot = mutex.withLock { routinesFlow.value }
        Result.success(RoutineBackupCodec.encode(snapshot))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    override suspend fun importBackupJson(userId: String, json: String): Result<Int> = try {
        val decoded = RoutineBackupCodec.decode(json, LOCAL_USER_ID)
            .sortedBy { it.sortOrder }
        mutate { decoded }.map { decoded.size }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private suspend fun mutate(transform: (List<Routine>) -> List<Routine>): Result<Unit> =
        try {
            mutex.withLock {
                val updated = transform(routinesFlow.value)
                withContext(Dispatchers.IO) {
                    writeAtomically(updated)
                }
                routinesFlow.value = updated
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed saving local routines", e)
            Result.failure(e)
        }

    private fun loadInitialFromDisk(): List<Routine> {
        if (!storageFile.exists()) return emptyList()
        return try {
            val content = storageFile.readText()
            if (content.isBlank()) emptyList()
            else RoutineBackupCodec.decode(content, LOCAL_USER_ID).sortedBy { it.sortOrder }
        } catch (e: Exception) {
            Log.w(TAG, "Could not parse local routines file; starting fresh", e)
            emptyList()
        }
    }

    private fun writeAtomically(routines: List<Routine>) {
        val json = RoutineBackupCodec.encode(routines)
        val tmpFile = File(storageFile.parentFile, "$FILE_NAME.tmp")
        tmpFile.writeText(json)
        if (!tmpFile.renameTo(storageFile)) {
            storageFile.writeText(json)
            tmpFile.delete()
        }
    }

    companion object {
        const val LOCAL_USER_ID = "local_device"
        private const val FILE_NAME = "rootines_local_data.json"
        private const val TAG = "LocalRoutineRepo"
    }
}
