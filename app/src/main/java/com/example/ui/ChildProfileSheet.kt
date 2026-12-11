package com.example.ui

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ChildProfile
import com.example.data.CustomSketchIcon
import com.example.ui.theme.ColoredPencilSwatchCircle
import com.example.ui.theme.PencilBox
import com.example.ui.theme.SketchPrimaryButton
import com.example.ui.theme.SketchStepIconBadge
import com.example.ui.theme.debouncedClick
import com.example.ui.theme.debouncedClickable
import com.example.ui.theme.pencilBorder

@Composable
internal fun ChildProfileSheetContent(
    initialChild: ChildProfile?,
    canDelete: Boolean,
    customIconsByKey: Map<String, CustomSketchIcon>,
    onSave: (name: String, avatarIconKey: String, colorKey: String) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    var name by remember(initialChild?.id) { mutableStateOf(initialChild?.name ?: "") }
    var colorKey by remember(initialChild?.id) { mutableStateOf(initialChild?.colorKey ?: "mint") }
    var avatarIconKey by remember(initialChild?.id) { mutableStateOf(initialChild?.avatarIconKey ?: "star") }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val selectedSwatch = PencilBox.fromKey(colorKey)
    val isEditing = initialChild != null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SketchStepIconBadge(
                iconKey = avatarIconKey,
                customIconsByKey = customIconsByKey,
                contentDescription = name.ifBlank { "Child avatar" },
                swatch = selectedSwatch,
                size = 58.dp,
                iconSize = 30.dp
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isEditing) {
                        stringResource(id = R.string.edit_child_title)
                    } else {
                        stringResource(id = R.string.add_child_title)
                    },
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(id = R.string.child_profile_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(30) },
            label = { Text(stringResource(id = R.string.child_name_label)) },
            placeholder = { Text("e.g. Maya or Leo") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("child_name_input")
        )

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Pencil Color",
                style = MaterialTheme.typography.titleMedium
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ChildProfile.COLOR_OPTIONS.forEach { key ->
                    val swatch = PencilBox.fromKey(key)
                    ColoredPencilSwatchCircle(
                        fillColor = swatch.fill,
                        strokeColor = swatch.stroke,
                        selected = key == colorKey,
                        label = swatch.label,
                        onClick = { colorKey = key }
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Badge Icon",
                style = MaterialTheme.typography.titleMedium
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ChildProfile.AVATAR_OPTIONS.forEach { iconKey ->
                    val selected = iconKey == avatarIconKey
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .debouncedClickable { avatarIconKey = iconKey }
                            .pencilBorder(
                                color = if (selected) selectedSwatch.stroke else Color.Transparent,
                                cornerRadius = 18.dp,
                                strokeWidth = 2.5.dp
                            )
                            .padding(4.dp)
                            .testTag("child_avatar_$iconKey")
                    ) {
                        SketchStepIconBadge(
                            iconKey = iconKey,
                            customIconsByKey = customIconsByKey,
                            contentDescription = iconKey,
                            swatch = selectedSwatch,
                            size = 48.dp,
                            iconSize = 26.dp
                        )
                    }
                }
            }
        }

        SketchPrimaryButton(
            onClick = { onSave(name.trim(), avatarIconKey, colorKey) },
            enabled = name.trim().isNotEmpty(),
            fillColor = selectedSwatch.fill,
            strokeColor = selectedSwatch.stroke,
            contentColor = selectedSwatch.onFill,
            cornerRadius = 22.dp,
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .testTag("save_child_button")
        ) {
            Text(
                text = if (isEditing) {
                    stringResource(id = R.string.save_child_changes)
                } else {
                    stringResource(id = R.string.add_child_action)
                },
                style = MaterialTheme.typography.titleLarge
            )
        }

        if (isEditing && canDelete && onDelete != null) {
            TextButton(
                onClick = debouncedClick { showDeleteConfirm = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("delete_child_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Delete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(id = R.string.remove_child_profile),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }

    if (showDeleteConfirm && onDelete != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Remove ${initialChild?.name ?: "child"}?") },
            text = {
                Text("This removes ${initialChild?.name ?: "this child"}'s growing tree profile. Shared routines will stay available for your other children.")
            },
            confirmButton = {
                TextButton(
                    onClick = debouncedClick {
                        showDeleteConfirm = false
                        onDelete()
                    },
                    modifier = Modifier.testTag("confirm_delete_child_button")
                ) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = debouncedClick { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
