package com.example.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Pure on-device file-backed RoutineStore used when the parent skips Google Sign-In.
 * Never touches Firebase Auth or Cloud Firestore, and keeps all disk I/O off the main thread.
 */
class LocalRoutineRepository(
    context: Context
) : RoutineStore {

    private val storageFile = File(context.applicationContext.filesDir, FILE_NAME)
    private val mutex = Mutex()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loadedFromDisk = false
    private val routinesFlow = MutableStateFlow<List<Routine>?>(null)
    private val customIconsFlow = MutableStateFlow<List<CustomSketchIcon>>(emptyList())

    init {
        ioScope.launch {
            mutex.withLock {
                ensureLoadedLocked()
            }
        }
    }

    private suspend fun ensureLoadedLocked() {
        if (loadedFromDisk) return
        val bundle = withContext(Dispatchers.IO) { loadInitialFromDisk() }
        routinesFlow.value = bundle.routines
        customIconsFlow.value = bundle.customIcons
        loadedFromDisk = true
    }

    override fun observeRoutines(userId: String): Flow<List<Routine>> =
        routinesFlow.filterNotNull()

    override fun observeCustomIcons(userId: String): Flow<List<CustomSketchIcon>> =
        customIconsFlow.asStateFlow()

    override suspend fun seedSampleRoutinesIfEmpty(userId: String): Result<Unit> =
        mutateRoutines { current ->
            val fileExists = withContext(Dispatchers.IO) { storageFile.exists() }
            if (current.isNotEmpty() || fileExists) {
                return@mutateRoutines current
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
        val res = mutateRoutines { current -> (current + toAdd).sortedBy { it.sortOrder } }
        return res.map { newId }
    }

    override suspend fun updateRoutine(userId: String, routine: Routine): Result<Unit> {
        val title = routine.title.trim().take(60)
        if (routine.id.isBlank() || title.isEmpty() || routine.segments.isEmpty()) {
            return Result.failure(IllegalArgumentException("Invalid routine update payload."))
        }
        return mutateRoutines { current ->
            current.map { existing ->
                if (existing.id == routine.id) {
                    existing.copy(
                        title = title,
                        themeKey = routine.themeKey,
                        targetTimeEnabled = routine.targetTimeEnabled,
                        targetHour = routine.targetHour.coerceIn(0, 23),
                        targetMinute = routine.targetMinute.coerceIn(0, 59),
                        sortOrder = routine.sortOrder.coerceIn(0, 1000),
                        oneTime = routine.oneTime,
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
        return mutateRoutines { current ->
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
    ): Result<Unit> = mutateRoutines { current ->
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
        mutateRoutines { current -> current.filterNot { it.id == routineId } }

    override suspend fun saveCustomIcon(
        userId: String,
        icon: CustomSketchIcon
    ): Result<CustomSketchIcon> {
        val validatedLabel = icon.label.trim().take(30).ifBlank { "My Drawing" }
        val validatedStrokes = icon.strokesData.trim().take(SketchStrokeCodec.MAX_ENCODED_LENGTH)
        if (validatedStrokes.isEmpty()) {
            return Result.failure(IllegalArgumentException("Drawing cannot be empty."))
        }
        val docId = if (icon.id.matches(Regex("^[a-zA-Z0-9_\\-]{1,30}$"))) {
            icon.id
        } else {
            "drw_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        }
        val saved = CustomSketchIcon(
            id = docId,
            userId = LOCAL_USER_ID,
            label = validatedLabel,
            strokesData = validatedStrokes
        )
        return mutateIcons { current ->
            listOf(saved) + current.filterNot { it.id == docId }
        }.map { saved }
    }

    override suspend fun deleteCustomIcon(userId: String, iconId: String): Result<Unit> =
        mutateIcons { current -> current.filterNot { it.id == iconId } }

    override suspend fun exportBackupJson(userId: String): Result<String> = try {
        val (routines, icons) = mutex.withLock {
            ensureLoadedLocked()
            (routinesFlow.value ?: emptyList()) to customIconsFlow.value
        }
        Result.success(RoutineBackupCodec.encode(routines, icons))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    override suspend fun importBackupJson(userId: String, json: String): Result<Int> = try {
        val bundle = RoutineBackupCodec.decodeBundle(json, LOCAL_USER_ID)
        val sortedRoutines = bundle.routines.sortedBy { it.sortOrder }
        mutex.withLock {
            ensureLoadedLocked()
            val mergedIcons = (bundle.customIcons + customIconsFlow.value)
                .distinctBy { it.id }
            withContext(Dispatchers.IO) {
                writeAtomically(sortedRoutines, mergedIcons)
            }
            routinesFlow.value = sortedRoutines
            customIconsFlow.value = mergedIcons
        }
        Result.success(sortedRoutines.size)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    override suspend fun exportCustomIconsJson(userId: String): Result<String> = try {
        val icons = mutex.withLock {
            ensureLoadedLocked()
            customIconsFlow.value
        }
        Result.success(RoutineBackupCodec.encodeCustomIconsOnly(icons))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    override suspend fun importCustomIconsJson(userId: String, json: String): Result<Int> = try {
        val imported = RoutineBackupCodec.decodeCustomIconsOnly(json, LOCAL_USER_ID)
        mutex.withLock {
            ensureLoadedLocked()
            val mergedIcons = (imported + customIconsFlow.value).distinctBy { it.id }
            val routines = routinesFlow.value ?: emptyList()
            withContext(Dispatchers.IO) {
                writeAtomically(routines, mergedIcons)
            }
            customIconsFlow.value = mergedIcons
        }
        Result.success(imported.size)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private suspend fun mutateRoutines(
        transform: suspend (List<Routine>) -> List<Routine>
    ): Result<Unit> =
        try {
            mutex.withLock {
                ensureLoadedLocked()
                val current = routinesFlow.value ?: emptyList()
                val updated = transform(current)
                val icons = customIconsFlow.value
                withContext(Dispatchers.IO) {
                    writeAtomically(updated, icons)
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

    private suspend fun mutateIcons(
        transform: suspend (List<CustomSketchIcon>) -> List<CustomSketchIcon>
    ): Result<Unit> = try {
        mutex.withLock {
            ensureLoadedLocked()
            val updatedIcons = transform(customIconsFlow.value)
            val routines = routinesFlow.value ?: emptyList()
            withContext(Dispatchers.IO) {
                writeAtomically(routines, updatedIcons)
            }
            customIconsFlow.value = updatedIcons
        }
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Failed saving local custom icons", e)
        Result.failure(e)
    }

    private fun loadInitialFromDisk(): RoutineBackupBundle {
        if (!storageFile.exists()) return RoutineBackupBundle(emptyList(), emptyList())
        return try {
            val content = storageFile.readText()
            if (content.isBlank()) {
                RoutineBackupBundle(emptyList(), emptyList())
            } else {
                val bundle = RoutineBackupCodec.decodeBundle(content, LOCAL_USER_ID)
                bundle.copy(routines = bundle.routines.sortedBy { it.sortOrder })
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not parse local routines file; starting fresh", e)
            RoutineBackupBundle(emptyList(), emptyList())
        }
    }

    private fun writeAtomically(routines: List<Routine>, customIcons: List<CustomSketchIcon>) {
        val json = RoutineBackupCodec.encode(routines, customIcons)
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
