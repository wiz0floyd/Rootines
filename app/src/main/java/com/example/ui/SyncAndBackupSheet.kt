package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SyncProblem
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import com.example.R
import com.example.auth.onGoogleSignInClicked
import com.example.data.CloudSyncState
import com.example.data.CloudSyncStatus
import com.example.data.FirestorePayloadCodec
import com.example.data.Household
import com.example.ui.theme.LocalSketchbookColors
import com.example.ui.theme.PencilBox
import com.example.ui.theme.SketchDivider
import com.example.ui.theme.SketchIconBadge
import com.example.ui.theme.SketchIconButton
import com.example.ui.theme.SketchPrimaryButton
import com.example.ui.theme.SketchSecondaryButton
import com.example.ui.theme.TapDebounceTier
import com.example.ui.theme.debouncedClick
import com.example.ui.theme.debouncedClickable
import com.example.ui.theme.debouncedValueChange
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
    household: Household? = null,
    liveSyncEnabled: Boolean = true,
    isHouseholdBusy: Boolean = false,
    customIconCount: Int = 0,
    userEmail: String?,
    onSyncNowClick: () -> Unit = {},
    onToggleLiveSync: (Boolean) -> Unit = {},
    onUpdateHouseholdName: (String) -> Unit = {},
    onRegenerateJoinCode: () -> Unit = {},
    onJoinHouseholdByCode: (String, () -> Unit) -> Unit = { _, _ -> },
    onLeaveHousehold: () -> Unit = {},
    onShowMessage: (String) -> Unit = {},
    onOpenSyncDiagnostics: () -> Unit = {},
    onExportBackupClick: () -> Unit,
    onRestoreBackupClick: () -> Unit,
    onExportCustomIconsClick: () -> Unit = {},
    onImportCustomIconsClick: () -> Unit = {},
    onOpenDrawingSpace: () -> Unit = {},
    onSignedInFromLocal: () -> Unit,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sketch = LocalSketchbookColors.current
    val credentialManager = remember(context) { CredentialManager.create(context) }
    var isSigningIn by remember { mutableStateOf(false) }
    var signInError by remember { mutableStateOf<String?>(null) }

    var isEditingHouseholdName by remember { mutableStateOf(false) }
    var householdNameDraft by remember(household?.name) { mutableStateOf(household?.name ?: "Our Family") }
    var joinCodeInput by remember { mutableStateOf("") }
    var showLeaveConfirm by remember { mutableStateOf(false) }
    var diagTapCount by remember { mutableStateOf(0) }
    var lastDiagTapMillis by remember { mutableStateOf(0L) }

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

    val statusSubtitle = buildString {
        append(
            when (effectiveState) {
                null -> "Saved locally on this device. Back up anytime to a JSON file."
                CloudSyncState.SYNCED -> buildString {
                    append(userEmail ?: "Signed in with Google")
                    if (lastSyncedLabel != null) {
                        append(" · ")
                        append(lastSyncedLabel)
                    }
                }
                CloudSyncState.SYNCING -> "Syncing your routines and trees with cloud…"
                CloudSyncState.WAITING_FOR_CONNECTION -> if (!syncStatus.isOnline) {
                    "Offline — changes are saved safely on this device and will upload once reconnected."
                } else {
                    "Waiting to confirm cloud sync — tap Sync Now to check connection."
                }
                CloudSyncState.ERROR -> syncStatus.lastError
                    ?: "Could not verify cloud sync. Your data stays safe on this device."
            }
        )
        if (isCloudMode && syncStatus.protectedLocalItemCount > 0) {
            append(" · ")
            append(syncStatus.protectedLocalItemCount)
            append(if (syncStatus.protectedLocalItemCount == 1) " local item protected" else " local items protected")
        }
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

        // 1. Current storage & live cloud sync status card (tap status 5 times for hidden Sync Diagnostics)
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .debouncedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            debounceTier = TapDebounceTier.Stepper
                        ) {
                            val now = System.currentTimeMillis()
                            val nextCount = if (now - lastDiagTapMillis > 4_000L) 1 else diagTapCount + 1
                            lastDiagTapMillis = now
                            if (nextCount >= 5) {
                                diagTapCount = 0
                                onOpenSyncDiagnostics()
                            } else {
                                diagTapCount = nextCount
                                if (nextCount >= 3) {
                                    val remaining = 5 - nextCount
                                    onShowMessage(
                                        "$remaining more tap${if (remaining == 1) "" else "s"} for Sync Diagnostics"
                                    )
                                }
                            }
                        }
                        .testTag("sync_status_card_header"),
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

        // 2. Pro Live Routine Sync Card (Cloud Mode)
        if (isCloudMode) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .pencilWashBackground(
                        paperBase = MaterialTheme.colorScheme.surface,
                        washColor = PencilBox.Gold.fill,
                        cornerRadius = 20.dp,
                        hatchAlpha = if (liveSyncEnabled) 0.16f else 0.06f
                    )
                    .pencilBorder(
                        color = if (liveSyncEnabled) PencilBox.Gold.stroke else MaterialTheme.colorScheme.outline,
                        cornerRadius = 20.dp,
                        strokeWidth = 2.dp,
                        seed = 3.1f
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SketchIconBadge(
                        icon = Icons.Rounded.Sensors,
                        contentDescription = null,
                        swatch = PencilBox.Gold,
                        size = 46.dp,
                        iconSize = 24.dp
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = stringResource(id = R.string.live_sync_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = PencilBox.Gold.fill
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = PencilBox.Gold.onFill,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = stringResource(id = R.string.pro_badge),
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = PencilBox.Gold.onFill
                                    )
                                }
                            }
                        }
                        Text(
                            text = stringResource(id = R.string.live_sync_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = liveSyncEnabled,
                        onCheckedChange = debouncedValueChange(onValueChange = onToggleLiveSync),
                        modifier = Modifier.testTag("pro_live_sync_switch")
                    )
                }
            }

            // 3. Family Household Sharing Card
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .pencilWashBackground(
                        paperBase = MaterialTheme.colorScheme.surface,
                        washColor = PencilBox.Lavender.fill,
                        cornerRadius = 22.dp,
                        hatchAlpha = 0.12f
                    )
                    .pencilBorder(
                        color = PencilBox.Lavender.stroke,
                        cornerRadius = 22.dp,
                        strokeWidth = 2.dp,
                        seed = 4.4f
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SketchIconBadge(
                            icon = Icons.Rounded.Group,
                            contentDescription = null,
                            swatch = PencilBox.Lavender,
                            size = 46.dp,
                            iconSize = 24.dp
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = household?.name?.ifBlank { "Our Family" }
                                    ?: stringResource(id = R.string.household_sharing_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${household?.memberCount ?: 1} caregiver${if ((household?.memberCount ?: 1) == 1) "" else "s"} connected",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        SketchIconButton(
                            onClick = {
                                householdNameDraft = household?.name ?: "Our Family"
                                isEditingHouseholdName = !isEditingHouseholdName
                            },
                            icon = Icons.Rounded.Edit,
                            contentDescription = "Rename household",
                            tint = PencilBox.Lavender.stroke,
                            ringColor = PencilBox.Lavender.stroke,
                            washColor = PencilBox.Lavender.fill,
                            buttonSize = 48.dp,
                            ringSize = 40.dp,
                            iconSize = 19.dp,
                            modifier = Modifier.testTag("edit_household_name_button")
                        )
                    }

                    if (isEditingHouseholdName) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = householdNameDraft,
                                onValueChange = { householdNameDraft = it.take(40) },
                                label = { Text("Household name") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("household_name_input")
                            )
                            SketchIconButton(
                                onClick = {
                                    onUpdateHouseholdName(householdNameDraft)
                                    isEditingHouseholdName = false
                                },
                                enabled = householdNameDraft.trim().isNotEmpty() && !isHouseholdBusy,
                                icon = Icons.Rounded.Check,
                                contentDescription = "Save household name",
                                tint = PencilBox.Mint.stroke,
                                ringColor = PencilBox.Mint.stroke,
                                washColor = PencilBox.Mint.fill,
                                modifier = Modifier.testTag("save_household_name_button")
                            )
                        }
                    }

                    // Connected caregiver chips
                    val memberNames = household?.memberNames?.values?.filter { it.isNotBlank() } ?: emptyList()
                    if (memberNames.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            memberNames.forEach { memberName ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Person,
                                            contentDescription = null,
                                            tint = PencilBox.Lavender.stroke,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = memberName,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Join Code Display Box
                    val rawCode = household?.joinCode.orEmpty()
                    val displayCode = household?.formattedJoinCode?.ifBlank { "······" } ?: "······"
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .pencilBorder(
                                color = PencilBox.Lavender.stroke.copy(alpha = 0.65f),
                                cornerRadius = 16.dp,
                                strokeWidth = 1.6.dp,
                                dashed = true
                            )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "HOUSEHOLD JOIN CODE",
                                style = MaterialTheme.typography.labelSmall,
                                color = PencilBox.Lavender.stroke
                            )
                            Text(
                                text = displayCode,
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    letterSpacing = 3.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.testTag("household_join_code_text")
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                SketchSecondaryButton(
                                    onClick = {
                                        if (rawCode.isNotBlank()) {
                                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            clipboard?.setPrimaryClip(ClipData.newPlainText("Rootines Join Code", rawCode))
                                            onShowMessage("Copied household code $displayCode!")
                                        }
                                    },
                                    enabled = rawCode.isNotBlank(),
                                    tintColor = PencilBox.Sky.fill,
                                    strokeColor = PencilBox.Sky.stroke,
                                    cornerRadius = 14.dp,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("copy_join_code_button")
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = PencilBox.Sky.stroke, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(id = R.string.copy_code), style = MaterialTheme.typography.labelMedium)
                                }

                                SketchSecondaryButton(
                                    onClick = {
                                        if (rawCode.isNotBlank()) {
                                            val shareText = "Join our Rootines family household! Open Rootines -> Sync & Backup -> Join Another Household and enter code: $displayCode"
                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_SUBJECT, "Rootines Household Code")
                                                putExtra(Intent.EXTRA_TEXT, shareText)
                                            }
                                            context.startActivity(Intent.createChooser(shareIntent, "Share Household Code"))
                                        }
                                    },
                                    enabled = rawCode.isNotBlank(),
                                    tintColor = PencilBox.Mint.fill,
                                    strokeColor = PencilBox.Mint.stroke,
                                    cornerRadius = 14.dp,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("share_join_code_button")
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, tint = PencilBox.Mint.stroke, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(id = R.string.share_code), style = MaterialTheme.typography.labelMedium)
                                }

                                SketchSecondaryButton(
                                    onClick = onRegenerateJoinCode,
                                    enabled = !isHouseholdBusy,
                                    tintColor = PencilBox.Lavender.fill,
                                    strokeColor = PencilBox.Lavender.stroke,
                                    cornerRadius = 14.dp,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("regenerate_join_code_button")
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = PencilBox.Lavender.stroke, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(id = R.string.new_code), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }

                    Text(
                        text = stringResource(id = R.string.household_code_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    SketchDivider(color = PencilBox.Lavender.stroke.copy(alpha = 0.3f))

                    // Join Another Household inline form
                    Text(
                        text = stringResource(id = R.string.join_household_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    val normalizedJoin = FirestorePayloadCodec.normalizeJoinCode(joinCodeInput)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = joinCodeInput,
                            onValueChange = { raw ->
                                joinCodeInput = raw.uppercase(Locale.US)
                                    .filter { it.isLetterOrDigit() || it == '-' }
                                    .take(7)
                            },
                            placeholder = { Text(stringResource(id = R.string.join_code_placeholder)) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("join_household_code_input")
                        )
                        SketchPrimaryButton(
                            onClick = {
                                onJoinHouseholdByCode(normalizedJoin) {
                                    joinCodeInput = ""
                                }
                            },
                            enabled = normalizedJoin.length == 6 && !isHouseholdBusy,
                            fillColor = PencilBox.Lavender.fill,
                            strokeColor = PencilBox.Lavender.stroke,
                            contentColor = PencilBox.Lavender.onFill,
                            cornerRadius = 16.dp,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            modifier = Modifier
                                .height(54.dp)
                                .testTag("join_household_submit_button")
                        ) {
                            if (isHouseholdBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = PencilBox.Lavender.onFill,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(Icons.Rounded.GroupAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Join", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }

                    if ((household?.memberCount ?: 1) > 1) {
                        TextButton(
                            onClick = debouncedClick { showLeaveConfirm = true },
                            enabled = !isHouseholdBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("leave_household_button")
                        ) {
                            Text(
                                text = stringResource(id = R.string.leave_household_button),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }

        // 4. Manual File Backup & Restore Section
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

        SketchSecondaryButton(
            onClick = {
                onDismiss()
                onOpenDrawingSpace()
            },
            tintColor = PencilBox.Berry.fill,
            strokeColor = PencilBox.Berry.stroke,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("sheet_open_drawing_space_button")
        ) {
            Icon(Icons.Rounded.Brush, contentDescription = null, tint = PencilBox.Berry.stroke, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Open Drawing Space", style = MaterialTheme.typography.labelLarge)
        }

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
                "Export saves all children, routines, custom icons, and tree stars to a .json file."
            } else {
                "Export saves all children, routines, custom icons, and tree stars to a .json file you can store in Files or Drive."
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
                        text = "Sign in with Google for Cloud & Household Sync",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        } else {
            TextButton(
                onClick = debouncedClick {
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

    if (showLeaveConfirm) {
        AlertDialog(
            onDismissRequest = { showLeaveConfirm = false },
            title = { Text("Leave \"${household?.name ?: "shared household"}\"?") },
            text = {
                Text("You will disconnect from this shared household and start your own family space. Other members keep all shared routines.")
            },
            confirmButton = {
                TextButton(
                    onClick = debouncedClick {
                        showLeaveConfirm = false
                        onLeaveHousehold()
                    },
                    modifier = Modifier.testTag("confirm_leave_household_button")
                ) {
                    Text("Leave", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = debouncedClick { showLeaveConfirm = false }) {
                    Text("Stay")
                }
            }
        )
    }
}
