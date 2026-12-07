package com.example.data

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?
): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val auth = FirebaseAuth.getInstance()
    val currentUser = auth.currentUser

    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("email", currentUser?.email)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val firestoreCode = (rootError as? FirebaseFirestoreException)?.code?.name
    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("code", firestoreCode ?: rootError::class.java.simpleName)
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    SyncDiagnosticsLogger.error(
        category = when (operationType) {
            OperationType.CREATE, OperationType.UPDATE, OperationType.DELETE, OperationType.WRITE ->
                SyncLogCategory.WRITE
            OperationType.LIST -> SyncLogCategory.LISTENER
            OperationType.GET -> SyncLogCategory.SYNC
        },
        action = "firestore_${operationType.value}_error",
        message = "${rootError.message ?: rootError::class.java.simpleName} (uid=${SyncDiagnosticsLogger.shortUid(currentUser?.uid)})",
        path = path,
        errorCode = firestoreCode ?: rootError::class.java.simpleName
    )
    return jsonString
}
