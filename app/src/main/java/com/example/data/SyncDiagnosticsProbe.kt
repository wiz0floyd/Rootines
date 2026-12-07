package com.example.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.BuildConfig
import com.example.R
import com.example.timer.LiveTimerSyncBridge
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

/**
 * Runs an 8-step active diagnostic self-test against live Firebase Auth and Cloud Firestore
 * (using Source.SERVER reads and a safe, rule-compliant updatedAt write probe on /users/{uid})
 * to pinpoint the exact layer failing on a physical device.
 */
internal class SyncDiagnosticsProbe(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val appContext: Context?
) {

    suspend fun run(
        expectedUserId: String,
        activeHouseholdId: String?,
        liveSyncEnabled: Boolean,
        listenerSummary: String,
        cachedPendingWrites: Int,
        lastSyncedAtMillis: Long?
    ): SyncCheckReport {
        val startedAt = System.currentTimeMillis()
        val steps = mutableListOf<SyncProbeStep>()
        val dbId = runCatching {
            appContext?.applicationContext?.getString(R.string.firestore_database_id)
        }.getOrNull() ?: "unknown"
        val deviceId = runCatching {
            appContext?.let { LiveTimerSyncBridge.getOrCreateDeviceId(it) }
        }.getOrNull() ?: "unknown"

        val currentUser = auth.currentUser
        val env = linkedMapOf(
            "App Version" to "${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})",
            "Firestore Database" to dbId,
            "Device ID" to deviceId,
            "Auth UID" to SyncDiagnosticsLogger.shortUid(currentUser?.uid),
            "Account" to SyncDiagnosticsLogger.maskEmail(currentUser?.email),
            "Active Household" to (activeHouseholdId ?: "none"),
            "Pro Live Sync" to if (liveSyncEnabled) "enabled" else "disabled",
            "Pending Writes" to cachedPendingWrites.toString(),
            "Last Synced" to (lastSyncedAtMillis?.toString() ?: "never")
        )

        SyncDiagnosticsLogger.info(
            category = SyncLogCategory.PROBE,
            action = "sync_check_start",
            message = "Starting 8-step Sync Check (db=$dbId, hh=${activeHouseholdId ?: "none"})"
        )

        // 1. Device Network & Internet Validation
        steps.add(probeNetwork())

        // 2. Firebase Auth Session & Token Health
        val authStep = probeAuth(expectedUserId)
        steps.add(authStep)

        // 3. Firestore Configuration Check
        steps.add(
            SyncProbeStep(
                id = "config",
                title = "Firestore Configuration",
                status = if (dbId.isNotBlank() && dbId != "unknown" && dbId != "(default)") {
                    SyncProbeStatus.PASS
                } else {
                    SyncProbeStatus.FAIL
                },
                summary = if (dbId != "unknown") "Named DB: $dbId" else "Missing firestore_database_id resource",
                detail = "appId=${BuildConfig.APPLICATION_ID}, deviceId=$deviceId"
            )
        )

        val uid = currentUser?.uid
        if (uid.isNullOrBlank()) {
            val report = finalizeReport(startedAt, env, steps)
            return report
        }

        // 4. User Profile Server Read (/users/{uid})
        val (userStep, resolvedHhId, userDocExists) = probeUserProfile(uid, activeHouseholdId)
        steps.add(userStep)
        if (!resolvedHhId.isNullOrBlank()) {
            env["Resolved Household"] = resolvedHhId
        }

        // 5. Household & Membership Server Read
        val hhIdToCheck = resolvedHhId ?: activeHouseholdId
        val (hhStep, memberCount) = probeHousehold(uid, hhIdToCheck)
        steps.add(hhStep)
        if (memberCount != null) {
            env["Household Members"] = memberCount.toString()
        }

        // 6. Subcollection Server Reads (children, routines, customIcons, activeSessions)
        steps.add(probeSubcollections(uid, hhIdToCheck))

        // 7. Authenticated Server Write Probe (safe updatedAt touch on /users/{uid})
        steps.add(probeServerWrite(uid, userDocExists))

        // 8. Real-Time Listener & Live Timer Health
        steps.add(
            SyncProbeStep(
                id = "listeners",
                title = "Real-Time Listeners & Live Sync",
                status = if (listenerSummary.contains("ERR", ignoreCase = true)) {
                    SyncProbeStatus.WARN
                } else {
                    SyncProbeStatus.PASS
                },
                summary = if (liveSyncEnabled) "Live Sync ON · $listenerSummary" else "Live Sync OFF · $listenerSummary",
                detail = "Pending local write tasks: $cachedPendingWrites"
            )
        )

        return finalizeReport(startedAt, env, steps)
    }

    private fun probeNetwork(): SyncProbeStep {
        val t0 = System.currentTimeMillis()
        val cm = appContext?.applicationContext?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) {
            return SyncProbeStep(
                id = "network",
                title = "Device Network",
                status = SyncProbeStatus.WARN,
                summary = "ConnectivityManager unavailable",
                durationMs = System.currentTimeMillis() - t0
            )
        }
        return runCatching {
            val active = cm.activeNetwork
            val caps = active?.let { cm.getNetworkCapabilities(it) }
            val hasInternet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            val isValidated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            val transport = when {
                caps == null -> "none"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                else -> "Other"
            }
            val status = when {
                hasInternet && isValidated -> SyncProbeStatus.PASS
                hasInternet -> SyncProbeStatus.WARN
                else -> SyncProbeStatus.FAIL
            }
            SyncProbeStep(
                id = "network",
                title = "Device Network",
                status = status,
                summary = when (status) {
                    SyncProbeStatus.PASS -> "Online via $transport (internet validated)"
                    SyncProbeStatus.WARN -> "Connected via $transport (internet not yet validated)"
                    SyncProbeStatus.FAIL -> "No active internet network detected"
                },
                detail = "transport=$transport, hasInternet=$hasInternet, validated=$isValidated",
                durationMs = System.currentTimeMillis() - t0
            )
        }.getOrElse { err ->
            SyncProbeStep(
                id = "network",
                title = "Device Network",
                status = SyncProbeStatus.WARN,
                summary = "Network check error: ${err.message}",
                durationMs = System.currentTimeMillis() - t0
            )
        }
    }

    private suspend fun probeAuth(expectedUserId: String): SyncProbeStep {
        val t0 = System.currentTimeMillis()
        val user = auth.currentUser
        if (user == null) {
            return SyncProbeStep(
                id = "auth",
                title = "Firebase Auth Session",
                status = SyncProbeStatus.FAIL,
                summary = "No signed-in Firebase user",
                detail = "expectedUid=${SyncDiagnosticsLogger.shortUid(expectedUserId)}",
                durationMs = System.currentTimeMillis() - t0
            )
        }
        if (expectedUserId.isNotBlank() && user.uid != expectedUserId) {
            return SyncProbeStep(
                id = "auth",
                title = "Firebase Auth Session",
                status = SyncProbeStatus.FAIL,
                summary = "Signed-in UID mismatch",
                detail = "active=${SyncDiagnosticsLogger.shortUid(user.uid)}, expected=${SyncDiagnosticsLogger.shortUid(expectedUserId)}",
                durationMs = System.currentTimeMillis() - t0
            )
        }
        return try {
            val tokenResult = withTimeout(PROBE_TIMEOUT_MS) {
                user.getIdToken(false).await()
            }
            val providers = user.providerData.mapNotNull { it.providerId }.joinToString(",")
            val hasToken = !tokenResult.token.isNullOrBlank()
            SyncProbeStep(
                id = "auth",
                title = "Firebase Auth Session",
                status = if (hasToken) SyncProbeStatus.PASS else SyncProbeStatus.FAIL,
                summary = if (hasToken) {
                    "Signed in (${SyncDiagnosticsLogger.shortUid(user.uid)}) · token valid"
                } else {
                    "Auth token returned empty"
                },
                detail = "providers=$providers, emailVerified=${user.isEmailVerified}",
                durationMs = System.currentTimeMillis() - t0
            )
        } catch (e: CancellationException) {
            if (e !is TimeoutCancellationException) throw e
            SyncProbeStep(
                id = "auth",
                title = "Firebase Auth Session",
                status = SyncProbeStatus.FAIL,
                summary = "Auth token check timed out after ${PROBE_TIMEOUT_MS}ms",
                durationMs = System.currentTimeMillis() - t0
            )
        } catch (e: Exception) {
            SyncProbeStep(
                id = "auth",
                title = "Firebase Auth Session",
                status = SyncProbeStatus.FAIL,
                summary = "Auth token error: ${e.message ?: e::class.java.simpleName}",
                detail = e::class.java.name,
                durationMs = System.currentTimeMillis() - t0
            )
        }
    }

    private suspend fun probeUserProfile(
        uid: String,
        activeHouseholdId: String?
    ): Triple<SyncProbeStep, String?, Boolean> {
        val t0 = System.currentTimeMillis()
        val path = "users/$uid"
        return try {
            val snap = withTimeout(PROBE_TIMEOUT_MS) {
                db.collection("users").document(uid).get(Source.SERVER).await()
            }
            val duration = System.currentTimeMillis() - t0
            if (!snap.exists()) {
                Triple(
                    SyncProbeStep(
                        id = "user_profile",
                        title = "User Profile Server Read",
                        status = SyncProbeStatus.WARN,
                        summary = "Server reachable, but /users/{uid} does not exist yet",
                        detail = "path=$path, localActiveHousehold=${activeHouseholdId ?: "none"}",
                        durationMs = duration
                    ),
                    null,
                    false
                )
            } else {
                val remoteHh = snap.getString("activeHouseholdId")
                val liveFlag = snap.getBoolean("liveSyncEnabled")
                val mismatch = !activeHouseholdId.isNullOrBlank() && remoteHh != activeHouseholdId
                Triple(
                    SyncProbeStep(
                        id = "user_profile",
                        title = "User Profile Server Read",
                        status = if (mismatch) SyncProbeStatus.WARN else SyncProbeStatus.PASS,
                        summary = if (mismatch) {
                            "Profile household ($remoteHh) differs from local ($activeHouseholdId)"
                        } else {
                            "Server OK · activeHouseholdId=${remoteHh ?: "missing"}"
                        },
                        detail = "path=$path, liveSyncEnabled=$liveFlag, fromCache=${snap.metadata.isFromCache}",
                        durationMs = duration
                    ),
                    remoteHh,
                    true
                )
            }
        } catch (e: CancellationException) {
            if (e !is TimeoutCancellationException) throw e
            Triple(
                SyncProbeStep(
                    id = "user_profile",
                    title = "User Profile Server Read",
                    status = SyncProbeStatus.FAIL,
                    summary = "Server read timed out (${PROBE_TIMEOUT_MS}ms)",
                    detail = "path=$path",
                    durationMs = System.currentTimeMillis() - t0
                ),
                null,
                false
            )
        } catch (e: Exception) {
            val code = extractCode(e)
            Triple(
                SyncProbeStep(
                    id = "user_profile",
                    title = "User Profile Server Read",
                    status = SyncProbeStatus.FAIL,
                    summary = "Failed (${code ?: e::class.java.simpleName}): ${e.message ?: "unknown"}",
                    detail = "path=$path",
                    durationMs = System.currentTimeMillis() - t0
                ),
                null,
                false
            )
        }
    }

    private suspend fun probeHousehold(
        uid: String,
        householdId: String?
    ): Pair<SyncProbeStep, Int?> {
        val t0 = System.currentTimeMillis()
        if (householdId.isNullOrBlank()) {
            return SyncProbeStep(
                id = "household",
                title = "Household & Membership",
                status = SyncProbeStatus.FAIL,
                summary = "No activeHouseholdId resolved to inspect",
                durationMs = System.currentTimeMillis() - t0
            ) to null
        }
        val path = "households/$householdId"
        return try {
            val snap = withTimeout(PROBE_TIMEOUT_MS) {
                db.collection("households").document(householdId).get(Source.SERVER).await()
            }
            val duration = System.currentTimeMillis() - t0
            if (!snap.exists()) {
                SyncProbeStep(
                    id = "household",
                    title = "Household & Membership",
                    status = SyncProbeStatus.FAIL,
                    summary = "Household document does not exist on server",
                    detail = "path=$path",
                    durationMs = duration
                ) to null
            } else {
                val members = (snap.get("memberUids") as? List<*>)?.filterIsInstance<String>().orEmpty()
                val isMember = uid in members
                val joinCode = snap.getString("joinCode").orEmpty()
                val routineIds = (snap.get("routineIds") as? List<*>)?.size ?: 0
                val childIds = (snap.get("childIds") as? List<*>)?.size ?: 0
                SyncProbeStep(
                    id = "household",
                    title = "Household & Membership",
                    status = if (isMember) SyncProbeStatus.PASS else SyncProbeStatus.FAIL,
                    summary = if (isMember) {
                        "Member verified (${members.size} caregiver${if (members.size == 1) "" else "s"}, code=$joinCode)"
                    } else {
                        "Current UID is NOT in household.memberUids!"
                    },
                    detail = "path=$path, registryChildIds=$childIds, registryRoutineIds=$routineIds",
                    durationMs = duration
                ) to members.size
            }
        } catch (e: CancellationException) {
            if (e !is TimeoutCancellationException) throw e
            SyncProbeStep(
                id = "household",
                title = "Household & Membership",
                status = SyncProbeStatus.FAIL,
                summary = "Server read timed out (${PROBE_TIMEOUT_MS}ms)",
                detail = "path=$path",
                durationMs = System.currentTimeMillis() - t0
            ) to null
        } catch (e: Exception) {
            val code = extractCode(e)
            SyncProbeStep(
                id = "household",
                title = "Household & Membership",
                status = SyncProbeStatus.FAIL,
                summary = "Failed (${code ?: e::class.java.simpleName}): ${e.message ?: "unknown"}",
                detail = "path=$path",
                durationMs = System.currentTimeMillis() - t0
            ) to null
        }
    }

    private suspend fun probeSubcollections(uid: String, householdId: String?): SyncProbeStep {
        val t0 = System.currentTimeMillis()
        if (householdId.isNullOrBlank()) {
            return SyncProbeStep(
                id = "subcollections",
                title = "Subcollection Server Reads",
                status = SyncProbeStatus.FAIL,
                summary = "Skipped — no household ID available",
                durationMs = System.currentTimeMillis() - t0
            )
        }
        val hhRef = db.collection("households").document(householdId)
        val collections = listOf("children", "routines", "customIcons", "deleteRegister", "activeSessions")
        val results = mutableListOf<String>()
        val failures = mutableListOf<String>()

        for (col in collections) {
            try {
                val snap = withTimeout(PROBE_TIMEOUT_MS) {
                    hhRef.collection(col)
                        .whereArrayContains("memberUids", uid)
                        .get(Source.SERVER)
                        .await()
                }
                val extra = if (col == "activeSessions" && !snap.isEmpty) {
                    val revSummary = snap.documents.joinToString(",") { d ->
                        "${d.id}:st=${d.getString("status")}:rev=${d.getLong("revision")}"
                    }
                    " ($revSummary)"
                } else ""
                results.add("$col=${snap.size()}$extra")
            } catch (e: CancellationException) {
                if (e !is TimeoutCancellationException) throw e
                failures.add("$col=TIMEOUT")
            } catch (e: Exception) {
                val code = extractCode(e) ?: e::class.java.simpleName
                failures.add("$col=$code(${e.message?.take(60) ?: ""})")
            }
        }
        val duration = System.currentTimeMillis() - t0
        return if (failures.isEmpty()) {
            SyncProbeStep(
                id = "subcollections",
                title = "Subcollection Server Reads",
                status = SyncProbeStatus.PASS,
                summary = results.joinToString(" · "),
                detail = "All 5 household subcollections (including Cloud Delete Register) readable via Source.SERVER",
                durationMs = duration
            )
        } else {
            SyncProbeStep(
                id = "subcollections",
                title = "Subcollection Server Reads",
                status = SyncProbeStatus.FAIL,
                summary = "Failed: ${failures.joinToString("; ")}",
                detail = "OK: ${results.joinToString(", ").ifBlank { "none" }}",
                durationMs = duration
            )
        }
    }

    private suspend fun probeServerWrite(uid: String, userDocExists: Boolean): SyncProbeStep {
        val t0 = System.currentTimeMillis()
        if (!userDocExists) {
            return SyncProbeStep(
                id = "write_probe",
                title = "Server Write Round-Trip",
                status = SyncProbeStatus.WARN,
                summary = "Skipped — /users/{uid} not yet created on server",
                durationMs = System.currentTimeMillis() - t0
            )
        }
        val path = "users/$uid"
        return try {
            withTimeout(PROBE_TIMEOUT_MS) {
                db.collection("users").document(uid)
                    .update("updatedAt", FieldValue.serverTimestamp())
                    .await()
            }
            val duration = System.currentTimeMillis() - t0
            SyncProbeStep(
                id = "write_probe",
                title = "Server Write Round-Trip",
                status = SyncProbeStatus.PASS,
                summary = "Server accepted authenticated write in ${duration}ms",
                detail = "Updated $path.updatedAt via FieldValue.serverTimestamp()",
                durationMs = duration
            )
        } catch (e: CancellationException) {
            if (e !is TimeoutCancellationException) throw e
            SyncProbeStep(
                id = "write_probe",
                title = "Server Write Round-Trip",
                status = SyncProbeStatus.FAIL,
                summary = "Write probe timed out (${PROBE_TIMEOUT_MS}ms) — Firestore server not acknowledging writes",
                detail = "path=$path",
                durationMs = System.currentTimeMillis() - t0
            )
        } catch (e: Exception) {
            val code = extractCode(e)
            SyncProbeStep(
                id = "write_probe",
                title = "Server Write Round-Trip",
                status = SyncProbeStatus.FAIL,
                summary = "Write rejected (${code ?: e::class.java.simpleName}): ${e.message ?: "unknown"}",
                detail = "path=$path",
                durationMs = System.currentTimeMillis() - t0
            )
        }
    }

    private fun finalizeReport(
        startedAt: Long,
        env: Map<String, String>,
        steps: List<SyncProbeStep>
    ): SyncCheckReport {
        val overall = when {
            steps.any { it.status == SyncProbeStatus.FAIL } -> SyncProbeStatus.FAIL
            steps.any { it.status == SyncProbeStatus.WARN } -> SyncProbeStatus.WARN
            else -> SyncProbeStatus.PASS
        }
        val report = SyncCheckReport(
            checkedAtMillis = System.currentTimeMillis(),
            overallStatus = overall,
            environment = env,
            steps = steps
        )
        SyncDiagnosticsLogger.setLatestReport(report)
        val totalMs = System.currentTimeMillis() - startedAt
        val failList = steps.filter { it.status == SyncProbeStatus.FAIL }.joinToString(", ") { "${it.id}:${it.summary}" }
        when (overall) {
            SyncProbeStatus.PASS -> SyncDiagnosticsLogger.info(
                category = SyncLogCategory.PROBE,
                action = "sync_check_done",
                message = "Sync Check PASSED (${steps.size} checks)",
                durationMs = totalMs
            )
            SyncProbeStatus.WARN -> SyncDiagnosticsLogger.warn(
                category = SyncLogCategory.PROBE,
                action = "sync_check_done",
                message = "Sync Check WARN (${steps.count { it.status == SyncProbeStatus.WARN }} warnings)",
                durationMs = totalMs
            )
            SyncProbeStatus.FAIL -> SyncDiagnosticsLogger.error(
                category = SyncLogCategory.PROBE,
                action = "sync_check_done",
                message = "Sync Check FAILED: $failList",
                durationMs = totalMs
            )
        }
        return report
    }

    private fun extractCode(error: Throwable): String? =
        generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
            ?.code
            ?.name

    private companion object {
        const val PROBE_TIMEOUT_MS = 8_000L
    }
}
