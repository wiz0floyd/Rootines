package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.R
import com.example.auth.onGoogleSignInClicked
import com.example.ui.theme.PencilBox
import com.example.ui.theme.SketchDivider
import com.example.ui.theme.SketchIconBadge
import com.example.ui.theme.SketchPrimaryButton
import com.example.ui.theme.SketchSecondaryButton
import com.example.ui.theme.pencilBorder
import com.example.ui.theme.pencilWashBackground

@Composable
fun SyncAndBackupSheetContent(
    isCloudMode: Boolean,
    isSyncingInBackground: Boolean = false,
    userEmail: String?,
    onExportBackupClick: () -> Unit,
    onRestoreBackupClick: () -> Unit,
    onSignedInFromLocal: () -> Unit,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    var isSigningIn by remember { mutableStateOf(false) }
    var signInError by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(id = R.string.sync_and_backup),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface
        )

        // Current storage status card
        val modeSwatch = if (isCloudMode) PencilBox.Mint else PencilBox.Sky
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .pencilWashBackground(
                    paperBase = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    washColor = modeSwatch.fill,
                    cornerRadius = 20.dp,
                    hatchAlpha = 0.14f
                )
                .pencilBorder(
                    color = modeSwatch.stroke,
                    cornerRadius = 20.dp,
                    strokeWidth = 2.dp
                )
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                SketchIconBadge(
                    icon = when {
                        !isCloudMode -> Icons.Rounded.PhoneAndroid
                        isSyncingInBackground -> Icons.Rounded.CloudSync
                        else -> Icons.Rounded.CloudDone
                    },
                    contentDescription = null,
                    swatch = modeSwatch,
                    size = 48.dp,
                    iconSize = 26.dp
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            !isCloudMode -> stringResource(id = R.string.on_device_mode)
                            isSyncingInBackground -> "Syncing in background…"
                            else -> stringResource(id = R.string.cloud_sync_mode)
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = when {
                            !isCloudMode -> "Saved locally on this device. Back up anytime to a JSON file."
                            isSyncingInBackground -> "Saved on this device — uploading to cloud when connected."
                            else -> userEmail ?: "Signed in with Google"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Manual File Backup & Restore Section
        Text(
            text = "Manual File Backup",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )

        SketchSecondaryButton(
            onClick = {
                onDismiss()
                onExportBackupClick()
            },
            tintColor = PencilBox.Sky.fill,
            strokeColor = PencilBox.Sky.stroke,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("export_backup_button")
        ) {
            Icon(Icons.Rounded.Download, contentDescription = null, tint = PencilBox.Sky.stroke)
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(id = R.string.export_backup),
                style = MaterialTheme.typography.labelLarge
            )
        }

        SketchSecondaryButton(
            onClick = {
                onDismiss()
                onRestoreBackupClick()
            },
            tintColor = PencilBox.Tangerine.fill,
            strokeColor = PencilBox.Tangerine.stroke,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("restore_backup_button")
        ) {
            Icon(Icons.Rounded.UploadFile, contentDescription = null, tint = PencilBox.Tangerine.stroke)
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(id = R.string.restore_backup),
                style = MaterialTheme.typography.labelLarge
            )
        }

        Text(
            text = if (isCloudMode) {
                "Export saves all routines and on-time tree stars to a .json file. Restore imports routines from a backup file into your cloud account."
            } else {
                "Export saves all routines and on-time tree stars to a .json file you can store in Files or Drive. Restore loads routines and tree stars from a saved backup file."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        SketchDivider()

        if (!isCloudMode) {
            if (signInError != null) {
                Text(
                    text = signInError ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            SketchPrimaryButton(
                onClick = {
                    signInError = null
                    isSigningIn = true
                    onGoogleSignInClicked(
                        context = context,
                        credentialManager = credentialManager,
                        onAuthSuccess = {
                            isSigningIn = false
                            onDismiss()
                            onSignedInFromLocal()
                        },
                        onAuthError = { msg ->
                            isSigningIn = false
                            signInError = msg
                        },
                        scope = scope,
                        onAuthCancelled = {
                            isSigningIn = false
                        }
                    )
                },
                enabled = !isSigningIn,
                fillColor = MaterialTheme.colorScheme.primary,
                strokeColor = PencilBox.Mint.stroke,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("sheet_google_sign_in_button")
            ) {
                if (isSigningIn) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(stringResource(id = R.string.signing_in), style = MaterialTheme.typography.labelLarge)
                } else {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(Color.White),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "G",
                            style = MaterialTheme.typography.labelLarge,
                            color = PencilBox.Mint.stroke
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Sign in with Google for Cloud Sync",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        } else {
            TextButton(
                onClick = {
                    onDismiss()
                    onSignOut()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("sign_out_sheet_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Logout,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(id = R.string.sign_out),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
    }
}
