package com.example.data

import android.content.Context
import android.util.Log
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/**
 * Coordinates one-time household bootstrap, seamless migration from legacy `/users/{uid}` cloud
 * collections or local-only storage, and 6-character invite code joining/leaving.
 */
internal class HouseholdSyncCoordinator(
    private val db: FirebaseFirestore,
    private val appContext: Context?
) {

    private val prefs by lazy {
        appContext?.applicationContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun getLastSyncedAtMillis(userId: String): Long? {
        val value = prefs?.getLong("$KEY_LAST_SYNCED_PREFIX$userId", -1L) ?: -1L
        return value.takeIf { it > 0L }
    }

    fun saveLastSyncedAtMillis(userId: String, timestampMillis: Long) {
        prefs?.edit()?.putLong("$KEY_LAST_SYNCED_PREFIX$userId", timestampMillis)?.apply()
    }

    fun getCachedHouseholdId(userId: String): String? =
        prefs?.getString("$KEY_HOUSEHOLD_ID_PREFIX$userId", null)?.takeIf { it.isNotBlank() }

    fun saveCachedHouseholdId(userId: String, householdId: String) {
        prefs?.edit()?.putString("$KEY_HOUSEHOLD_ID_PREFIX$userId", householdId)?.apply()
    }

    private sealed interface ServerDocResult {
        data class Found(val snapshot: DocumentSnapshot) : ServerDocResult
        data object Missing : ServerDocResult
        data class Failed(val error: Exception, val cached: DocumentSnapshot?) : ServerDocResult
    }

    private sealed interface ServerQueryResult {
        data class Found(val documents: List<DocumentSnapshot>) : ServerQueryResult
        data object Empty : ServerQueryResult
        data class Failed(val error: Exception, val cachedDocuments: List<DocumentSnapshot>) : ServerQueryResult
    }

    /**
     * Resolves or creates the signed-in user's active Household, migrating any legacy cloud
     * routines/icons or stranded local-only data so switching from Local Mode or updating the app
     * never loses routines or tree stars.
     *
     * Safety invariant: NEVER creates a brand-new household if server reads timed out or failed,
     * preventing split-household bugs across devices signed into the same account.
     */
    suspend fun ensureHouseholdReady(
        uid: String,
        displayName: String?
    ): String {
        val t0 = System.currentTimeMillis()
        val cleanName = FirestorePayloadCodec.sanitizeDisplayName(displayName)
        val userDocRef = db.collection("users").document(uid)
        val localCachedHh = getCachedHouseholdId(uid)

        SyncDiagnosticsLogger.info(
            category = SyncLogCategory.BOOTSTRAP,
            action = "ensure_household_start",
            message = "Resolving household (uid=${SyncDiagnosticsLogger.shortUid(uid)}, cachedHh=${localCachedHh ?: "none"})",
            path = userDocRef.path
        )

        // 1. Check /users/{uid} via Source.SERVER, preserving distinction between missing vs unreachable
        val userResult = getDocumentServerAware(userDocRef)
        val userSnap = when (userResult) {
            is ServerDocResult.Found -> userResult.snapshot
            is ServerDocResult.Missing -> null
            is ServerDocResult.Failed -> userResult.cached
        }
        val existingHouseholdId = userSnap?.getString("activeHouseholdId")?.takeIf { it.isNotBlank() }

        if (existingHouseholdId != null) {
            val hhRef = db.collection("households").document(existingHouseholdId)
            when (val hhResult = getDocumentServerAware(hhRef)) {
                is ServerDocResult.Found -> {
                    val members = (hhResult.snapshot.get("memberUids") as? List<*>)?.filterIsInstance<String>().orEmpty()
                    if (uid in members) {
                        saveCachedHouseholdId(uid, existingHouseholdId)
                        SyncDiagnosticsLogger.info(
                            category = SyncLogCategory.BOOTSTRAP,
                            action = "household_verified_server",
                            message = "Verified household $existingHouseholdId (${members.size} members)",
                            path = hhRef.path,
                            durationMs = System.currentTimeMillis() - t0
                        )
                        ensureAtLeastOneChildAndMigrateIfNeeded(uid, existingHouseholdId, members)
                        return existingHouseholdId
                    } else {
                        SyncDiagnosticsLogger.warn(
                            category = SyncLogCategory.BOOTSTRAP,
                            action = "household_membership_stale",
                            message = "UID not in memberUids of $existingHouseholdId; searching memberships",
                            path = hhRef.path
                        )
                    }
                }
                is ServerDocResult.Missing -> {
                    SyncDiagnosticsLogger.warn(
                        category = SyncLogCategory.BOOTSTRAP,
                        action = "household_missing_on_server",
                        message = "activeHouseholdId $existingHouseholdId no longer exists on server",
                        path = hhRef.path
                    )
                }
                is ServerDocResult.Failed -> {
                    val cachedMembers = (hhResult.cached?.get("memberUids") as? List<*>)?.filterIsInstance<String>().orEmpty()
                    SyncDiagnosticsLogger.warn(
                        category = SyncLogCategory.BOOTSTRAP,
                        action = "household_server_fallback_cache",
                        message = "Server lookup failed (${hhResult.error.message}); using cached household $existingHouseholdId",
                        path = hhRef.path,
                        errorCode = extractFirestoreCodeName(hhResult.error),
                        durationMs = System.currentTimeMillis() - t0
                    )
                    saveCachedHouseholdId(uid, existingHouseholdId)
                    if (cachedMembers.isNotEmpty() && uid in cachedMembers) {
                        ensureAtLeastOneChildAndMigrateIfNeeded(uid, existingHouseholdId, cachedMembers)
                    }
                    return existingHouseholdId
                }
            }
        }

        // 2. Check if this user is already a member of a household (e.g. second device or fresh install)
        val membershipResult = queryMemberHouseholdsServerAware(uid)
        val discoveredDoc = when (membershipResult) {
            is ServerQueryResult.Found -> membershipResult.documents.firstOrNull()
            is ServerQueryResult.Empty -> null
            is ServerQueryResult.Failed -> membershipResult.cachedDocuments.firstOrNull()
        }

        if (discoveredDoc != null && discoveredDoc.exists()) {
            val discoveredId = discoveredDoc.id
            val members = (discoveredDoc.get("memberUids") as? List<*>)?.filterIsInstance<String>()
                .orEmpty().ifEmpty { listOf(uid) }
            SyncDiagnosticsLogger.info(
                category = SyncLogCategory.BOOTSTRAP,
                action = "household_discovered",
                message = "Discovered existing household $discoveredId (${members.size} members)",
                path = "households/$discoveredId",
                durationMs = System.currentTimeMillis() - t0
            )
            runCatching {
                upsertUserProfile(uid, discoveredId, cleanName, userSnap?.exists() == true)
            }.onFailure { err ->
                SyncDiagnosticsLogger.warn(
                    category = SyncLogCategory.BOOTSTRAP,
                    action = "upsert_profile_deferred",
                    message = "Could not update /users/$uid right now: ${err.message}",
                    path = userDocRef.path,
                    errorCode = extractFirestoreCodeName(err)
                )
            }
            saveCachedHouseholdId(uid, discoveredId)
            ensureAtLeastOneChildAndMigrateIfNeeded(uid, discoveredId, members)
            return discoveredId
        }

        // SAFETY GUARD: Never create a brand-new household if either server read failed/timed out!
        val serverFailure = (userResult as? ServerDocResult.Failed)?.error
            ?: (membershipResult as? ServerQueryResult.Failed)?.error
        if (serverFailure != null) {
            if (localCachedHh != null) {
                SyncDiagnosticsLogger.warn(
                    category = SyncLogCategory.BOOTSTRAP,
                    action = "bootstrap_used_local_cache",
                    message = "Server unreachable (${serverFailure.message}); continuing with cached household $localCachedHh",
                    path = "households/$localCachedHh",
                    errorCode = extractFirestoreCodeName(serverFailure),
                    durationMs = System.currentTimeMillis() - t0
                )
                return localCachedHh
            }
            SyncDiagnosticsLogger.error(
                category = SyncLogCategory.BOOTSTRAP,
                action = "bootstrap_aborted_server_error",
                message = "Aborting fresh household creation because server lookup failed: ${serverFailure.message}",
                path = userDocRef.path,
                errorCode = extractFirestoreCodeName(serverFailure),
                durationMs = System.currentTimeMillis() - t0
            )
            throw serverFailure
        }

        // 3. Server affirmatively confirmed no profile/household exists -> create personal household
        SyncDiagnosticsLogger.info(
            category = SyncLogCategory.BOOTSTRAP,
            action = "creating_fresh_household",
            message = "Server confirmed first-time setup; creating personal household",
            path = "households"
        )
        return createFreshHousehold(
            uid = uid,
            cleanName = cleanName,
            userProfileExists = userSnap?.exists() == true,
            migrateExistingData = true
        )
    }

    suspend fun createFreshHousehold(
        uid: String,
        cleanName: String,
        userProfileExists: Boolean,
        migrateExistingData: Boolean
    ): String {
        val householdId = "hh_${UUID.randomUUID().toString().replace("-", "").take(14)}"
        val joinCode = FirestorePayloadCodec.generateJoinCode()
        val firstName = cleanName.substringBefore(" ").take(20).ifBlank { "Our" }
        val householdName = if (firstName == "Our" || firstName == "Parent") {
            "Our Family"
        } else {
            "$firstName's Family".take(40)
        }
        val members = listOf(uid)

        val migratedRoutines = mutableListOf<Routine>()
        val migratedIcons = mutableListOf<CustomSketchIcon>()
        val migratedChildren = mutableListOf<ChildProfile>()

        if (migrateExistingData) {
            val legacyRoutines = fetchLegacyRoutines(uid)
            val legacyIcons = fetchLegacyIcons(uid)
            if (legacyRoutines.isNotEmpty() || legacyIcons.isNotEmpty()) {
                migratedRoutines.addAll(legacyRoutines)
                migratedIcons.addAll(legacyIcons)
            }
            if (appContext != null && !hasMigratedLocalData(uid)) {
                val localBundle = LocalRoutineRepository.readLocalDataIfPresent(appContext)
                if (localBundle != null) {
                    val existingRoutineIds = migratedRoutines.map { it.id }.toSet()
                    val existingIconIds = migratedIcons.map { it.id }.toSet()
                    migratedRoutines.addAll(localBundle.routines.filter { it.id !in existingRoutineIds })
                    migratedIcons.addAll(localBundle.customIcons.filter { it.id !in existingIconIds })
                    migratedChildren.addAll(localBundle.children)
                }
            }
        }

        val initialChildren = if (migratedChildren.isNotEmpty()) {
            migratedChildren.take(20).mapIndexed { index, c ->
                c.copy(
                    id = sanitizeDocId(c.id, "child"),
                    householdId = householdId,
                    memberUids = members,
                    sortOrder = index
                )
            }
        } else {
            val sumOnTime = migratedRoutines.sumOf { it.onTimeCompletions.coerceAtLeast(0) }.coerceAtMost(100000)
            val sumTotal = migratedRoutines.sumOf { it.totalCompletions.coerceAtLeast(0) }.coerceIn(sumOnTime, 100000)
            listOf(
                ChildProfile.defaultChild(
                    householdId = householdId,
                    memberUids = members,
                    name = "Kiddo",
                    onTimeCompletions = sumOnTime,
                    totalCompletions = sumTotal
                )
            )
        }

        val preparedRoutines = migratedRoutines.take(100).mapIndexed { index, r ->
            r.copy(
                id = sanitizeDocId(r.id, "routine"),
                householdId = householdId,
                memberUids = members,
                userId = uid,
                sortOrder = index.coerceIn(0, 1000)
            )
        }
        val preparedIcons = migratedIcons.take(100).map { icon ->
            icon.copy(
                id = sanitizeDocId(icon.id, "drw", maxLen = 30),
                householdId = householdId,
                memberUids = members,
                userId = uid
            )
        }

        val hhRef = db.collection("households").document(householdId)
        val inviteRef = db.collection("householdInvites").document(joinCode)
        val userRef = db.collection("users").document(uid)

        val coreBatch = db.batch()
        coreBatch.set(
            hhRef,
            mapOf(
                "ownerId" to uid,
                "name" to householdName,
                "joinCode" to joinCode,
                "memberUids" to members,
                "memberNames" to mapOf(uid to cleanName),
                "proLiveSyncEnabled" to true,
                "childIds" to initialChildren.map { it.id },
                "routineIds" to preparedRoutines.map { it.id },
                "iconIds" to preparedIcons.map { it.id },
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        )
        coreBatch.set(
            inviteRef,
            mapOf(
                "householdId" to householdId,
                "ownerId" to uid,
                "householdName" to householdName,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        )
        if (userProfileExists) {
            coreBatch.update(
                userRef,
                mapOf(
                    "activeHouseholdId" to householdId,
                    "displayName" to cleanName,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
        } else {
            coreBatch.set(
                userRef,
                mapOf(
                    "userId" to uid,
                    "activeHouseholdId" to householdId,
                    "displayName" to cleanName,
                    "liveSyncEnabled" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
        }
        initialChildren.forEach { child ->
            coreBatch.set(
                hhRef.collection("children").document(child.id),
                FirestorePayloadCodec.buildChildCreatePayload(householdId, members, child)
            )
        }
        coreBatch.commit().await()

        // Commit migrated routines & icons in safe chunks
        if (preparedRoutines.isNotEmpty() || preparedIcons.isNotEmpty()) {
            val writeActions = mutableListOf<Pair<com.google.firebase.firestore.DocumentReference, Map<String, Any>>>()
            preparedRoutines.forEach { routine ->
                if (routine.title.isNotBlank() && routine.segments.isNotEmpty()) {
                    writeActions.add(
                        hhRef.collection("routines").document(routine.id) to
                            FirestorePayloadCodec.buildRoutineCreatePayload(
                                householdId = householdId,
                                memberUids = members,
                                uid = uid,
                                routine = routine,
                                preserveCompletions = true
                            )
                    )
                }
            }
            preparedIcons.forEach { icon ->
                if (icon.strokesData.isNotBlank()) {
                    writeActions.add(
                        hhRef.collection("customIcons").document(icon.id) to mapOf(
                            "householdId" to householdId,
                            "memberUids" to members,
                            "userId" to uid,
                            "label" to icon.label.trim().ifBlank { "My Drawing" }.take(30),
                            "strokesData" to icon.strokesData.take(SketchStrokeCodec.MAX_ENCODED_LENGTH),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }
            writeActions.chunked(350).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { (ref, data) -> batch.set(ref, data) }
                batch.commit().await()
            }
        }

        if (migrateExistingData) {
            markLocalDataMigrated(uid)
            markLegacyCloudMigrated(uid)
        }
        saveCachedHouseholdId(uid, householdId)
        return householdId
    }

    /**
     * Joins another caregiver's household via exact 6-character code and immediately propagates
     * updated `memberUids` across all registered children, routines, customIcons, and activeSessions.
     */
    suspend fun joinHouseholdByCode(
        uid: String,
        rawCode: String,
        displayName: String?
    ): Household {
        val code = FirestorePayloadCodec.normalizeJoinCode(rawCode)
        require(FirestorePayloadCodec.isValidJoinCode(code)) {
            "Enter the 6-character household code (letters and numbers)."
        }
        val cleanName = FirestorePayloadCodec.sanitizeDisplayName(displayName)

        val inviteSnap = try {
            withTimeout(SERVER_LOOKUP_TIMEOUT_MS) {
                db.collection("householdInvites").document(code).get(Source.SERVER).await()
            }
        } catch (e: TimeoutCancellationException) {
            throw IllegalStateException("Could not reach the cloud to verify that code. Check your internet connection.", e)
        }

        if (!inviteSnap.exists()) {
            throw IllegalArgumentException("No household found for code $code. Double-check the 6 characters.")
        }

        val targetHouseholdId = inviteSnap.getString("householdId")?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Invite code is missing household details.")

        val hhRef = db.collection("households").document(targetHouseholdId)
        val userRef = db.collection("users").document(uid)

        // Check if already a member
        val preCheck = runCatching {
            withTimeout(SERVER_LOOKUP_TIMEOUT_MS) { hhRef.get(Source.SERVER).await() }
        }.getOrNull()

        val alreadyMember = preCheck != null && preCheck.exists() &&
            ((preCheck.get("memberUids") as? List<*>)?.filterIsInstance<String>().orEmpty().contains(uid))

        if (!alreadyMember) {
            // Action 2 in firestore.rules: append self to memberUids & memberNames without prior read
            hhRef.update(
                mapOf(
                    "memberUids" to FieldValue.arrayUnion(uid),
                    "memberNames.$uid" to cleanName,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }

        // Now we are an authorized member — fetch the authoritative household doc
        val hhSnap = withTimeout(SERVER_LOOKUP_TIMEOUT_MS) {
            hhRef.get(Source.SERVER).await()
        }
        val household = hhSnap.toObject(
            Household::class.java,
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
        ) ?: throw IllegalStateException("Could not load household after joining.")

        val syncedMembers = household.memberUids.distinct()

        // Propagate memberUids to all registered children, routines, customIcons, and activeSessions
        // so the newly joined caregiver gets instant read/write access even if the owner is offline.
        val refsToSync = mutableListOf<com.google.firebase.firestore.DocumentReference>()
        household.childIds.forEach { cid ->
            refsToSync.add(hhRef.collection("children").document(cid))
            refsToSync.add(hhRef.collection("activeSessions").document(cid))
        }
        household.routineIds.forEach { rid ->
            refsToSync.add(hhRef.collection("routines").document(rid))
        }
        household.iconIds.forEach { iid ->
            refsToSync.add(hhRef.collection("customIcons").document(iid))
        }

        var propagatedOk = 0
        var propagatedSkipped = 0
        for (ref in refsToSync) {
            // Run individual resilient updates so a deleted/nonexistent activeSession doesn't abort the batch
            runCatching {
                ref.update(
                    mapOf(
                        "memberUids" to syncedMembers,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }.onSuccess {
                propagatedOk++
            }.onFailure { err ->
                propagatedSkipped++
                val code = extractFirestoreCodeName(err)
                if (code != FirebaseFirestoreException.Code.NOT_FOUND.name) {
                    SyncDiagnosticsLogger.warn(
                        category = SyncLogCategory.BOOTSTRAP,
                        action = "join_propagate_member_warn",
                        message = "Failed updating memberUids on ${ref.path}: ${err.message}",
                        path = ref.path,
                        errorCode = code
                    )
                }
            }
        }
        SyncDiagnosticsLogger.info(
            category = SyncLogCategory.BOOTSTRAP,
            action = "join_household_complete",
            message = "Joined $targetHouseholdId (${syncedMembers.size} members, propagated=$propagatedOk, skipped=$propagatedSkipped)",
            path = hhRef.path
        )

        // Point /users/{uid}.activeHouseholdId to the shared household
        val userSnap = getDocumentPreferServer(userRef)
        upsertUserProfile(uid, targetHouseholdId, cleanName, userSnap?.exists() == true)
        saveCachedHouseholdId(uid, targetHouseholdId)
        return household
    }

    suspend fun regenerateJoinCode(
        uid: String,
        household: Household
    ): String {
        val hhRef = db.collection("households").document(household.id)
        val serverHhSnap = runCatching {
            withTimeout(SERVER_LOOKUP_TIMEOUT_MS) { hhRef.get(Source.SERVER).await() }
        }.getOrNull()
        val currentJoinCode = serverHhSnap?.getString("joinCode")?.takeIf { FirestorePayloadCodec.isValidJoinCode(it) }
            ?: household.joinCode
        val currentName = serverHhSnap?.getString("name")?.takeIf { it.isNotBlank() }
            ?: household.name

        var lastError: Exception? = null
        repeat(5) { attempt ->
            val newCode = FirestorePayloadCodec.generateJoinCode()
            if (newCode == currentJoinCode) return@repeat
            val newInviteRef = db.collection("householdInvites").document(newCode)
            val batch = db.batch()
            batch.set(
                newInviteRef,
                mapOf(
                    "householdId" to household.id,
                    "ownerId" to household.ownerId.ifBlank { uid },
                    "householdName" to FirestorePayloadCodec.sanitizeHouseholdName(currentName),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.update(
                hhRef,
                mapOf(
                    "joinCode" to newCode,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            if (FirestorePayloadCodec.isValidJoinCode(currentJoinCode) && currentJoinCode != newCode) {
                batch.delete(db.collection("householdInvites").document(currentJoinCode))
            }
            try {
                batch.commit().await()
                return newCode
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                val code = extractFirestoreCodeName(e)
                val retryableCollision = code == FirebaseFirestoreException.Code.PERMISSION_DENIED.name ||
                    code == FirebaseFirestoreException.Code.ALREADY_EXISTS.name
                if (!retryableCollision || attempt == 4) {
                    throw e
                }
            }
        }
        throw lastError ?: IllegalStateException("Could not generate a unique household code.")
    }

    suspend fun leaveHouseholdAndCreatePersonal(
        uid: String,
        currentHousehold: Household,
        displayName: String?
    ): String {
        val hhRef = db.collection("households").document(currentHousehold.id)
        val authoritativeSnap = runCatching {
            withTimeout(SERVER_LOOKUP_TIMEOUT_MS) { hhRef.get(Source.SERVER).await() }
        }.getOrNull()
        val liveMembers = (authoritativeSnap?.get("memberUids") as? List<*>)
            ?.filterIsInstance<String>()
            ?.takeIf { it.isNotEmpty() }
            ?: currentHousehold.memberUids
        val liveNamesRaw = (authoritativeSnap?.get("memberNames") as? Map<*, *>)
            ?.entries
            ?.mapNotNull { (k, v) ->
                val key = k as? String
                val value = v as? String
                if (!key.isNullOrBlank() && !value.isNullOrBlank()) key to value else null
            }
            ?.toMap()
            ?.takeIf { it.isNotEmpty() }
            ?: currentHousehold.memberNames

        require(liveMembers.size > 1) {
            "You are the only member in this household."
        }
        val remainingMembers = liveMembers.filterNot { it == uid }
        require(remainingMembers.isNotEmpty()) {
            "You are the only member in this household."
        }
        val remainingNames = liveNamesRaw.filterKeys { it != uid }
            .ifEmpty { mapOf(remainingMembers.first() to "Caregiver") }

        // Gather existing subcollection documents containing our UID so we strip ourselves atomically
        // in the same batch as updating the household's memberUids.
        val subcollectionNames = listOf("children", "routines", "customIcons", "deleteRegister", "activeSessions")
        val existingDocRefs = mutableListOf<com.google.firebase.firestore.DocumentReference>()
        for (col in subcollectionNames) {
            val docs = runCatching {
                withTimeout(SERVER_LOOKUP_TIMEOUT_MS) {
                    hhRef.collection(col)
                        .whereArrayContains("memberUids", uid)
                        .get(Source.SERVER)
                        .await()
                        .documents
                }
            }.getOrDefault(emptyList())
            docs.forEach { doc -> existingDocRefs.add(doc.reference) }
        }

        val leaveBatch = db.batch()
        leaveBatch.update(
            hhRef,
            mapOf(
                "memberUids" to remainingMembers,
                "memberNames" to remainingNames,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        )
        // Firestore batch limit is 500 operations; reserve room for hhRef + up to 450 subcollection docs.
        // Remaining members also auto-reconcile any stragglers when household.memberUids updates.
        existingDocRefs.take(450).forEach { ref ->
            leaveBatch.update(
                ref,
                mapOf(
                    "memberUids" to remainingMembers,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
        }
        try {
            leaveBatch.commit().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Fallback: if a subcollection doc changed concurrently during the batch, at least update the
            // household doc immediately (which revokes subcollection access via firestore.rules).
            SyncDiagnosticsLogger.warn(
                category = SyncLogCategory.BOOTSTRAP,
                action = "leave_atomic_batch_fallback",
                message = "Atomic subcollection cleanup batch failed (${e.message}); falling back to household leave update",
                path = hhRef.path,
                errorCode = extractFirestoreCodeName(e)
            )
            hhRef.update(
                mapOf(
                    "memberUids" to remainingMembers,
                    "memberNames" to remainingNames,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }

        val cleanName = FirestorePayloadCodec.sanitizeDisplayName(displayName)
        return createFreshHousehold(
            uid = uid,
            cleanName = cleanName,
            userProfileExists = true,
            migrateExistingData = false
        )
    }

    /**
     * Propagates authoritative household `memberUids` to any subcollection documents (including
     * `deleteRegister` tombstones and `activeSessions`) whose `memberUids` list has drifted.
     */
    suspend fun propagateHouseholdMembersToSubcollections(
        householdId: String,
        uid: String,
        authoritativeMembers: List<String>
    ): Int {
        val targetSet = authoritativeMembers.distinct().toSet()
        if (targetSet.isEmpty() || uid !in targetSet) return 0
        val normalizedMembers = authoritativeMembers.distinct()
        val hhRef = db.collection("households").document(householdId)
        val collections = listOf("children", "routines", "customIcons", "deleteRegister", "activeSessions")
        val driftedRefs = mutableListOf<com.google.firebase.firestore.DocumentReference>()

        for (col in collections) {
            val docs = runCatching {
                withTimeout(SERVER_LOOKUP_TIMEOUT_MS) {
                    hhRef.collection(col)
                        .whereArrayContains("memberUids", uid)
                        .get(Source.SERVER)
                        .await()
                        .documents
                }
            }.getOrDefault(emptyList())
            docs.forEach { doc ->
                val docMembers = (doc.get("memberUids") as? List<*>)
                    ?.filterIsInstance<String>()
                    ?.toSet()
                    .orEmpty()
                if (docMembers != targetSet) {
                    driftedRefs.add(doc.reference)
                }
            }
        }

        if (driftedRefs.isEmpty()) return 0
        var updatedCount = 0
        driftedRefs.chunked(350).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { ref ->
                batch.update(
                    ref,
                    mapOf(
                        "memberUids" to normalizedMembers,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            runCatching { batch.commit().await() }
                .onSuccess { updatedCount += chunk.size }
                .onFailure {
                    // Resilient per-doc fallback if one doc was deleted mid-batch
                    chunk.forEach { ref ->
                        runCatching {
                            ref.update(
                                mapOf(
                                    "memberUids" to normalizedMembers,
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            ).await()
                        }.onSuccess { updatedCount++ }
                    }
                }
        }
        return updatedCount
    }

    private suspend fun ensureAtLeastOneChildAndMigrateIfNeeded(
        uid: String,
        householdId: String,
        members: List<String>
    ) {
        val hhRef = db.collection("households").document(householdId)
        val existingRoutines = runCatching {
            hhRef.collection("routines")
                .whereArrayContains("memberUids", uid)
                .get()
                .await()
                .toObjects(Routine::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        }.getOrNull()

        var effectiveRoutines: List<Routine> = existingRoutines.orEmpty()

        // One-time legacy cloud migration if household currently has 0 routines
        if (!hasMigratedLegacyCloud(uid)) {
            if (existingRoutines != null && existingRoutines.isEmpty()) {
                val legacyRoutines = fetchLegacyRoutines(uid)
                val legacyIcons = fetchLegacyIcons(uid)
                if (legacyRoutines.isNotEmpty() || legacyIcons.isNotEmpty()) {
                    migrateItemsIntoHousehold(uid, householdId, members, legacyRoutines, legacyIcons)
                    effectiveRoutines = legacyRoutines
                }
            }
            markLegacyCloudMigrated(uid)
        }

        val routineSumOnTime = effectiveRoutines
            .sumOf { it.onTimeCompletions.coerceAtLeast(0) }
            .coerceAtMost(100000)
        val routineSumTotal = effectiveRoutines
            .sumOf { it.totalCompletions.coerceAtLeast(0) }
            .coerceIn(routineSumOnTime, 100000)

        val childrenSnap = runCatching {
            hhRef.collection("children")
                .whereArrayContains("memberUids", uid)
                .get()
                .await()
        }.getOrNull()

        if (childrenSnap != null && childrenSnap.isEmpty) {
            val defaultChild = ChildProfile.defaultChild(
                householdId = householdId,
                memberUids = members,
                name = "Kiddo",
                onTimeCompletions = routineSumOnTime,
                totalCompletions = routineSumTotal
            )
            runCatching {
                val batch = db.batch()
                batch.set(
                    hhRef.collection("children").document(defaultChild.id),
                    FirestorePayloadCodec.buildChildCreatePayload(householdId, members, defaultChild)
                )
                batch.update(
                    hhRef,
                    mapOf(
                        "childIds" to FieldValue.arrayUnion(defaultChild.id),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.commit().await()
            }
        } else if (childrenSnap != null && routineSumTotal > 0) {
            // Self-heal households where multi-child init previously created a 0-star default child
            // while existing/migrated routines still hold historical Growing Tree completions.
            val existingChildren = childrenSnap.toObjects(
                ChildProfile::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            val allZero = existingChildren.isNotEmpty() &&
                existingChildren.all { it.onTimeCompletions == 0 && it.totalCompletions == 0 }
            if (allZero) {
                val primary = existingChildren.firstOrNull { it.id == ChildProfile.DEFAULT_CHILD_ID }
                    ?: existingChildren.minByOrNull { it.sortOrder }
                if (primary != null && primary.id.isNotBlank()) {
                    val healed = BackupMergePlanner.mergeProgressMonotonically(
                        existing = primary,
                        restoredOnTime = routineSumOnTime,
                        restoredTotal = routineSumTotal
                    )
                    runCatching {
                        hhRef.collection("children").document(primary.id)
                            .update(FirestorePayloadCodec.buildChildRestorePayload(healed))
                            .await()
                    }
                }
            }
        }
    }

    private suspend fun migrateItemsIntoHousehold(
        uid: String,
        householdId: String,
        members: List<String>,
        routines: List<Routine>,
        icons: List<CustomSketchIcon>
    ) {
        val hhRef = db.collection("households").document(householdId)
        val newRoutineIds = mutableListOf<String>()
        val newIconIds = mutableListOf<String>()
        val batch = db.batch()
        routines.take(100).forEachIndexed { idx, routine ->
            if (routine.title.isNotBlank() && routine.segments.isNotEmpty()) {
                val docId = sanitizeDocId(routine.id, "routine")
                newRoutineIds.add(docId)
                batch.set(
                    hhRef.collection("routines").document(docId),
                    FirestorePayloadCodec.buildRoutineCreatePayload(
                        householdId = householdId,
                        memberUids = members,
                        uid = uid,
                        routine = routine.copy(sortOrder = idx),
                        preserveCompletions = true
                    )
                )
            }
        }
        icons.take(100).forEach { icon ->
            if (icon.strokesData.isNotBlank()) {
                val docId = sanitizeDocId(icon.id, "drw", maxLen = 30)
                newIconIds.add(docId)
                batch.set(
                    hhRef.collection("customIcons").document(docId),
                    mapOf(
                        "householdId" to householdId,
                        "memberUids" to members,
                        "userId" to uid,
                        "label" to icon.label.trim().ifBlank { "My Drawing" }.take(30),
                        "strokesData" to icon.strokesData.take(SketchStrokeCodec.MAX_ENCODED_LENGTH),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
        }
        val hhUpdates = mutableMapOf<String, Any>("updatedAt" to FieldValue.serverTimestamp())
        if (newRoutineIds.isNotEmpty()) {
            hhUpdates["routineIds"] = FieldValue.arrayUnion(*newRoutineIds.toTypedArray())
        }
        if (newIconIds.isNotEmpty()) {
            hhUpdates["iconIds"] = FieldValue.arrayUnion(*newIconIds.toTypedArray())
        }
        batch.update(hhRef, hhUpdates)
        runCatching { batch.commit().await() }
    }

    private suspend fun upsertUserProfile(
        uid: String,
        householdId: String,
        cleanName: String,
        exists: Boolean
    ) {
        val userRef = db.collection("users").document(uid)
        if (exists) {
            userRef.update(
                mapOf(
                    "activeHouseholdId" to householdId,
                    "displayName" to cleanName,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } else {
            userRef.set(
                mapOf(
                    "userId" to uid,
                    "activeHouseholdId" to householdId,
                    "displayName" to cleanName,
                    "liveSyncEnabled" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    private suspend fun fetchLegacyRoutines(uid: String): List<Routine> = runCatching {
        val snap = withTimeoutOrNull(SERVER_LOOKUP_TIMEOUT_MS) {
            db.collection("users").document(uid).collection("routines").get().await()
        } ?: return emptyList()
        snap.toObjects(Routine::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .sortedBy { it.sortOrder }
    }.getOrElse { emptyList() }

    private suspend fun fetchLegacyIcons(uid: String): List<CustomSketchIcon> = runCatching {
        val snap = withTimeoutOrNull(SERVER_LOOKUP_TIMEOUT_MS) {
            db.collection("users").document(uid).collection("customIcons").get().await()
        } ?: return emptyList()
        snap.toObjects(CustomSketchIcon::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
    }.getOrElse { emptyList() }

    private suspend fun getDocumentServerAware(
        docRef: com.google.firebase.firestore.DocumentReference
    ): ServerDocResult {
        return try {
            val snap = withTimeout(SERVER_LOOKUP_TIMEOUT_MS) {
                docRef.get(Source.SERVER).await()
            }
            if (snap.exists()) ServerDocResult.Found(snap) else ServerDocResult.Missing
        } catch (e: CancellationException) {
            if (e !is TimeoutCancellationException) throw e
            val cached = runCatching { docRef.get(Source.CACHE).await() }.getOrNull()
            ServerDocResult.Failed(
                IllegalStateException("Timed out reading ${docRef.path} from server (${SERVER_LOOKUP_TIMEOUT_MS}ms)", e),
                cached
            )
        } catch (e: Exception) {
            Log.d(TAG, "Server read failed for ${docRef.path}: ${e.message}")
            val cached = runCatching { docRef.get(Source.CACHE).await() }.getOrNull()
            ServerDocResult.Failed(e, cached)
        }
    }

    private suspend fun queryMemberHouseholdsServerAware(uid: String): ServerQueryResult {
        val query = db.collection("households").whereArrayContains("memberUids", uid)
        return try {
            val snap = withTimeout(SERVER_LOOKUP_TIMEOUT_MS) {
                query.get(Source.SERVER).await()
            }
            if (snap.documents.isNotEmpty()) {
                ServerQueryResult.Found(snap.documents)
            } else {
                ServerQueryResult.Empty
            }
        } catch (e: CancellationException) {
            if (e !is TimeoutCancellationException) throw e
            val cached = runCatching { query.get(Source.CACHE).await().documents }.getOrDefault(emptyList())
            ServerQueryResult.Failed(
                IllegalStateException("Timed out querying households from server (${SERVER_LOOKUP_TIMEOUT_MS}ms)", e),
                cached
            )
        } catch (e: Exception) {
            Log.d(TAG, "Server household membership query failed: ${e.message}")
            val cached = runCatching { query.get(Source.CACHE).await().documents }.getOrDefault(emptyList())
            ServerQueryResult.Failed(e, cached)
        }
    }

    private suspend fun getDocumentPreferServer(
        docRef: com.google.firebase.firestore.DocumentReference
    ): DocumentSnapshot? {
        return when (val res = getDocumentServerAware(docRef)) {
            is ServerDocResult.Found -> res.snapshot
            is ServerDocResult.Missing -> null
            is ServerDocResult.Failed -> res.cached
        }
    }

    private fun extractFirestoreCodeName(error: Throwable): String? =
        generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
            ?.code
            ?.name

    private fun sanitizeDocId(raw: String, prefix: String, maxLen: Int = 64): String {
        val trimmed = raw.trim()
        return if (trimmed.matches(Regex("^[a-zA-Z0-9_\\-]{1,$maxLen}$"))) {
            trimmed
        } else {
            "${prefix}_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        }
    }

    private fun hasMigratedLocalData(uid: String): Boolean =
        prefs?.getBoolean("$KEY_LOCAL_MIGRATED_PREFIX$uid", false) == true

    private fun markLocalDataMigrated(uid: String) {
        prefs?.edit()?.putBoolean("$KEY_LOCAL_MIGRATED_PREFIX$uid", true)?.apply()
    }

    private fun hasMigratedLegacyCloud(uid: String): Boolean =
        prefs?.getBoolean("$KEY_LEGACY_MIGRATED_PREFIX$uid", false) == true

    private fun markLegacyCloudMigrated(uid: String) {
        prefs?.edit()?.putBoolean("$KEY_LEGACY_MIGRATED_PREFIX$uid", true)?.apply()
    }

    private companion object {
        const val TAG = "HouseholdSyncCoord"
        const val PREFS_NAME = "rootines_cloud_sync_meta"
        const val KEY_LAST_SYNCED_PREFIX = "last_synced_"
        const val KEY_HOUSEHOLD_ID_PREFIX = "household_id_"
        const val KEY_LOCAL_MIGRATED_PREFIX = "local_migrated_"
        const val KEY_LEGACY_MIGRATED_PREFIX = "legacy_migrated_"
        const val SERVER_LOOKUP_TIMEOUT_MS = 8_000L
    }
}
