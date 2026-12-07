package com.example.data

import java.util.UUID

data class BackupChildMergePlan(
    val mergedChildren: List<ChildProfile>,
    val childrenToCreate: List<ChildProfile>,
    val childrenToUpdate: List<ChildProfile>,
    val childIdsToDelete: List<String>
)

/**
 * Pure, deterministic planner shared by LocalRoutineRepository and RoutineRepository (Cloud)
 * so restoring a v1/v2 or v3 backup after multi-child initialization always preserves
 * Growing Tree progress and avoids leaving an untouched 0-star placeholder child selected.
 */
object BackupMergePlanner {

    private val VALID_ID_REGEX = Regex("^[a-zA-Z0-9_\\-]{1,64}$")

    fun isUntouchedDefaultChild(child: ChildProfile): Boolean =
        child.id == ChildProfile.DEFAULT_CHILD_ID &&
            child.name.trim().equals("Kiddo", ignoreCase = true) &&
            child.onTimeCompletions == 0 &&
            child.totalCompletions == 0

    fun planChildMerge(
        existingChildren: List<ChildProfile>,
        bundle: RoutineBackupBundle
    ): BackupChildMergePlan {
        val routineSumOnTime = bundle.routines
            .sumOf { it.onTimeCompletions.coerceAtLeast(0) }
            .coerceAtMost(100000)
        val routineSumTotal = bundle.routines
            .sumOf { it.totalCompletions.coerceAtLeast(0) }
            .coerceIn(routineSumOnTime, 100000)

        val normalizedImportedChildren = recoverZeroStarChildrenFromRoutines(
            importedChildren = bundle.children.map { child ->
                val safeId = child.id.trim().takeIf { VALID_ID_REGEX.matches(it) }
                    ?: "child_${UUID.randomUUID().toString().replace("-", "").take(12)}"
                val safeOnTime = child.onTimeCompletions.coerceIn(0, 100000)
                val safeTotal = child.totalCompletions.coerceIn(safeOnTime, 100000)
                child.copy(
                    id = safeId,
                    name = child.name.trim().ifBlank { "Kiddo" }.take(30),
                    avatarIconKey = child.avatarIconKey.trim().ifBlank { "star" }.take(40),
                    colorKey = child.colorKey.trim().ifBlank { "mint" }.take(30),
                    sortOrder = child.sortOrder.coerceIn(0, 20),
                    onTimeCompletions = safeOnTime,
                    totalCompletions = safeTotal
                )
            }.distinctBy { it.id },
            routines = bundle.routines,
            routineSumOnTime = routineSumOnTime,
            routineSumTotal = routineSumTotal
        )

        // Case 1: Legacy v1/v2 backup (no children array) — roll up routine totals onto primary child
        if (normalizedImportedChildren.isEmpty()) {
            if (existingChildren.isEmpty()) {
                val created = ChildProfile.defaultChild(
                    name = "Kiddo",
                    onTimeCompletions = routineSumOnTime,
                    totalCompletions = routineSumTotal
                )
                return BackupChildMergePlan(
                    mergedChildren = listOf(created),
                    childrenToCreate = listOf(created),
                    childrenToUpdate = emptyList(),
                    childIdsToDelete = emptyList()
                )
            }

            val sortedExisting = existingChildren.sortedBy { it.sortOrder }
            val target = sortedExisting.firstOrNull { it.id == ChildProfile.DEFAULT_CHILD_ID }
                ?: sortedExisting.first()
            val mergedTarget = mergeProgressMonotonically(
                existing = target,
                restoredOnTime = routineSumOnTime,
                restoredTotal = routineSumTotal
            )
            val updatedList = sortedExisting.map { if (it.id == target.id) mergedTarget else it }
            val changed = mergedTarget.onTimeCompletions != target.onTimeCompletions ||
                mergedTarget.totalCompletions != target.totalCompletions
            return BackupChildMergePlan(
                mergedChildren = updatedList,
                childrenToCreate = emptyList(),
                childrenToUpdate = if (changed) listOf(mergedTarget) else emptyList(),
                childIdsToDelete = emptyList()
            )
        }

        // Case 2: v3 backup with children array
        val existingById = existingChildren.associateBy { it.id }
        val importedIds = normalizedImportedChildren.map { it.id }.toSet()

        val replaceUntouchedDefault = existingChildren.size == 1 &&
            isUntouchedDefaultChild(existingChildren.first()) &&
            ChildProfile.DEFAULT_CHILD_ID !in importedIds

        val childIdsToDelete = if (replaceUntouchedDefault) {
            listOf(existingChildren.first().id)
        } else {
            emptyList()
        }

        val toCreate = mutableListOf<ChildProfile>()
        val toUpdate = mutableListOf<ChildProfile>()
        val resultById = linkedMapOf<String, ChildProfile>()

        existingChildren
            .filterNot { it.id in childIdsToDelete }
            .forEach { resultById[it.id] = it }

        for (imported in normalizedImportedChildren) {
            val existing = existingById[imported.id]
            if (existing != null && existing.id !in childIdsToDelete) {
                val merged = mergeProgressMonotonically(
                    existing = existing.copy(
                        name = imported.name,
                        avatarIconKey = imported.avatarIconKey,
                        colorKey = imported.colorKey,
                        sortOrder = imported.sortOrder
                    ),
                    restoredOnTime = imported.onTimeCompletions,
                    restoredTotal = imported.totalCompletions,
                    baselineOnTime = existing.onTimeCompletions,
                    baselineTotal = existing.totalCompletions
                )
                resultById[merged.id] = merged
                toUpdate.add(merged)
            } else {
                resultById[imported.id] = imported
                toCreate.add(imported)
            }
        }

        val mergedSorted = resultById.values
            .sortedBy { it.sortOrder }
            .take(20)
            .mapIndexed { idx, child -> child.copy(sortOrder = idx) }
        val finalOrderById = mergedSorted.associate { it.id to it.sortOrder }

        return BackupChildMergePlan(
            mergedChildren = mergedSorted,
            childrenToCreate = toCreate
                .filter { it.id in finalOrderById }
                .map { it.copy(sortOrder = finalOrderById.getValue(it.id)) },
            childrenToUpdate = toUpdate
                .filter { it.id in finalOrderById }
                .map { it.copy(sortOrder = finalOrderById.getValue(it.id)) },
            childIdsToDelete = childIdsToDelete
        )
    }

    /**
     * Computes monotonic (non-decreasing) child progress satisfying Firestore rules:
     * total >= baselineTotal, onTime >= baselineOnTime,
     * and (total - baselineTotal) >= (onTime - baselineOnTime).
     */
    fun mergeProgressMonotonically(
        existing: ChildProfile,
        restoredOnTime: Int,
        restoredTotal: Int,
        baselineOnTime: Int = existing.onTimeCompletions,
        baselineTotal: Int = existing.totalCompletions
    ): ChildProfile {
        val baseOn = baselineOnTime.coerceIn(0, 100000)
        val baseTot = baselineTotal.coerceIn(baseOn, 100000)
        val targetOn = maxOf(baseOn, restoredOnTime.coerceIn(0, 100000))
        val onDelta = (targetOn - baseOn).coerceAtLeast(0)
        val targetTot = maxOf(baseTot + onDelta, restoredTotal.coerceIn(targetOn, 100000))
            .coerceIn(targetOn, 100000)
        return existing.copy(
            onTimeCompletions = targetOn,
            totalCompletions = targetTot
        )
    }

    private fun recoverZeroStarChildrenFromRoutines(
        importedChildren: List<ChildProfile>,
        routines: List<Routine>,
        routineSumOnTime: Int,
        routineSumTotal: Int
    ): List<ChildProfile> {
        if (importedChildren.isEmpty()) return emptyList()
        val allZero = importedChildren.all { it.onTimeCompletions == 0 && it.totalCompletions == 0 }
        if (!allZero || routineSumTotal <= 0) return importedChildren

        val hasPerChildCounts = routines.any {
            it.childOnTimeCounts.values.any { c -> c > 0 } ||
                it.childTotalCounts.values.any { c -> c > 0 }
        }
        if (hasPerChildCounts) {
            return importedChildren.map { child ->
                val cOn = routines.sumOf { (it.childOnTimeCounts[child.id] ?: 0).coerceAtLeast(0) }
                    .coerceAtMost(100000)
                val cTot = routines.sumOf { (it.childTotalCounts[child.id] ?: 0).coerceAtLeast(0) }
                    .coerceIn(cOn, 100000)
                child.copy(onTimeCompletions = cOn, totalCompletions = cTot)
            }
        }

        val primaryIdx = importedChildren.indexOfFirst { it.id == ChildProfile.DEFAULT_CHILD_ID }
            .takeIf { it >= 0 } ?: 0
        return importedChildren.mapIndexed { idx, child ->
            if (idx == primaryIdx) {
                child.copy(
                    onTimeCompletions = routineSumOnTime,
                    totalCompletions = routineSumTotal
                )
            } else {
                child
            }
        }
    }
}
