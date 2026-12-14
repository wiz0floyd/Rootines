package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.Routine
import com.example.domain.RoutineReminderCalculator
import com.example.timer.NotificationSettings
import com.example.ui.theme.AccessibleContrast
import com.example.ui.theme.SketchDivider
import com.example.ui.theme.SketchPrimaryButton
import com.example.ui.theme.SketchSecondaryButton
import com.example.ui.theme.debouncedClick
import com.example.ui.theme.pencilBorder
import com.example.ui.theme.pencilWashBackground
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Per-device Notification Settings bottom sheet with WCAG 2.1 AA contrast, merged full-row
 * toggleable Role.Switch controls, progressive disclosure when muted, and exact-alarm guidance.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NotificationSettingsSheetContent(
    settings: NotificationSettings,
    routines: List<Routine>,
    hasNotificationPermission: Boolean,
    canScheduleExactAlarms: Boolean,
    onUpdateSettings: ((NotificationSettings) -> NotificationSettings) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenSystemNotificationSettings: () -> Unit
) {
    val accessible = AccessibleContrast.rememberUiColors()
    val reminderRoutines = remember(routines) {
        routines.filter { it.targetTimeEnabled && it.startReminderEnabled && it.segments.isNotEmpty() }
    }
    val nextTimeFmt = remember { SimpleDateFormat("EEE h:mm a", Locale.getDefault()) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (settings.allNotificationsEnabled) Icons.Rounded.Notifications else Icons.Rounded.NotificationsOff,
                contentDescription = null,
                tint = accessible.accentIcon,
                modifier = Modifier.size(28.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(id = R.string.notification_settings_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    text = "Saved per device so phones and kids' tablets can differ.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (!hasNotificationPermission) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .pencilWashBackground(
                        paperBase = MaterialTheme.colorScheme.errorContainer,
                        washColor = MaterialTheme.colorScheme.error,
                        cornerRadius = 18.dp,
                        hatchAlpha = 0.08f
                    )
                    .pencilBorder(
                        color = accessible.destructiveText,
                        cornerRadius = 18.dp,
                        strokeWidth = 1.8.dp
                    )
                    .padding(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Notifications are blocked by Android",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                    Text(
                        text = "Allow notifications so live timers and start-time reminders can appear.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    SketchPrimaryButton(
                        onClick = onRequestNotificationPermission,
                        fillColor = accessible.primaryActionFill,
                        strokeColor = accessible.selectedChipBorder,
                        contentColor = accessible.onPrimaryAction,
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("notif_grant_permission_button")
                    ) {
                        Text("Allow Notifications", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        // Master Switch Card
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .pencilBorder(
                    color = if (settings.allNotificationsEnabled) accessible.selectedChipBorder else accessible.unselectedChipBorder,
                    cornerRadius = 20.dp,
                    strokeWidth = 2.dp
                )
        ) {
            NotificationToggleRow(
                title = "Allow Rootines Notifications",
                subtitle = if (settings.allNotificationsEnabled) {
                    "Active on this device"
                } else {
                    "All notifications and start reminders are muted on this device"
                },
                checked = settings.allNotificationsEnabled,
                onCheckedChange = { enabled ->
                    onUpdateSettings { it.copy(allNotificationsEnabled = enabled) }
                },
                modifier = Modifier.testTag("notif_master_switch")
            )
        }

        // Progressive disclosure: collapse category controls cleanly when muted
        AnimatedVisibility(visible = settings.allNotificationsEnabled) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    text = "What You Receive",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() }
                )

                // Unified grouped card with hairline dividers (zero heavy nested box clutter)
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .pencilBorder(
                            color = accessible.cardBorder,
                            cornerRadius = 22.dp,
                            strokeWidth = 1.8.dp
                        )
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        NotificationToggleRow(
                            title = "Live Routine Timer",
                            subtitle = "Ongoing countdown bar with Done & Pause buttons while running",
                            checked = settings.activeTimerNotificationEnabled,
                            onCheckedChange = { v ->
                                onUpdateSettings { it.copy(activeTimerNotificationEnabled = v) }
                            },
                            modifier = Modifier.testTag("notif_active_timer_switch")
                        )
                        SketchDivider(color = accessible.unselectedChipBorder.copy(alpha = 0.35f))
                        NotificationToggleRow(
                            title = "Routine Celebrations",
                            subtitle = "Celebration alert when a routine completes from the notification",
                            checked = settings.completionNotificationsEnabled,
                            onCheckedChange = { v ->
                                onUpdateSettings { it.copy(completionNotificationsEnabled = v) }
                            },
                            modifier = Modifier.testTag("notif_completion_switch")
                        )
                        SketchDivider(color = accessible.unselectedChipBorder.copy(alpha = 0.35f))
                        NotificationToggleRow(
                            title = "Step Overtime Alerts",
                            subtitle = "Heads-up alert when a running step passes 00:00 into overtime",
                            checked = settings.stepOvertimeAlertsEnabled,
                            onCheckedChange = { v ->
                                onUpdateSettings { it.copy(stepOvertimeAlertsEnabled = v) }
                            },
                            modifier = Modifier.testTag("notif_step_overtime_switch")
                        )
                        SketchDivider(color = accessible.unselectedChipBorder.copy(alpha = 0.35f))
                        NotificationToggleRow(
                            title = "Start-Time Reminders",
                            subtitle = "Notify when a scheduled routine should start to finish on time",
                            checked = settings.startTimeRemindersEnabled,
                            onCheckedChange = { v ->
                                onUpdateSettings { it.copy(startTimeRemindersEnabled = v) }
                            },
                            modifier = Modifier.testTag("notif_start_reminders_switch")
                        )
                    }
                }

                // Progressive disclosure: Lead-time & upcoming summary only when Start-Time Reminders ON
                AnimatedVisibility(visible = settings.startTimeRemindersEnabled) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Default Reminder Lead Time",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.semantics { heading() }
                        )
                        Text(
                            text = "Used by any routine set to App Default. You can also customize individual routines.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Routine.REMINDER_LEAD_OPTIONS.forEach { mins ->
                                val label = if (mins == 0) "At start" else "$mins min early"
                                AccessibleChoicePill(
                                    label = label,
                                    selected = settings.defaultReminderLeadMinutes == mins,
                                    onClick = {
                                        onUpdateSettings { it.copy(defaultReminderLeadMinutes = mins) }
                                    },
                                    modifier = Modifier.testTag("notif_default_lead_$mins")
                                )
                            }
                        }

                        // Upcoming Scheduled Reminders Summary
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .pencilBorder(
                                    color = accessible.unselectedChipBorder,
                                    cornerRadius = 18.dp,
                                    strokeWidth = 1.4.dp
                                )
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = if (reminderRoutines.isEmpty()) {
                                        "No Start-Time Reminders Active"
                                    } else {
                                        "Scheduled Start Reminders (${reminderRoutines.size})"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (reminderRoutines.isEmpty()) {
                                    Text(
                                        text = "Edit any routine, enable Target Finish Time, and turn on Remind When to Start.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    reminderRoutines.forEach { r ->
                                        val nextOcc = RoutineReminderCalculator.computeNextOccurrence(
                                            routine = r,
                                            defaultLeadMinutes = settings.defaultReminderLeadMinutes
                                        )
                                        val nextStr = nextOcc?.let { nextTimeFmt.format(Date(it.triggerEpochMillis)) }
                                            ?: "Scheduled"
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = r.title,
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    text = "${r.formattedTargetDays()} · Finish by ${r.formattedTargetTime()}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Text(
                                                text = nextStr,
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                color = accessible.accentText
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (!canScheduleExactAlarms) {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .pencilBorder(
                                        color = accessible.cardBorder,
                                        cornerRadius = 18.dp,
                                        strokeWidth = 1.6.dp
                                    )
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Alarm,
                                            contentDescription = null,
                                            tint = accessible.accentIcon,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = "Exact Reminder Timing",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Text(
                                        text = "Reminders still fire automatically, or enable Alarms & Reminders for minute-accurate timing.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    SketchSecondaryButton(
                                        onClick = onOpenExactAlarmSettings,
                                        tintColor = accessible.cardBorder,
                                        strokeColor = accessible.cardBorder,
                                        contentColor = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier
                                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                            .testTag("notif_exact_alarm_button")
                                    ) {
                                        Text("Enable Exact Timing", style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        TextButton(
            onClick = debouncedClick(onClick = onOpenSystemNotificationSettings),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .testTag("notif_system_channels_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = null,
                tint = accessible.accentText,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "Android Notification Channel Settings",
                style = MaterialTheme.typography.labelLarge,
                color = accessible.accentText
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

/**
 * Full-row merged WCAG 2.1 AA toggle row (Role.Switch) with >= 56dp height and non-color On/Off cue.
 */
@Composable
fun NotificationToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clip(RoundedCornerShape(16.dp))
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        // onCheckedChange = null so the parent Row owns merged Role.Switch semantics
        Switch(
            checked = checked,
            onCheckedChange = null
        )
    }
}
