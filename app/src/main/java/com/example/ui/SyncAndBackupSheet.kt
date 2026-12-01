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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SyncProblem
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import com.example.data.CloudSyncState
import com.example.data.CloudSyncStatus
import com.example.ui.theme.PencilBox
import com.example.ui.theme.SketchDivider
import com.example.ui.theme.SketchIconBadge
import com.example.ui.theme.SketchPrimaryButton
import com.example.ui.theme.SketchSecondaryButton
import com.example.ui.theme.pencilBorder
import com.example.ui.theme.pencilWashBackground
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SyncAndBackupSheetContent(
    isCloudMode: Boolean,
    syncStatus: CloudSyncStatus = CloudSyncStatus(),
    isManualSyncing: Boolean = false,
    customIconCount: Int = 0,
    userEmail: String?,
    onSyncNowClick: () -> Unit = {},
    onExportBackupClick: () -> Unit,
    onRestoreBackupClick: () -> Unit,
    onExportCustomIconsClick: () -> Unit = {},
    onImportCustomIconsClick: () -> Unit = {},
    onSignedInFromLocal: () -> Unit,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    var isSigningIn by remember { mutableStateOf(false) }
    var signInError by remember { mutableStateOf<String?>(null) }

    val effectiveState = when {
        !isCloudMode -> null
        isManualSyncing -> CloudSyncState.SYNCING
        else -> syncStatus.state
    }

    val modeSwatch = when (effectiveState) {
        null -> PencilBox.Sky
        CloudSyncState.SYNCED -> PencilBox.Mint
        CloudSyncState.SYNCING -> PencilBox.Sky
        CloudSyncState.WAITING_FOR_CONNECTION -> PencilBox.Tangerine
        CloudSyncState.ERROR -> PencilBox.Coral
    }

    val modeIcon = when (effectiveState) {
        null -> Icons.Rounded.PhoneAndroid
        CloudSyncState.SYNCED -> Icons.Rounded.CloudDone
        CloudSyncState.SYNCING -> Icons.Rounded.CloudSync
        CloudSyncState.WAITING_FOR_CONNECTION -> Icons.Rounded.CloudOff
        CloudSyncState.ERROR -> Icons.Rounded.SyncProblem
    }

    val statusTitle = when (effectiveState) {
        null -> stringResource(id = R.string.on_device_mode)
        CloudSyncState.SYNCED -> stringResource(id = R.string.sync_status_synced)
        CloudSyncState.SYNCING -> stringResource(id = R.string.sync_status_syncing)
        CloudSyncState.WAITING_FOR_CONNECTION -> stringResource(id = R.string.sync_status_waiting)
        CloudSyncState.ERROR -> stringResource(id = R.string.sync_status_error)
    }

    val timeFormatter = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }
    val lastSyncedLabel = remember(syncStatus.lastSyncedAtMillis) {
        val ts = syncStatus.lastSyncedAtMillis ?: return@remember null
        val elapsed = System.currentTimeMillis() - ts
        if (elapsed < 45_000L) "Last synced just now"
        else "Last synced at ${timeFormatter.format(Date(ts))}"
    }

    val statusSubtitle = when (effectiveState) {
        null -> "Saved locally on this device. Back up anytime to a JSON file."
        CloudSyncState.SYNCED -> buildString {
            append(userEmail ?: "Signed in with Google")
            if (lastSyncedLabel != null) {
                append(" · ")
                append(lastSyncedLabel)
            }
        }
        CloudSyncState.SYNCING -> "Uploading your latest routine changes to cloud…"
        CloudSyncState.WAITING_FOR_CONNECTION -> if (!syncStatus.isOnline) {
            "Offline — changes are saved safely on this device and will upload once reconnected."
        } else {
            "Waiting to confirm cloud sync — tap Sync Now to check connection."
        }
        CloudSyncState.ERROR -> syncStatus.lastError
            ?: "Could not verify cloud sync. Your data stays safe on this device."
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(id = R.string.sync_and_backup),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface
        )

        // Current storage & live cloud sync status card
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
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    SketchIconBadge(
                        icon = modeIcon,
                        contentDescription = null,
                        swatch = modeSwatch,
                        size = 48.dp,
                        iconSize = 26.dp
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = statusTitle,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = statusSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (isCloudMode) {
                    SketchSecondaryButton(
                        onClick = onSyncNowClick,
                        enabled = !isManualSyncing,
                        tintColor = modeSwatch.fill,
                        strokeColor = modeSwatch.stroke,
                        cornerRadius = 16.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("sync_now_button")
                    ) {
                        if (isManualSyncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = modeSwatch.stroke
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(id = R.string.syncing_now),
                                style = MaterialTheme.typography.labelLarge
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Sync,
                                contentDescription = null,
                                tint = modeSwatch.stroke,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(id = R.string.sync_now),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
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

        // Custom Icons Pack Export & Import
        Text(
            text = "Custom Icons ($customIconCount saved)",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SketchSecondaryButton(
                onClick = {
                    onDismiss()
                    onExportCustomIconsClick()
                },
                enabled = customIconCount > 0,
                tintColor = PencilBox.Berry.fill,
                strokeColor = PencilBox.Berry.stroke,
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
                    .testTag("sheet_export_icons_button")
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, tint = PencilBox.Berry.stroke, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Download", style = MaterialTheme.typography.labelLarge)
            }

            SketchSecondaryButton(
                onClick = {
                    onDismiss()
                    onImportCustomIconsClick()
                },
                tintColor = PencilBox.Lavender.fill,
                strokeColor = PencilBox.Lavender.stroke,
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
                    .testTag("sheet_import_icons_button")
            ) {
                Icon(Icons.Rounded.Brush, contentDescription = null, tint = PencilBox.Lavender.stroke, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Upload Pack", style = MaterialTheme.typography.labelLarge)
            }
        }

        Text(
            text = if (isCloudMode) {
                "Export saves all routines, custom icons, and on-time tree stars to a .json file. You can also share or import custom icon packs separately."
            } else {
                "Export saves all routines, custom icons, and tree stars to a .json file you can store in Files or Drive."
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
