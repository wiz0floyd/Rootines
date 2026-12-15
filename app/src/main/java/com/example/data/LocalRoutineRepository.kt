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
 * Supports multiple child profiles, per-child Growing Trees, routines, and custom drawn icons.
 */
class LocalRoutineRepository(
    context: Context
) : RoutineStore {

    private val storageFile = File(context.applicationContext.filesDir, FILE_NAME)
    private val mutex = Mutex()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loadedFromDisk = false

    private val childrenFlow = MutableStateFlow<List<ChildProfile>?>(null)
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
        val bundle = withContext(Dispatchers.IO) { loadInitialFromDisk(storageFile) }
        val resolvedChildren = if (bundle.children.isNotEmpty()) {
            bundle.children.sortedBy { it.sortOrder }
        } else {
            val totalOnTime = bundle.routines.sumOf { it.onTimeCompletions }
            val totalRuns = bundle.routines.sumOf { it.totalCompletions }
            listOf(
                ChildProfile.defaultChild(
                    name = "Kiddo",
                    onTimeCompletions = totalOnTime,
                    totalCompletions = totalRuns
                )
            )
        }
        childrenFlow.value = resolvedChildren
        routinesFlow.value = bundle.routines
        customIconsFlow.value = bundle.customIcons
        loadedFromDisk = true
    }

    override fun observeChildren(userId: String): Flow<List<ChildProfile>> =
        childrenFlow.filterNotNull()

    override fun observeRoutines(userId: String): Flow<List<Routine>> =
        routinesFlow.filterNotNull()

    override fun observeCustomIcons(userId: String): Flow<List<CustomSketchIcon>> =
        customIconsFlow.asStateFlow()

    override suspend fun ensureHouseholdReady(userId: String, displayName: String?): Result<Unit> =
        try {
            mutex.withLock { ensureLoadedLocked() }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    override suspend fun seedSampleRoutinesIfEmpty(userId: String): Result<Unit> =
        mutateState { children, routines, icons ->
            val fileExists = withContext(Dispatchers.IO) { storageFile.exists() }
            if (routines.isNotEmpty() || fileExists) {
                return@mutateState Triple(children, routines, icons)
            }
            val nextChildren = children.ifEmpty { listOf(ChildProfile.defaultChild(name = "Kiddo")) }
            val seeded = listOf(
                DefaultRoutines.morningPreschool(LOCAL_USER_ID).copy(id = "local_morning_preschool"),
                DefaultRoutines.bedtimeRoutine(LOCAL_USER_ID).copy(id = "local_bedtime_routine")
            )
            Triple(nextChildren, seeded, icons)
        }

    override suspend fun createChild(userId: String, child: ChildProfile): Result<String> {
        val cleanName = child.name.trim().take(30)
        if (cleanName.isEmpty()) {
            return Result.failure(IllegalArgumentException("Child name cannot be blank."))
        }
        val newId = "child_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val res = mutateState { children, routines, icons ->
            val created = child.copy(
                id = newId,
                name = cleanName,
                avatarIconKey = child.avatarIconKey.ifBlank { "star" },
                colorKey = child.colorKey.ifBlank { "mint" },
                sortOrder = children.size.coerceAtMost(20),
                onTimeCompletions = 0,
                totalCompletions = 0
            )
            Triple((children + created).sortedBy { it.sortOrder }, routines, icons)
        }
        return res.map { newId }
    }

    override suspend fun updateChild(userId: String, child: ChildProfile): Result<Unit> {
        val cleanName = child.name.trim().take(30)
        if (child.id.isBlank() || cleanName.isEmpty()) {
            return Result.failure(IllegalArgumentException("Invalid child profile."))
        }
        return mutateState { children, routines, icons ->
            val updated = children.map { existing ->
                if (existing.id == child.id) {
                    existing.copy(
                        name = cleanName,
                        avatarIconKey = child.avatarIconKey.ifBlank { existing.avatarIconKey },
                        colorKey = child.colorKey.ifBlank { existing.colorKey },
                        sortOrder = child.sortOrder.coerceIn(0, 20)
                    )
                } else {
                    existing
                }
            }.sortedBy { it.sortOrder }
            Triple(updated, routines, icons)
        }
    }

    override suspend fun adjustChildStars(
        userId: String,
        childId: String,
        newOnTimeCompletions: Int,
        newTotalCompletions: Int,
        reasonKey: String,
        actorName: String
    ): Result<ChildProfile> {
        if (childId.isBlank()) {
            return Result.failure(IllegalArgumentException("Child ID is required."))
        }
        var updatedChild: ChildProfile? = null
        val res = mutateState { children, routines, icons ->
            val nextChildren = children.map { existing ->
                if (existing.id == childId) {
                    val safeOn = newOnTimeCompletions.coerceIn(0, 100_000)
                    val safeTot = newTotalCompletions.coerceIn(safeOn, 100_000)
                    val delta = safeOn - existing.onTimeCompletions
                    val nextRev = (existing.progressRevision + 1L).coerceIn(1L, 100_000_000L)
                    val entry = com.example.domain.StarAdjustmentEntry(
                        timestampEpochMillis = System.currentTimeMillis(),
                        deltaStars = delta,
                        resultingStars = safeOn,
                        reasonKey = reasonKey,
                        actorName = actorName
                    )
                    val nextHistory = com.example.domain.StarAdjustmentCodec.prepend(
                        existing = existing.starAdjustmentHistory,
                        entry = entry
                    )
                    existing.copy(
                        onTimeCompletions = safeOn,
                        totalCompletions = safeTot,
                        progressRevision = nextRev,
                        starAdjustmentHistory = nextHistory
                    ).also { updatedChild = it }
                } else {
                    existing
                }
            }
            if (updatedChild == null) {
                throw IllegalArgumentException("Child profile not found.")
            }
            Triple(nextChildren, routines, icons)
        }
        return res.map { checkNotNull(updatedChild) }
    }

    override suspend fun deleteChild(userId: String, childId: String): Result<Unit> =
        mutateState { children, routines, icons ->
            if (children.size <= 1) {
                throw IllegalStateException("Keep at least one child profile in Rootines.")
            }
            val nextChildren = children.filterNot { it.id == childId }
            val nextRoutines = routines.map { routine ->
                if (childId in routine.assignedChildIds) {
                    routine.copy(assignedChildIds = routine.assignedChildIds.filterNot { it == childId })
                } else {
                    routine
                }
            }
            Triple(nextChildren, nextRoutines, icons)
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
            iconKey = routine.resolvedIconKey(),
            targetDays = ScheduleDays.normalize(routine.targetDays),
            startReminderEnabled = routine.startReminderEnabled,
            startReminderMinutesBefore = routine.startReminderMinutesBefore.coerceIn(
                Routine.USE_DEFAULT_REMINDER_MINUTES,
                120
            ),
            assignedChildIds = routine.assignedChildIds.distinct().take(20),
            onTimeCompletions = 0,
            totalCompletions = 0,
            lastCompletedOnTime = false
        )
        val res = mutateState { children, routines, icons ->
            Triple(children, (routines + toAdd).sortedBy { it.sortOrder }, icons)
        }
        return res.map { newId }
    }

    override suspend fun updateRoutine(userId: String, routine: Routine): Result<Unit> {
        val title = routine.title.trim().take(60)
        if (routine.id.isBlank() || title.isEmpty() || routine.segments.isEmpty()) {
            return Result.failure(IllegalArgumentException("Invalid routine update payload."))
        }
        return mutateState { children, routines, icons ->
            val nextRoutines = routines.map { existing ->
                if (existing.id == routine.id) {
                    existing.copy(
                        title = title,
                        iconKey = routine.resolvedIconKey(),
                        themeKey = routine.themeKey,
                        targetTimeEnabled = routine.targetTimeEnabled,
                        targetHour = routine.targetHour.coerceIn(0, 23),
                        targetMinute = routine.targetMinute.coerceIn(0, 59),
                        targetDays = ScheduleDays.normalize(routine.targetDays),
                        startReminderEnabled = routine.startReminderEnabled,
                        startReminderMinutesBefore = routine.startReminderMinutesBefore.coerceIn(
                            Routine.USE_DEFAULT_REMINDER_MINUTES,
                            120
                        ),
                        sortOrder = routine.sortOrder.coerceIn(0, 1000),
                        oneTime = routine.oneTime,
                        assignedChildIds = routine.assignedChildIds.distinct().take(20),
                        segments = routine.segments.take(25)
                    )
                } else {
                    existing
                }
            }.sortedBy { it.sortOrder }
            Triple(children, nextRoutines, icons)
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
        return mutateState { children, routines, icons ->
            val nextRoutines = routines.map { existing ->
                val nextOrder = orderById[existing.id]
                if (nextOrder != null) existing.copy(sortOrder = nextOrder) else existing
            }.sortedBy { it.sortOrder }
            Triple(children, nextRoutines, icons)
        }
    }

    override suspend fun recordRoutineCompletion(
        userId: String,
        routineId: String,
        finishedOnTime: Boolean,
        childId: String?
    ): Result<Unit> = mutateState { children, routines, icons ->
        val resolvedChildId = childId?.takeIf { id -> children.any { it.id == id } }
            ?: children.firstOrNull()?.id

        val nextChildren = children.map { child ->
            if (child.id == resolvedChildId) {
                child.copy(
                    onTimeCompletions = child.onTimeCompletions + if (finishedOnTime) 1 else 0,
                    totalCompletions = child.totalCompletions + 1
                )
            } else {
                child
            }
        }
        val nextRoutines = routines.map { existing ->
            if (existing.id == routineId) {
                val updatedChildOnTime = existing.childOnTimeCounts.toMutableMap()
                val updatedChildTotal = existing.childTotalCounts.toMutableMap()
                if (resolvedChildId != null) {
                    updatedChildTotal[resolvedChildId] = (updatedChildTotal[resolvedChildId] ?: 0) + 1
                    if (finishedOnTime) {
                        updatedChildOnTime[resolvedChildId] = (updatedChildOnTime[resolvedChildId] ?: 0) + 1
                    }
                }
                existing.copy(
                    onTimeCompletions = existing.onTimeCompletions + if (finishedOnTime) 1 else 0,
                    totalCompletions = existing.totalCompletions + 1,
                    lastCompletedOnTime = finishedOnTime,
                    childOnTimeCounts = updatedChildOnTime,
                    childTotalCounts = updatedChildTotal
                )
            } else {
                existing
            }
        }
        Triple(nextChildren, nextRoutines, icons)
    }

    override suspend fun deleteRoutine(userId: String, routineId: String): Result<Unit> =
        mutateState { children, routines, icons ->
            Triple(children, routines.filterNot { it.id == routineId }, icons)
        }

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
        return mutateState { children, routines, icons ->
            Triple(children, routines, listOf(saved) + icons.filterNot { it.id == docId })
        }.map { saved }
    }

    override suspend fun deleteCustomIcon(userId: String, iconId: String): Result<Unit> =
        mutateState { children, routines, icons ->
            Triple(children, routines, icons.filterNot { it.id == iconId })
        }

    override suspend fun exportBackupJson(userId: String): Result<String> = try {
        val (children, routines, icons) = mutex.withLock {
            ensureLoadedLocked()
            Triple(
                childrenFlow.value ?: emptyList(),
                routinesFlow.value ?: emptyList(),
                customIconsFlow.value
            )
        }
        Result.success(RoutineBackupCodec.encode(routines, icons, children))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    override suspend fun importBackupJson(userId: String, json: String): Result<Int> = try {
        val bundle = RoutineBackupCodec.decodeBundle(json, LOCAL_USER_ID)
        val sortedImported = bundle.routines.sortedBy { it.sortOrder }
        mutex.withLock {
            ensureLoadedLocked()
            val childPlan = BackupMergePlanner.planChildMerge(
                existingChildren = childrenFlow.value.orEmpty(),
                bundle = bundle
            )
            val mergedChildren = childPlan.mergedChildren
            val existingRoutinesById = routinesFlow.value.orEmpty().associateBy { it.id }
            val mergedRoutinesMap = linkedMapOf<String, Routine>()
            routinesFlow.value.orEmpty().forEach { mergedRoutinesMap[it.id] = it }
            for (imported in sortedImported) {
                val existing = existingRoutinesById[imported.id]
                mergedRoutinesMap[imported.id] = if (existing != null) {
                    NonDestructiveSyncMerger.mergeRoutineProgressMonotonically(
                        local = existing,
                        cloud = imported,
                        useLocalMetadata = false
                    ).first
                } else {
                    imported
                }
            }
            val mergedRoutines = mergedRoutinesMap.values.sortedBy { it.sortOrder }
            val mergedIcons = (bundle.customIcons + customIconsFlow.value).distinctBy { it.id }
            withContext(Dispatchers.IO) {
                writeAtomically(mergedChildren, mergedRoutines, mergedIcons)
            }
            childrenFlow.value = mergedChildren
            routinesFlow.value = mergedRoutines
            customIconsFlow.value = mergedIcons
        }
        Result.success(sortedImported.size)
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
            val children = childrenFlow.value ?: emptyList()
            val routines = routinesFlow.value ?: emptyList()
            withContext(Dispatchers.IO) {
                writeAtomically(children, routines, mergedIcons)
            }
            customIconsFlow.value = mergedIcons
        }
        Result.success(imported.size)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private suspend fun mutateState(
        transform: suspend (List<ChildProfile>, List<Routine>, List<CustomSketchIcon>) -> Triple<List<ChildProfile>, List<Routine>, List<CustomSketchIcon>>
    ): Result<Unit> = try {
        mutex.withLock {
            ensureLoadedLocked()
            val (nextChildren, nextRoutines, nextIcons) = transform(
                childrenFlow.value ?: emptyList(),
                routinesFlow.value ?: emptyList(),
                customIconsFlow.value
            )
            withContext(Dispatchers.IO) {
                writeAtomically(nextChildren, nextRoutines, nextIcons)
            }
            childrenFlow.value = nextChildren
            routinesFlow.value = nextRoutines
            customIconsFlow.value = nextIcons
        }
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Failed saving local routines", e)
        Result.failure(e)
    }

    private fun writeAtomically(
        children: List<ChildProfile>,
        routines: List<Routine>,
        customIcons: List<CustomSketchIcon>
    ) {
        val json = RoutineBackupCodec.encode(routines, customIcons, children)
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

        /**
         * Returns a lightweight modification signature for `rootines_local_data.json` so Cloud Mode
         * can detect newly created Local-Mode data and absorb it non-destructively on sign-in.
         */
        fun getLocalFileSignature(context: Context): String? {
            val file = File(context.applicationContext.filesDir, FILE_NAME)
            if (!file.exists() || file.length() <= 0L) return null
            return "${file.lastModified()}:${file.length()}"
        }

        /**
         * Reads any locally created data so Cloud Mode can migrate it automatically on first sign-in.
         */
        fun readLocalDataIfPresent(context: Context): RoutineBackupBundle? {
            val file = File(context.applicationContext.filesDir, FILE_NAME)
            if (!file.exists()) return null
            val bundle = loadInitialFromDisk(file)
            return if (bundle.routines.isEmpty() && bundle.customIcons.isEmpty() && bundle.children.isEmpty()) {
                null
            } else {
                bundle
            }
        }

        private fun loadInitialFromDisk(file: File): RoutineBackupBundle {
            if (!file.exists()) return RoutineBackupBundle(emptyList(), emptyList(), emptyList())
            return try {
                val content = file.readText()
                if (content.isBlank()) {
                    RoutineBackupBundle(emptyList(), emptyList(), emptyList())
                } else {
                    val bundle = RoutineBackupCodec.decodeBundle(content, LOCAL_USER_ID)
                    bundle.copy(
                        routines = bundle.routines.sortedBy { it.sortOrder },
                        children = bundle.children.sortedBy { it.sortOrder }
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Could not parse local routines file; starting fresh", e)
                RoutineBackupBundle(emptyList(), emptyList(), emptyList())
            }
        }
    }
}
