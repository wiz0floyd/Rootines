package com.example.data

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.example.BuildConfig
import com.example.R
import com.example.timer.LiveTimerSyncBridge
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

internal data class AppSigningInfo(
    val sha1: String = "unavailable",
    val sha256: String = "unavailable",
    val installer: String = "unknown"
)

internal data class FirebaseMetadata(
    val projectId: String = "unavailable",
    val applicationId: String = "unavailable",
    val maskedApiKey: String = "unavailable",
    val gcmSenderId: String = "unavailable"
)

/**
 * Runs a 10-step active diagnostic self-test against live Firebase Auth, direct Firestore REST
 * (HTTPS), Cloud Firestore SDK (gRPC Source.SERVER reads + safe updatedAt write probe), and
 * self-process Firestore SDK logcat capture to pinpoint the exact layer failing on a physical device.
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
        runCatching { FirebaseFirestore.setLoggingEnabled(true) }

        val steps = mutableListOf<SyncProbeStep>()
        val dbId = runCatching {
            appContext?.applicationContext?.getString(R.string.firestore_database_id)
        }.getOrNull() ?: "unknown"
        val deviceId = runCatching {
            appContext?.let { LiveTimerSyncBridge.getOrCreateDeviceId(it) }
        }.getOrNull() ?: "unknown"
        val firebaseMeta = readFirebaseMetadata()
        val signingInfo = readAppSigningInfo(appContext)

        val currentUser = auth.currentUser
        val env = linkedMapOf(
            "App Version" to "${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})",
            "Installer" to signingInfo.installer,
            "APK SHA-1" to signingInfo.sha1,
            "Firebase Project" to firebaseMeta.projectId,
            "Firebase App ID" to firebaseMeta.applicationId,
            "Firebase API Key" to firebaseMeta.maskedApiKey,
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
            message = "Starting 10-step Sync Check (project=${firebaseMeta.projectId}, db=$dbId, hh=${activeHouseholdId ?: "none"})"
        )

        // 1. Device Network & Internet Validation
        steps.add(probeNetwork())

        // 2. Firebase Auth Session & Live Token Refresh (getIdToken(true))
        val (authStep, idToken) = probeAuth(expectedUserId)
        steps.add(authStep)

        // 3. Firebase & APK Configuration Check
        val configHealthy = dbId.isNotBlank() && dbId != "unknown" && dbId != "(default)" &&
            firebaseMeta.projectId != "unavailable" && firebaseMeta.projectId != "missing"
        steps.add(
            SyncProbeStep(
                id = "config",
                title = "Firebase & APK Configuration",
                status = if (configHealthy) SyncProbeStatus.PASS else SyncProbeStatus.FAIL,
                summary = "project=${firebaseMeta.projectId} · db=$dbId",
                detail = "appId=${BuildConfig.APPLICATION_ID}, installer=${signingInfo.installer}, sha1=${signingInfo.sha1}, gmpAppId=${firebaseMeta.applicationId}"
            )
        )

        val uid = currentUser?.uid
        if (uid.isNullOrBlank()) {
            val logcatLines = captureFirestoreLogcatTail()
            steps.add(buildLogcatStep(logcatLines))
            return finalizeReport(startedAt, env, steps, logcatLines)
        }

        // 4. Direct Firestore REST API (HTTPS) — isolates backend/AppCheck/DB/auth issues from SDK gRPC transport
        steps.add(
            probeFirestoreRestApi(
                projectId = firebaseMeta.projectId,
                dbId = dbId,
                uid = uid,
                idToken = idToken
            )
        )

        // 5. User Profile Server Read via Firestore SDK (/users/{uid})
        val (userStep, resolvedHhId, userDocExists) = probeUserProfile(uid, activeHouseholdId)
        steps.add(userStep)
        if (!resolvedHhId.isNullOrBlank()) {
            env["Resolved Household"] = resolvedHhId
        }

        // 6. Household & Membership Server Read via Firestore SDK
        val hhIdToCheck = resolvedHhId ?: activeHouseholdId
        val (hhStep, memberCount) = probeHousehold(uid, hhIdToCheck)
        steps.add(hhStep)
        if (memberCount != null) {
            env["Household Members"] = memberCount.toString()
        }

        // 7. Subcollection Server Reads via Firestore SDK
        steps.add(probeSubcollections(uid, hhIdToCheck))

        // 8. Authenticated Server Write Probe (safe updatedAt touch on /users/{uid})
        steps.add(probeServerWrite(uid, userDocExists))

        // 9. Real-Time Listener & Live Timer Health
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

        // 10. Capture self-process Firestore SDK logcat tail (exposes hidden WatchStream / gRPC Status)
        val logcatLines = captureFirestoreLogcatTail()
        steps.add(buildLogcatStep(logcatLines))

        return finalizeReport(startedAt, env, steps, logcatLines)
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
            val hasVpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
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
                detail = "transport=$transport, hasInternet=$hasInternet, validated=$isValidated, vpn=$hasVpn",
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

    private suspend fun probeAuth(expectedUserId: String): Pair<SyncProbeStep, String?> {
        val t0 = System.currentTimeMillis()
        val user = auth.currentUser
        if (user == null) {
            return SyncProbeStep(
                id = "auth",
                title = "Firebase Auth & Token Refresh",
                status = SyncProbeStatus.FAIL,
                summary = "No signed-in Firebase user",
                detail = "expectedUid=${SyncDiagnosticsLogger.shortUid(expectedUserId)}",
                durationMs = System.currentTimeMillis() - t0
            ) to null
        }
        if (expectedUserId.isNotBlank() && user.uid != expectedUserId) {
            return SyncProbeStep(
                id = "auth",
                title = "Firebase Auth & Token Refresh",
                status = SyncProbeStatus.FAIL,
                summary = "Signed-in UID mismatch",
                detail = "active=${SyncDiagnosticsLogger.shortUid(user.uid)}, expected=${SyncDiagnosticsLogger.shortUid(expectedUserId)}",
                durationMs = System.currentTimeMillis() - t0
            ) to null
        }
        val providers = user.providerData.mapNotNull { it.providerId }.joinToString(",")
        val cachedTokenResult = runCatching {
            withTimeout(3_000L) { user.getIdToken(false).await() }
        }.getOrNull()
        val cachedToken = cachedTokenResult?.token
        val cachedExp = cachedTokenResult?.expirationTimestamp

        return try {
            val refreshT0 = System.currentTimeMillis()
            val freshResult = withTimeout(PROBE_TIMEOUT_MS) {
                user.getIdToken(true).await()
            }
            val refreshMs = System.currentTimeMillis() - refreshT0
            val freshToken = freshResult.token
            val hasToken = !freshToken.isNullOrBlank()
            SyncProbeStep(
                id = "auth",
                title = "Firebase Auth & Token Refresh",
                status = if (hasToken) SyncProbeStatus.PASS else SyncProbeStatus.FAIL,
                summary = if (hasToken) {
                    "Signed in (${SyncDiagnosticsLogger.shortUid(user.uid)}) · live refresh OK (${refreshMs}ms)"
                } else {
                    "Live auth token refresh returned empty"
                },
                detail = "providers=$providers, emailVerified=${user.isEmailVerified}, cachedExp=${cachedExp ?: "none"}, freshExp=${freshResult.expirationTimestamp}",
                durationMs = System.currentTimeMillis() - t0
            ) to freshToken
        } catch (e: CancellationException) {
            if (e !is TimeoutCancellationException) throw e
            SyncProbeStep(
                id = "auth",
                title = "Firebase Auth & Token Refresh",
                status = SyncProbeStatus.FAIL,
                summary = "Live token refresh timed out after ${PROBE_TIMEOUT_MS}ms (cachedToken=${!cachedToken.isNullOrBlank()})",
                detail = "providers=$providers, cachedExp=${cachedExp ?: "none"}",
                durationMs = System.currentTimeMillis() - t0
            ) to cachedToken
        } catch (e: Exception) {
            SyncProbeStep(
                id = "auth",
                title = "Firebase Auth & Token Refresh",
                status = SyncProbeStatus.FAIL,
                summary = "Live token refresh FAILED (${e::class.java.simpleName}): ${e.message ?: "unknown"}",
                detail = "providers=$providers, cachedToken=${!cachedToken.isNullOrBlank()}, causes=${buildCauseChain(e)}",
                durationMs = System.currentTimeMillis() - t0
            ) to cachedToken
        }
    }

    private suspend fun probeFirestoreRestApi(
        projectId: String,
        dbId: String,
        uid: String,
        idToken: String?
    ): SyncProbeStep = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        if (projectId.isBlank() || projectId == "unavailable" || projectId == "missing") {
            return@withContext SyncProbeStep(
                id = "rest_api",
                title = "Firestore REST API (HTTPS)",
                status = SyncProbeStatus.FAIL,
                summary = "Skipped — FirebaseOptions.projectId unavailable ($projectId)",
                durationMs = System.currentTimeMillis() - t0
            )
        }
        if (dbId.isBlank() || dbId == "unknown") {
            return@withContext SyncProbeStep(
                id = "rest_api",
                title = "Firestore REST API (HTTPS)",
                status = SyncProbeStatus.FAIL,
                summary = "Skipped — firestore_database_id missing",
                durationMs = System.currentTimeMillis() - t0
            )
        }
        val encProject = URLEncoder.encode(projectId, "UTF-8")
        val encDb = URLEncoder.encode(dbId, "UTF-8")
        val encUid = URLEncoder.encode(uid, "UTF-8")
        val urlStr = "https://firestore.googleapis.com/v1/projects/$encProject/databases/$encDb/documents/users/$encUid"

        var conn: HttpURLConnection? = null
        try {
            val (code, body) = withTimeout(PROBE_TIMEOUT_MS) {
                val connection = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 6_000
                    readTimeout = 6_000
                    useCaches = false
                    setRequestProperty("Accept", "application/json")
                    if (!idToken.isNullOrBlank()) {
                        setRequestProperty("Authorization", "Bearer $idToken")
                    }
                }
                conn = connection
                val statusCode = connection.responseCode
                val stream = if (statusCode in 200..299) connection.inputStream else connection.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                    val buf = CharArray(1024)
                    val sb = StringBuilder()
                    var total = 0
                    while (total < 4096) {
                        val n = reader.read(buf)
                        if (n <= 0) break
                        sb.append(buf, 0, n)
                        total += n
                    }
                    sb.toString()
                }.orEmpty()
                statusCode to text
            }
            parseFirestoreRestResponse(
                httpCode = code,
                responseBody = body,
                url = urlStr,
                durationMs = System.currentTimeMillis() - t0
            )
        } catch (e: CancellationException) {
            if (e !is TimeoutCancellationException) throw e
            SyncProbeStep(
                id = "rest_api",
                title = "Firestore REST API (HTTPS)",
                status = SyncProbeStatus.FAIL,
                summary = "HTTPS REST probe timed out (${PROBE_TIMEOUT_MS}ms)",
                detail = "url=$urlStr",
                durationMs = System.currentTimeMillis() - t0
            )
        } catch (e: Exception) {
            SyncProbeStep(
                id = "rest_api",
                title = "Firestore REST API (HTTPS)",
                status = SyncProbeStatus.FAIL,
                summary = "HTTPS error (${e::class.java.simpleName}): ${e.message ?: "unknown"}",
                detail = "url=$urlStr, causes=${buildCauseChain(e)}",
                durationMs = System.currentTimeMillis() - t0
            )
        } finally {
            runCatching { conn?.disconnect() }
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
                        title = "User Profile Server Read (SDK)",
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
                        title = "User Profile Server Read (SDK)",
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
                    title = "User Profile Server Read (SDK)",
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
                    title = "User Profile Server Read (SDK)",
                    status = SyncProbeStatus.FAIL,
                    summary = "Failed (${code ?: e::class.java.simpleName}): ${e.message ?: "unknown"}",
                    detail = "path=$path, causes=${buildCauseChain(e)}",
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
                title = "Household & Membership (SDK)",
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
                    title = "Household & Membership (SDK)",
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
                    title = "Household & Membership (SDK)",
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
                title = "Household & Membership (SDK)",
                status = SyncProbeStatus.FAIL,
                summary = "Server read timed out (${PROBE_TIMEOUT_MS}ms)",
                detail = "path=$path",
                durationMs = System.currentTimeMillis() - t0
            ) to null
        } catch (e: Exception) {
            val code = extractCode(e)
            SyncProbeStep(
                id = "household",
                title = "Household & Membership (SDK)",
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
                title = "Subcollection Server Reads (SDK)",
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
                title = "Subcollection Server Reads (SDK)",
                status = SyncProbeStatus.PASS,
                summary = results.joinToString(" · "),
                detail = "All 5 household subcollections (including Cloud Delete Register) readable via Source.SERVER",
                durationMs = duration
            )
        } else {
            SyncProbeStep(
                id = "subcollections",
                title = "Subcollection Server Reads (SDK)",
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
                title = "Server Write Round-Trip (SDK)",
                status = SyncProbeStatus.WARN,
                summary = "Skipped — /users/{uid} not yet verified on server via SDK",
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
                title = "Server Write Round-Trip (SDK)",
                status = SyncProbeStatus.PASS,
                summary = "Server accepted authenticated write in ${duration}ms",
                detail = "Updated $path.updatedAt via FieldValue.serverTimestamp()",
                durationMs = duration
            )
        } catch (e: CancellationException) {
            if (e !is TimeoutCancellationException) throw e
            SyncProbeStep(
                id = "write_probe",
                title = "Server Write Round-Trip (SDK)",
                status = SyncProbeStatus.FAIL,
                summary = "Write probe timed out (${PROBE_TIMEOUT_MS}ms) — Firestore server not acknowledging writes",
                detail = "path=$path",
                durationMs = System.currentTimeMillis() - t0
            )
        } catch (e: Exception) {
            val code = extractCode(e)
            SyncProbeStep(
                id = "write_probe",
                title = "Server Write Round-Trip (SDK)",
                status = SyncProbeStatus.FAIL,
                summary = "Write rejected (${code ?: e::class.java.simpleName}): ${e.message ?: "unknown"}",
                detail = "path=$path",
                durationMs = System.currentTimeMillis() - t0
            )
        }
    }

    private fun buildLogcatStep(lines: List<String>): SyncProbeStep {
        val streamError = lines.lastOrNull { line ->
            line.contains("Stream closed", ignoreCase = true) ||
                line.contains("Status{", ignoreCase = true) ||
                line.contains("SSLHandshake", ignoreCase = true) ||
                line.contains("Failed to get token", ignoreCase = true) ||
                line.contains("PERMISSION_DENIED", ignoreCase = true) ||
                line.contains("UNAUTHENTICATED", ignoreCase = true) ||
                line.contains("NOT_FOUND", ignoreCase = true)
        }
        return when {
            streamError != null -> SyncProbeStep(
                id = "sdk_logcat",
                title = "Firestore SDK Logcat",
                status = SyncProbeStatus.WARN,
                summary = "Captured ${lines.size} lines · latest stream/transport signal below",
                detail = streamError.take(260)
            )
            lines.isNotEmpty() -> SyncProbeStep(
                id = "sdk_logcat",
                title = "Firestore SDK Logcat",
                status = SyncProbeStatus.PASS,
                summary = "Captured ${lines.size} Firestore/gRPC logcat lines (included in dump)",
                detail = lines.last().take(260)
            )
            else -> SyncProbeStep(
                id = "sdk_logcat",
                title = "Firestore SDK Logcat",
                status = SyncProbeStatus.WARN,
                summary = "No Firestore/gRPC logcat lines captured yet (tap Restart Listeners then re-run)"
            )
        }
    }

    private fun finalizeReport(
        startedAt: Long,
        env: Map<String, String>,
        steps: List<SyncProbeStep>,
        sdkLogcatLines: List<String>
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
            steps = steps,
            sdkLogcatLines = sdkLogcatLines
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

    private fun buildCauseChain(error: Throwable): String =
        generateSequence(error) { it.cause }
            .take(4)
            .joinToString(" -> ") { t ->
                val msg = t.message?.replace('\n', ' ')?.take(90).orEmpty()
                if (msg.isNotBlank()) "${t::class.java.simpleName}($msg)" else t::class.java.simpleName
            }

    companion object {
        private const val PROBE_TIMEOUT_MS = 8_000L
        private val BEARER_TOKEN_REGEX = Regex("Bearer\\s+[A-Za-z0-9\\-._~+/]+=*", RegexOption.IGNORE_CASE)
        private val LOGCAT_KEYWORDS = listOf(
            "Firestore",
            "WatchStream",
            "WriteStream",
            "OnlineState",
            "CallCredentials",
            "Grpc",
            "ManagedChannel",
            "OkHttp",
            "Conscrypt",
            "SSL",
            "TLS",
            "FirebaseAuth",
            "AppCheck",
            "ProviderInstaller",
            "Status{",
            "UNAVAILABLE",
            "PERMISSION_DENIED",
            "UNAUTHENTICATED",
            "NOT_FOUND",
            "AndroidRuntime"
        )

        fun readAppSigningInfo(context: Context?): AppSigningInfo {
            val ctx = context?.applicationContext ?: return AppSigningInfo()
            val pm = ctx.packageManager ?: return AppSigningInfo()
            val pkg = ctx.packageName
            val installer = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    pm.getInstallSourceInfo(pkg).installingPackageName
                } else {
                    @Suppress("DEPRECATION")
                    pm.getInstallerPackageName(pkg)
                }
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: "sideload/unknown"

            val certBytes = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
                    val signingInfo = info.signingInfo
                    val signers = when {
                        signingInfo == null -> null
                        signingInfo.hasMultipleSigners() -> signingInfo.apkContentsSigners
                        else -> signingInfo.signingCertificateHistory
                    }
                    signers?.firstOrNull()?.toByteArray()
                } else {
                    @Suppress("DEPRECATION")
                    val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
                    @Suppress("DEPRECATION")
                    info.signatures?.firstOrNull()?.toByteArray()
                }
            }.getOrNull()

            val sha1 = certBytes?.let { bytes ->
                runCatching { formatHexDigest(MessageDigest.getInstance("SHA-1").digest(bytes)) }.getOrNull()
            }?.takeIf { it.isNotBlank() } ?: "unavailable"

            val sha256 = certBytes?.let { bytes ->
                runCatching { formatHexDigest(MessageDigest.getInstance("SHA-256").digest(bytes)) }.getOrNull()
            }?.takeIf { it.isNotBlank() } ?: "unavailable"

            return AppSigningInfo(sha1 = sha1, sha256 = sha256, installer = installer)
        }

        fun readFirebaseMetadata(): FirebaseMetadata = runCatching {
            val opts = FirebaseApp.getInstance().options
            val rawKey = opts.apiKey.orEmpty()
            val maskedKey = when {
                rawKey.isBlank() -> "missing"
                rawKey.length <= 10 -> "***"
                else -> "${rawKey.take(6)}…${rawKey.takeLast(4)}"
            }
            FirebaseMetadata(
                projectId = opts.projectId?.takeIf { it.isNotBlank() } ?: "missing",
                applicationId = opts.applicationId.takeIf { it.isNotBlank() } ?: "missing",
                maskedApiKey = maskedKey,
                gcmSenderId = opts.gcmSenderId?.takeIf { it.isNotBlank() } ?: "missing"
            )
        }.getOrDefault(FirebaseMetadata())

        fun formatHexDigest(bytes: ByteArray): String {
            if (bytes.isEmpty()) return ""
            return bytes.joinToString(":") { b ->
                String.format(Locale.US, "%02X", b.toInt() and 0xFF)
            }
        }

        fun parseFirestoreRestResponse(
            httpCode: Int,
            responseBody: String,
            url: String,
            durationMs: Long
        ): SyncProbeStep {
            if (httpCode in 200..299) {
                return SyncProbeStep(
                    id = "rest_api",
                    title = "Firestore REST API (HTTPS)",
                    status = SyncProbeStatus.PASS,
                    summary = "HTTP $httpCode OK (${durationMs}ms) · REST reachable (if SDK fails below, issue is gRPC transport)",
                    detail = "url=$url, bytes=${responseBody.length}",
                    durationMs = durationMs
                )
            }

            val parsedError = runCatching {
                val root = JSONObject(responseBody)
                val errObj = root.optJSONObject("error")
                val errStatus = errObj?.optString("status")?.takeIf { it.isNotBlank() }
                val errMessage = errObj?.optString("message")?.takeIf { it.isNotBlank() }
                errStatus to errMessage
            }.getOrNull()

            val errStatus = parsedError?.first
            val errMessage = parsedError?.second
                ?: responseBody.replace('\n', ' ').trim().take(220).ifBlank { "empty error body" }

            val isDatabaseMissing = errMessage.contains("does not exist", ignoreCase = true) ||
                Regex("\\bdatabase\\b", RegexOption.IGNORE_CASE).containsMatchIn(errMessage)
            val isDocMissingOnly = httpCode == 404 &&
                errMessage.contains("Document", ignoreCase = true) &&
                !isDatabaseMissing

            return if (isDocMissingOnly) {
                SyncProbeStep(
                    id = "rest_api",
                    title = "Firestore REST API (HTTPS)",
                    status = SyncProbeStatus.WARN,
                    summary = "HTTP 404 (${errStatus ?: "NOT_FOUND"}) · REST reachable, user doc not created yet",
                    detail = "url=$url, msg=${errMessage.take(220)}",
                    durationMs = durationMs
                )
            } else {
                SyncProbeStep(
                    id = "rest_api",
                    title = "Firestore REST API (HTTPS)",
                    status = SyncProbeStatus.FAIL,
                    summary = "HTTP $httpCode (${errStatus ?: "ERROR"}): ${errMessage.take(200)}",
                    detail = "url=$url",
                    durationMs = durationMs
                )
            }
        }

        fun filterAndSanitizeLogcatLines(rawLines: List<String>, maxLines: Int = 60): List<String> {
            if (rawLines.isEmpty() || maxLines <= 0) return emptyList()
            return rawLines
                .asSequence()
                .filter { line ->
                    line.isNotBlank() && LOGCAT_KEYWORDS.any { kw -> line.contains(kw, ignoreCase = true) }
                }
                .map { line ->
                    BEARER_TOKEN_REGEX.replace(line.replace('\r', ' ').trim(), "Bearer <redacted>")
                        .take(300)
                }
                .toList()
                .takeLast(maxLines)
        }

        suspend fun captureFirestoreLogcatTail(maxLines: Int = 60): List<String> = withContext(Dispatchers.IO) {
            runCatching {
                val process = ProcessBuilder("logcat", "-d", "-v", "time", "-t", "500")
                    .redirectErrorStream(true)
                    .start()
                val rawLines = mutableListOf<String>()
                val readerThread = Thread {
                    runCatching {
                        BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8)).use { reader ->
                            var line = reader.readLine()
                            while (line != null && rawLines.size < 1000) {
                                rawLines.add(line)
                                line = reader.readLine()
                            }
                        }
                    }
                }
                readerThread.start()
                val finished = process.waitFor(2, TimeUnit.SECONDS)
                if (!finished) {
                    process.destroyForcibly()
                }
                readerThread.join(500L)
                filterAndSanitizeLogcatLines(rawLines, maxLines = maxLines)
            }.getOrDefault(emptyList())
        }
    }
}
