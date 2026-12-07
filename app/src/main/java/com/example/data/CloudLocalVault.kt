package com.example.data

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Explicit tombstone record representing an intentional user delete that was either:
 * - Received from the household's Cloud Delete Register (`/households/{hhId}/deleteRegister`), or
 * - Issued locally by the user and queued for upload to the Cloud Delete Register (`pendingCloudSync = true`).
 */
data class LocalTombstone(
    val entityType: String,
    val entityId: String,
    val deletedAtEpochMillis: Long,
    val deletedByUid: String = "",
    val pendingCloudSync: Boolean = false
) {
    val entryId: String
        get() = CloudDeleteEntry.entryId(entityType, entityId)
}

/**
 * Durable on-device mirror of a signed-in user's children, routines, custom drawings, progress,
 * pending local mutations, and explicit delete tombstones.
 *
 * Ensures a bad, empty, partial, or stale cloud sync can never erase local data.
 */
data class CloudVaultSnapshot(
    val householdId: String = "",
    val children: List<ChildProfile> = emptyList(),
    val routines: List<Routine> = emptyList(),
    val customIcons: List<CustomSketchIcon> = emptyList(),
    val tombstones: Map<String, LocalTombstone> = emptyMap(),
    val pendingChildUpserts: Set<String> = emptySet(),
    val pendingRoutineUpserts: Set<String> = emptySet(),
    val pendingIconUpserts: Set<String> = emptySet(),
    val updatedAtMillis: Long = 0L
) {
    val hasAnyContent: Boolean
        get() = children.isNotEmpty() || routines.isNotEmpty() || customIcons.isNotEmpty()

    fun isExplicitlyDeleted(entityType: String, entityId: String): Boolean =
        CloudDeleteEntry.entryId(entityType, entityId) in tombstones
}

/**
 * Atomic file-backed durable vault for Cloud Mode, isolated per signed-in Firebase UID and household.
 */
class CloudLocalVault(
    private val storageFile: File?,
    private val legacyUserStorageFile: File? = null
) {
    constructor(context: Context?, userId: String, householdId: String? = null) : this(
        storageFile = context?.applicationContext?.filesDir?.let { dir ->
            val safeUid = sanitizeFileToken(userId, "default")
            val cleanHh = householdId?.trim().orEmpty()
            if (cleanHh.isNotEmpty()) {
                val safeHh = sanitizeFileToken(cleanHh, "hh")
                File(dir, "${FILE_PREFIX}${safeUid}_${safeHh}.json")
            } else {
                File(dir, "${FILE_PREFIX}${safeUid}.json")
            }
        },
        legacyUserStorageFile = context?.applicationContext?.filesDir?.let { dir ->
            val safeUid = sanitizeFileToken(userId, "default")
            if (!householdId.isNullOrBlank()) {
                File(dir, "${FILE_PREFIX}${safeUid}.json")
            } else {
                null
            }
        }
    )

    fun load(targetUserId: String, expectedHouseholdId: String? = null): CloudVaultSnapshot {
        val file = storageFile ?: return CloudVaultSnapshot(householdId = expectedHouseholdId.orEmpty())
        val expectedHh = expectedHouseholdId?.trim().orEmpty()
        val candidateFile = when {
            file.exists() -> file
            legacyUserStorageFile != null && legacyUserStorageFile.exists() -> legacyUserStorageFile
            else -> return CloudVaultSnapshot(householdId = expectedHh)
        }
        return try {
            val raw = candidateFile.readText()
            if (raw.isBlank()) {
                CloudVaultSnapshot(householdId = expectedHh)
            } else {
                val decoded = decode(raw, targetUserId)
                // Strictly refuse to load a vault belonging to a DIFFERENT household!
                if (expectedHh.isNotEmpty() && decoded.householdId.isNotEmpty() && decoded.householdId != expectedHh) {
                    CloudVaultSnapshot(householdId = expectedHh)
                } else {
                    if (expectedHh.isNotEmpty() && decoded.householdId.isEmpty()) {
                        decoded.copy(householdId = expectedHh)
                    } else {
                        decoded
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to decode cloud vault file; starting with empty vault", e)
            CloudVaultSnapshot(householdId = expectedHh)
        }
    }

    fun save(snapshot: CloudVaultSnapshot) {
        val file = storageFile ?: return
        try {
            val parent = file.parentFile
            if (parent != null && !parent.exists()) {
                parent.mkdirs()
            }
            val encoded = encode(snapshot.copy(updatedAtMillis = System.currentTimeMillis()))
            val tmpFile = File(file.parentFile, "${file.name}.tmp")
            tmpFile.writeText(encoded)
            if (!tmpFile.renameTo(file)) {
                file.writeText(encoded)
                tmpFile.delete()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to persist cloud vault file", e)
        }
    }

    companion object {
        private const val TAG = "CloudLocalVault"
        private const val VAULT_VERSION = 1
        private const val FILE_PREFIX = "rootines_cloud_vault_"

        private fun sanitizeFileToken(raw: String, fallback: String): String =
            raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(64).ifBlank { fallback }

        fun encode(snapshot: CloudVaultSnapshot): String {
            val root = JSONObject().apply {
                put("version", VAULT_VERSION)
                put("householdId", snapshot.householdId)
                put("updatedAtMillis", snapshot.updatedAtMillis)
                put("children", JSONArray().apply {
                    snapshot.children.forEach { put(RoutineBackupCodec.encodeChildToJson(it)) }
                })
                put("routines", JSONArray().apply {
                    snapshot.routines.forEach { put(RoutineBackupCodec.encodeRoutineToJson(it)) }
                })
                put("customIcons", JSONArray().apply {
                    snapshot.customIcons.forEach { put(RoutineBackupCodec.encodeCustomIconToJson(it)) }
                })
                put("tombstones", JSONArray().apply {
                    snapshot.tombstones.values.forEach { t ->
                        put(JSONObject().apply {
                            put("entityType", t.entityType)
                            put("entityId", t.entityId)
                            put("deletedAtEpochMillis", t.deletedAtEpochMillis)
                            put("deletedByUid", t.deletedByUid)
                            put("pendingCloudSync", t.pendingCloudSync)
                        })
                    }
                })
                put("pendingChildUpserts", JSONArray().apply {
                    snapshot.pendingChildUpserts.forEach { put(it) }
                })
                put("pendingRoutineUpserts", JSONArray().apply {
                    snapshot.pendingRoutineUpserts.forEach { put(it) }
                })
                put("pendingIconUpserts", JSONArray().apply {
                    snapshot.pendingIconUpserts.forEach { put(it) }
                })
            }
            return root.toString()
        }

        fun decode(raw: String, targetUserId: String): CloudVaultSnapshot {
            val root = JSONObject(raw)
            val householdId = root.optString("householdId", "").trim()
            val updatedAtMillis = root.optLong("updatedAtMillis", 0L)

            val children = mutableListOf<ChildProfile>()
            val childrenArr = root.optJSONArray("children")
            if (childrenArr != null) {
                for (i in 0 until minOf(childrenArr.length(), 40)) {
                    val obj = childrenArr.optJSONObject(i) ?: continue
                    RoutineBackupCodec.decodeChildFromJson(obj, fallbackOrder = i)?.let {
                        children.add(it.copy(householdId = householdId))
                    }
                }
            }

            val routines = mutableListOf<Routine>()
            val routinesArr = root.optJSONArray("routines")
            if (routinesArr != null) {
                for (i in 0 until minOf(routinesArr.length(), 200)) {
                    val obj = routinesArr.optJSONObject(i) ?: continue
                    val r = RoutineBackupCodec.decodeRoutineFromJson(obj, targetUserId, fallbackOrder = i)
                    if (r.id.isNotBlank() && r.title.isNotBlank() && r.segments.isNotEmpty()) {
                        routines.add(r.copy(householdId = householdId))
                    }
                }
            }

            val icons = mutableListOf<CustomSketchIcon>()
            val iconsArr = root.optJSONArray("customIcons")
            if (iconsArr != null) {
                for (i in 0 until minOf(iconsArr.length(), 200)) {
                    val obj = iconsArr.optJSONObject(i) ?: continue
                    RoutineBackupCodec.decodeCustomIconFromJson(obj, targetUserId)?.let {
                        icons.add(it.copy(householdId = householdId))
                    }
                }
            }

            val tombstones = linkedMapOf<String, LocalTombstone>()
            val tombstonesArr = root.optJSONArray("tombstones")
            if (tombstonesArr != null) {
                for (i in 0 until tombstonesArr.length()) {
                    val obj = tombstonesArr.optJSONObject(i) ?: continue
                    val type = obj.optString("entityType", "").trim()
                    val entityId = obj.optString("entityId", "").trim()
                    if (type in VALID_ENTITY_TYPES && entityId.isNotEmpty()) {
                        val t = LocalTombstone(
                            entityType = type,
                            entityId = entityId,
                            deletedAtEpochMillis = obj.optLong("deletedAtEpochMillis", 0L).coerceAtLeast(0L),
                            deletedByUid = obj.optString("deletedByUid", "").trim(),
                            pendingCloudSync = obj.optBoolean("pendingCloudSync", false)
                        )
                        tombstones[t.entryId] = t
                    }
                }
            }

            return CloudVaultSnapshot(
                householdId = householdId,
                children = children.distinctBy { it.id }
                    .sortedWith(compareBy<ChildProfile> { it.sortOrder }.thenBy { it.name.lowercase() }),
                routines = routines.distinctBy { it.id }
                    .sortedWith(compareBy<Routine> { it.sortOrder }.thenBy { it.title.lowercase() }),
                customIcons = icons.distinctBy { it.id },
                tombstones = tombstones,
                pendingChildUpserts = decodeStringSet(root.optJSONArray("pendingChildUpserts")),
                pendingRoutineUpserts = decodeStringSet(root.optJSONArray("pendingRoutineUpserts")),
                pendingIconUpserts = decodeStringSet(root.optJSONArray("pendingIconUpserts")),
                updatedAtMillis = updatedAtMillis
            )
        }

        private fun decodeStringSet(arr: JSONArray?): Set<String> {
            if (arr == null) return emptySet()
            val out = linkedSetOf<String>()
            for (i in 0 until arr.length()) {
                val value = arr.optString(i, "").trim()
                if (value.isNotEmpty()) out.add(value)
            }
            return out
        }

        private val VALID_ENTITY_TYPES = setOf(
            CloudDeleteEntry.TYPE_CHILD,
            CloudDeleteEntry.TYPE_ROUTINE,
            CloudDeleteEntry.TYPE_ICON
        )
    }
}
