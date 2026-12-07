package com.example

import com.example.data.SyncCheckReport
import com.example.data.SyncDiagnosticsLogger
import com.example.data.SyncDiagnosticsProbe
import com.example.data.SyncProbeStatus
import com.example.data.SyncProbeStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SyncDiagnosticsProbeTest {

    @Test
    fun parseFirestoreRestResponse_returnsPassOnHttp200WithoutLeakingFields() {
        val body = """{"name":"projects/demo-proj/databases/db1/documents/users/uid123","fields":{"displayName":{"stringValue":"SecretName"}}}"""
        val step = SyncDiagnosticsProbe.parseFirestoreRestResponse(
            httpCode = 200,
            responseBody = body,
            url = "https://firestore.googleapis.com/v1/projects/demo-proj/databases/db1/documents/users/uid123",
            durationMs = 142L
        )

        assertEquals(SyncProbeStatus.PASS, step.status)
        assertTrue(step.summary.contains("HTTP 200"))
        assertFalse("Should not leak user fields in summary", step.summary.contains("SecretName"))
        assertFalse("Should not leak user fields in detail", step.detail.orEmpty().contains("SecretName"))
    }

    @Test
    fun parseFirestoreRestResponse_distinguishesMissingUserDocFromMissingDatabaseOnHttp404() {
        val docMissingBody = """{"error":{"code":404,"message":"Document \"projects/p/databases/db1/documents/users/u1\" not found.","status":"NOT_FOUND"}}"""
        val docMissingStep = SyncDiagnosticsProbe.parseFirestoreRestResponse(
            httpCode = 404,
            responseBody = docMissingBody,
            url = "https://firestore.googleapis.com/v1/projects/p/databases/db1/documents/users/u1",
            durationMs = 95L
        )
        assertEquals(SyncProbeStatus.WARN, docMissingStep.status)
        assertTrue(docMissingStep.summary.contains("HTTP 404"))
        assertTrue(docMissingStep.summary.contains("REST reachable"))

        val dbMissingBody = """{"error":{"code":404,"message":"The database ai-studio-android-rootines does not exist for project demo-proj","status":"NOT_FOUND"}}"""
        val dbMissingStep = SyncDiagnosticsProbe.parseFirestoreRestResponse(
            httpCode = 404,
            responseBody = dbMissingBody,
            url = "https://firestore.googleapis.com/v1/projects/demo-proj/databases/ai-studio-android-rootines/documents/users/u1",
            durationMs = 88L
        )
        assertEquals(SyncProbeStatus.FAIL, dbMissingStep.status)
        assertTrue(dbMissingStep.summary.contains("does not exist"))
    }

    @Test
    fun parseFirestoreRestResponse_extractsGoogleErrorStatusAndMessageOnHttp403() {
        val errorBody = """{"error":{"code":403,"message":"Missing or insufficient permissions.","status":"PERMISSION_DENIED"}}"""
        val step = SyncDiagnosticsProbe.parseFirestoreRestResponse(
            httpCode = 403,
            responseBody = errorBody,
            url = "https://firestore.googleapis.com/v1/projects/p/databases/db1/documents/users/u1",
            durationMs = 110L
        )

        assertEquals(SyncProbeStatus.FAIL, step.status)
        assertTrue(step.summary.contains("HTTP 403"))
        assertTrue(step.summary.contains("PERMISSION_DENIED"))
        assertTrue(step.summary.contains("Missing or insufficient permissions."))
    }

    @Test
    fun formatCertificateSha1_formatsUppercaseColonHex() {
        val bytes = byteArrayOf(0x01, 0xAB.toByte(), 0xCD.toByte(), 0x0F, 0xFF.toByte())
        assertEquals("01:AB:CD:0F:FF", SyncDiagnosticsProbe.formatHexDigest(bytes))
        assertEquals("", SyncDiagnosticsProbe.formatHexDigest(byteArrayOf()))
    }

    @Test
    fun filterAndSanitizeLogcatLines_keepsRelevantLinesRedactsBearerAndCapsCount() {
        val rawLines = listOf(
            "12-07 15:52:40.100 I/Choreographer(1234): Skipped 3 frames",
            "12-07 15:52:40.120 W/Firestore(1234): (27.2.0) [WatchStream]: Stream closed with status: Status{code=UNAVAILABLE, description=TLS handshake failed}",
            "12-07 15:52:40.125 D/FirestoreCallCredentials(1234): Authorization: Bearer eyJhbGciOiJSUzI1NiJ9.secret.sig",
            "12-07 15:52:40.130 W/OkHttpClientTransport(1234): SSLHandshakeException: protocol error",
            "12-07 15:52:40.140 D/ViewRootImpl(1234): irrelevant UI event"
        )

        val filtered = SyncDiagnosticsProbe.filterAndSanitizeLogcatLines(rawLines, maxLines = 10)

        assertEquals(3, filtered.size)
        assertTrue(filtered[0].contains("WatchStream"))
        assertTrue(filtered[1].contains("Bearer <redacted>"))
        assertFalse(filtered[1].contains("eyJhbGciOiJSUzI1NiJ9"))
        assertTrue(filtered[2].contains("SSLHandshakeException"))
    }

    @Test
    fun buildFormattedDump_includesSdkLogcatTailWhenPresent() {
        SyncDiagnosticsLogger.clear()
        try {
            val report = SyncCheckReport(
                checkedAtMillis = 1_700_000_000_000L,
                overallStatus = SyncProbeStatus.FAIL,
                environment = mapOf("Firebase Project" to "rootines-prod"),
                steps = listOf(
                    SyncProbeStep(
                        id = "rest",
                        title = "Firestore REST API (HTTPS)",
                        status = SyncProbeStatus.PASS,
                        summary = "HTTP 200 OK"
                    )
                ),
                sdkLogcatLines = listOf(
                    "12-07 15:52:40.120 W/Firestore: [WatchStream]: Stream closed with status: Status{code=UNAVAILABLE}"
                )
            )
            SyncDiagnosticsLogger.setLatestReport(report)

            val dump = SyncDiagnosticsLogger.buildFormattedDump()
            assertTrue(dump.contains("Firebase Project: rootines-prod"))
            assertTrue(dump.contains("--- FIRESTORE SDK LOGCAT TAIL (1 lines) ---"))
            assertTrue(dump.contains("[WatchStream]: Stream closed with status: Status{code=UNAVAILABLE}"))
        } finally {
            SyncDiagnosticsLogger.clear()
        }
    }
}
