package com.example.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.R
import com.example.data.SyncDiagnosticsLogger
import com.example.data.SyncLogCategory
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
) {
    if (Firebase.auth.currentUser != null) {
        onAuthSuccess()
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onUnauthenticated()
        return
    }
    val activity = context.findActivity() ?: run {
        onUnauthenticated()
        return
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()

    scope.launch {
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(
                    GoogleAuthProvider.getCredential(token, null)
                ).await()
                val user = Firebase.auth.currentUser
                SyncDiagnosticsLogger.info(
                    category = SyncLogCategory.AUTH,
                    action = "auto_sign_in_ok",
                    message = "Auto signed in (uid=${SyncDiagnosticsLogger.shortUid(user?.uid)}, account=${SyncDiagnosticsLogger.maskEmail(user?.email)})"
                )
                onAuthSuccess()
            } else {
                onUnauthenticated()
            }
        } catch (e: Exception) {
            SyncDiagnosticsLogger.info(
                category = SyncLogCategory.AUTH,
                action = "auto_sign_in_skipped",
                message = "Silent sign-in unavailable (${e.javaClass.simpleName})"
            )
            onUnauthenticated()
        }
    }
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {}
) {
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        SyncDiagnosticsLogger.error(
            category = SyncLogCategory.AUTH,
            action = "google_sign_in_config_missing",
            message = "default_web_client_id string resource not found"
        )
        onAuthError("Google Sign-In configuration missing: default_web_client_id not found")
        return
    }
    val activity = context.findActivity() ?: run {
        onAuthError("Unable to find active screen for Google Sign-In")
        return
    }
    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()

    scope.launch {
        SyncDiagnosticsLogger.info(
            category = SyncLogCategory.AUTH,
            action = "google_sign_in_start",
            message = "Starting Google Sign-In flow"
        )
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(
                    GoogleAuthProvider.getCredential(token, null)
                ).await()
                val user = Firebase.auth.currentUser
                SyncDiagnosticsLogger.info(
                    category = SyncLogCategory.AUTH,
                    action = "google_sign_in_ok",
                    message = "Google Sign-In succeeded (uid=${SyncDiagnosticsLogger.shortUid(user?.uid)}, account=${SyncDiagnosticsLogger.maskEmail(user?.email)})"
                )
                onAuthSuccess()
            } else {
                SyncDiagnosticsLogger.warn(
                    category = SyncLogCategory.AUTH,
                    action = "google_sign_in_unexpected_cred",
                    message = "Unexpected credential type: ${cred.type}"
                )
                onAuthError("Unexpected credential type received.")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            SyncDiagnosticsLogger.info(
                category = SyncLogCategory.AUTH,
                action = "google_sign_in_cancelled",
                message = "Google Sign-In cancelled (${e.message ?: "user dismissed"})"
            )
            onAuthCancelled()
        } catch (e: Exception) {
            Log.e("Auth", "Google Sign-In failed", e)
            SyncDiagnosticsLogger.error(
                category = SyncLogCategory.AUTH,
                action = "google_sign_in_failed",
                message = e.localizedMessage ?: "Sign in failed",
                errorCode = e.javaClass.simpleName
            )
            onAuthError(e.localizedMessage ?: "Sign in failed. Please try again.")
        }
    }
}

fun signOut(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            val prevUid = SyncDiagnosticsLogger.shortUid(Firebase.auth.currentUser?.uid)
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w("Auth", "Failed to clear credential state: ${e.message}")
            } finally {
                Firebase.auth.signOut()
                SyncDiagnosticsLogger.info(
                    category = SyncLogCategory.AUTH,
                    action = "sign_out",
                    message = "Signed out from Google account (prevUid=$prevUid)"
                )
                onSignOutComplete()
            }
        }
    }
}
