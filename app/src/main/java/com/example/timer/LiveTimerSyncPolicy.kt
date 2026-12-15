package com.example.timer

import com.example.data.LiveRoutineSession
import java.util.UUID

/**
 * Immutable causal ordering tuple for a child's live routine timer state.
 */
data class LiveTimerWatermark(
    val runId: String = "",
    val watermarkEpochMillis: Long = 0L,
    val routineStartEpochMillis: Long = 0L,
    val revision: Long = 1L,
    val updatedAtMillis: Long = 0L,
    val updatedByDeviceId: String = ""
)

/**
 * Resolved timing anchors for a running remote live session, separating the
 * authoritative server-clock end epoch from this device's local wall-clock end epoch.
 */
data class ResolvedRunningAnchors(
    val localSegmentEndEpochMillis: Long,
    val serverSegmentEndEpochMillis: Long,
    val isServerClockAnchored: Boolean
)

/**
 * Pure, deterministic synchronization policy for multi-device Pro Live Routine Sync:
 * - NTP-style server clock offset calculation
 * - Server-anchored epoch conversion (eliminating client wall-clock skew)
 * - Strictly monotonic epoch watermark & runId causal comparison
 * - Non-clobbering conflict resolution
 */
object LiveTimerSyncPolicy {

    const val MAX_ACCEPTABLE_CALIBRATION_RTT_MS = 5_000L
    const val CLOCK_CALIBRATION_STALE_MS = 5L * 60_000L

    fun newRunId(): String =
        "run_${UUID.randomUUID().toString().replace("-", "").take(16)}"

    /**
     * Computes `serverClockOffsetMillis = T_server - T_local` using the midpoint of the
     * write RPC window. Rejects high-latency/jittered samples (> 5s RTT).
     */
    fun computeClockOffsetFromRtt(
        beforeLocalMs: Long,
        afterLocalMs: Long,
        serverTimestampMs: Long,
        rttMs: Long
    ): Long? {
        if (serverTimestampMs <= 0L) return null
        if (rttMs < 0L || rttMs > MAX_ACCEPTABLE_CALIBRATION_RTT_MS) return null
        val midpointLocalMs = beforeLocalMs + ((afterLocalMs - beforeLocalMs) / 2L)
        return serverTimestampMs - midpointLocalMs
    }

    /**
     * Advances the child's epoch watermark monotonically in server-calibrated time.
     */
    fun nextMonotonicWatermark(
        estimatedServerNowMs: Long,
        previousHighWaterMs: Long
    ): Long = maxOf(estimatedServerNowMs, previousHighWaterMs + 1L).coerceAtLeast(1L)

    /**
     * Converts a local wall-clock epoch timestamp into server-calibrated epoch time for publishing.
     */
    fun toServerEpochMillis(
        localEpochMillis: Long,
        serverClockOffsetMillis: Long,
        isServerClockCalibrated: Boolean
    ): Long {
        if (localEpochMillis <= 0L) return 0L
        return if (isServerClockCalibrated) {
            (localEpochMillis + serverClockOffsetMillis).coerceAtLeast(0L)
        } else {
            localEpochMillis.coerceAtLeast(0L)
        }
    }

    /**
     * Resolves a running remote session's segment end timestamp into both server epoch time
     * and this device's local wall-clock epoch time:
     * 1. If the writer was server-clock calibrated, `remote.segmentEndEpochMillis` is already in
     *    authoritative server epoch time (immune to upload latency & writer clock skew).
     * 2. Else if the writer included `publishedAtClientEpochMillis` and Firestore provided a real
     *    `serverUpdatedAtMillis`, writer clock skew cancels out via
     *    `serverUpdatedAtMillis + (segmentEndEpochMillis - publishedAtClientEpochMillis)`.
     * 3. Else (legacy APK without watermark fields), falls back directly to `segmentEndEpochMillis`.
     */
    fun resolveRunningSegmentEnd(
        remote: LiveRoutineSession,
        receiverClockOffsetMillis: Long,
        isReceiverClockCalibrated: Boolean
    ): ResolvedRunningAnchors {
        val rawEnd = remote.segmentEndEpochMillis
        if (remote.serverClockCalibrated && rawEnd > 0L) {
            val localEnd = if (isReceiverClockCalibrated) {
                rawEnd - receiverClockOffsetMillis
            } else {
                rawEnd
            }
            return ResolvedRunningAnchors(
                localSegmentEndEpochMillis = localEnd,
                serverSegmentEndEpochMillis = rawEnd,
                isServerClockAnchored = true
            )
        }
        if (remote.publishedAtClientEpochMillis > 0L && remote.serverUpdatedAtMillis > 0L && rawEnd > 0L) {
            val durationFromPublishMs = rawEnd - remote.publishedAtClientEpochMillis
            val derivedServerEnd = remote.serverUpdatedAtMillis + durationFromPublishMs
            val localEnd = if (isReceiverClockCalibrated) {
                derivedServerEnd - receiverClockOffsetMillis
            } else {
                derivedServerEnd
            }
            return ResolvedRunningAnchors(
                localSegmentEndEpochMillis = localEnd,
                serverSegmentEndEpochMillis = derivedServerEnd,
                isServerClockAnchored = true
            )
        }
        return ResolvedRunningAnchors(
            localSegmentEndEpochMillis = rawEnd,
            serverSegmentEndEpochMillis = 0L,
            isServerClockAnchored = false
        )
    }

    /**
     * Resolves a remote session's optional target finish deadline epoch into this device's local clock.
     */
    fun resolveLocalTargetEpochMillis(
        remote: LiveRoutineSession,
        receiverClockOffsetMillis: Long,
        isReceiverClockCalibrated: Boolean
    ): Pair<Long?, Long> {
        val rawTarget = remote.effectiveTargetEpochMillis
        if (rawTarget <= 0L) return null to 0L
        if (remote.serverClockCalibrated) {
            val localTarget = if (isReceiverClockCalibrated) {
                rawTarget - receiverClockOffsetMillis
            } else {
                rawTarget
            }
            return localTarget to rawTarget
        }
        if (remote.publishedAtClientEpochMillis > 0L && remote.serverUpdatedAtMillis > 0L) {
            val deltaFromPublish = rawTarget - remote.publishedAtClientEpochMillis
            val derivedServerTarget = remote.serverUpdatedAtMillis + deltaFromPublish
            val localTarget = if (isReceiverClockCalibrated) {
                derivedServerTarget - receiverClockOffsetMillis
            } else {
                derivedServerTarget
            }
            return localTarget to derivedServerTarget
        }
        return rawTarget to 0L
    }

    /**
     * Total deterministic ordering between a remote live session watermark and a local slot watermark.
     * Returns > 0 if `remote` strictly supersedes `local`, < 0 if `local` is newer, 0 if identical.
     */
    fun compareWatermarks(
        remote: LiveTimerWatermark,
        local: LiveTimerWatermark
    ): Int {
        val bothHaveWatermark = remote.watermarkEpochMillis > 0L && local.watermarkEpochMillis > 0L
        val differentKnownRuns = remote.runId.isNotBlank() &&
            local.runId.isNotBlank() &&
            remote.runId != local.runId

        if (bothHaveWatermark) {
            val wmCmp = remote.watermarkEpochMillis.compareTo(local.watermarkEpochMillis)
            if (wmCmp != 0) return wmCmp
            if (differentKnownRuns) {
                val startCmp = remote.routineStartEpochMillis.compareTo(local.routineStartEpochMillis)
                if (startCmp != 0) return startCmp
            }
            val revCmp = remote.revision.compareTo(local.revision)
            if (revCmp != 0) return revCmp
            val updCmp = remote.updatedAtMillis.compareTo(local.updatedAtMillis)
            if (updCmp != 0) return updCmp
            return remote.updatedByDeviceId.compareTo(local.updatedByDeviceId)
        }

        // Legacy fallback when one or both sessions come from an older APK without watermarkEpochMillis
        if (remote.routineStartEpochMillis != local.routineStartEpochMillis &&
            remote.routineStartEpochMillis > 0L &&
            local.routineStartEpochMillis > 0L &&
            (differentKnownRuns || remote.routineStartEpochMillis > local.routineStartEpochMillis)
        ) {
            return remote.routineStartEpochMillis.compareTo(local.routineStartEpochMillis)
        }
        val revCmp = remote.revision.compareTo(local.revision)
        if (revCmp != 0) return revCmp
        val updCmp = remote.updatedAtMillis.compareTo(local.updatedAtMillis)
        if (updCmp != 0) return updCmp
        return remote.updatedByDeviceId.compareTo(local.updatedByDeviceId)
    }

    fun shouldApplyRemote(
        remote: LiveTimerWatermark,
        local: LiveTimerWatermark
    ): Boolean = compareWatermarks(remote, local) > 0

    fun watermarkOf(
        session: LiveRoutineSession,
        fallbackUpdatedAtMs: Long = 0L
    ): LiveTimerWatermark = LiveTimerWatermark(
        runId = session.runId,
        watermarkEpochMillis = session.watermarkEpochMillis,
        routineStartEpochMillis = session.routineStartEpochMillis,
        revision = session.revision,
        updatedAtMillis = session.serverUpdatedAtMillis
            .takeIf { it > 0L }
            ?: session.updatedAt?.toDate()?.time
            ?: fallbackUpdatedAtMs,
        updatedByDeviceId = session.updatedByDeviceId
    )

    /**
     * Evaluates a Firestore publish conflict against the authoritative server session.
     * Returns `true` when the local write is stale or violates terminal lock and MUST be
     * dropped (adopting server state) rather than bumping revision and clobbering the server.
     */
    fun shouldDropStaleWriteOnConflict(
        localSession: LiveRoutineSession,
        serverSession: LiveRoutineSession
    ): Boolean {
        // Terminal lock: once a run is finished on the server, never allow a non-new-run edit to overwrite it
        if (serverSession.status == LiveRoutineSession.STATUS_FINISHED) {
            val isNewRun = when {
                localSession.status != LiveRoutineSession.STATUS_RUNNING -> false
                localSession.runId.isNotBlank() && serverSession.runId.isNotBlank() ->
                    localSession.runId != serverSession.runId &&
                        (localSession.watermarkEpochMillis == 0L ||
                            serverSession.watermarkEpochMillis == 0L ||
                            localSession.watermarkEpochMillis > serverSession.watermarkEpochMillis)
                else -> localSession.routineStartEpochMillis > serverSession.routineStartEpochMillis
            }
            if (!isNewRun) return true
        }

        val localWm = watermarkOf(localSession)
        val serverWm = watermarkOf(serverSession)

        // If both have watermarks, a strictly older local watermark is stale -> DROP!
        if (localWm.watermarkEpochMillis > 0L && serverWm.watermarkEpochMillis > 0L) {
            if (localWm.watermarkEpochMillis < serverWm.watermarkEpochMillis) return true
            if (localWm.watermarkEpochMillis > serverWm.watermarkEpochMillis) return false
            return compareWatermarks(localWm, serverWm) <= 0
        }

        // Legacy comparison without watermarks: strictly lower revision for the same run is stale
        val sameRun = localSession.routineStartEpochMillis <= serverSession.routineStartEpochMillis
        if (sameRun && localSession.revision < serverSession.revision) return true
        return false
    }
}
