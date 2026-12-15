package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.ParentGateChallenge
import com.example.ui.theme.AccessibleContrast
import com.example.ui.theme.SketchSecondaryButton
import com.example.ui.theme.debouncedClick
import com.example.ui.theme.pencilBorder
import com.example.ui.theme.pencilWashBackground

/**
 * WCAG 2.1 AA friendly arithmetic Parent Gate modal sheet.
 * Uses 4 large >= 48dp single-tap answer pills instead of hold-only gestures so it stays
 * effortless for adults and 100% TalkBack/motor accessible while keeping toddlers out.
 */
@Composable
fun ParentGateSheetContent(
    initialChallenge: ParentGateChallenge = remember { ParentGateChallenge.generate() },
    nextChallenge: () -> ParentGateChallenge = { ParentGateChallenge.generate() },
    onUnlocked: () -> Unit,
    onCancel: () -> Unit
) {
    val accessible = AccessibleContrast.rememberUiColors()
    var challenge by remember(initialChallenge) { mutableStateOf(initialChallenge) }
    var showError by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 10.dp)
            .testTag("parent_gate_sheet"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Shield,
                contentDescription = null,
                tint = accessible.accentIcon,
                modifier = Modifier.size(30.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(id = R.string.parent_gate_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    text = stringResource(id = R.string.parent_gate_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .pencilWashBackground(
                    paperBase = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    washColor = accessible.cardBorder,
                    cornerRadius = 20.dp,
                    hatchAlpha = 0.08f
                )
                .pencilBorder(
                    color = accessible.cardBorder,
                    cornerRadius = 20.dp,
                    strokeWidth = 1.8.dp
                )
                .padding(horizontal = 20.dp, vertical = 18.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = challenge.questionText,
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("parent_gate_question")
            )
        }

        if (showError) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer
            ) {
                Text(
                    text = stringResource(id = R.string.parent_gate_try_again),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .testTag("parent_gate_error_text")
                )
            }
        }

        val rows = challenge.options.chunked(2)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            rows.forEachIndexed { rowIdx, pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    pair.forEachIndexed { colIdx, optionValue ->
                        val flatIdx = rowIdx * 2 + colIdx
                        SketchSecondaryButton(
                            onClick = {
                                if (challenge.isCorrect(optionValue)) {
                                    showError = false
                                    onUnlocked()
                                } else {
                                    showError = true
                                    challenge = nextChallenge()
                                }
                            },
                            tintColor = accessible.cardBorder,
                            strokeColor = accessible.cardBorder,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            cornerRadius = 20.dp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minWidth = 48.dp, minHeight = 56.dp)
                                .testTag("parent_gate_option_$flatIdx")
                        ) {
                            Text(
                                text = optionValue.toString(),
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                }
            }
        }

        TextButton(
            onClick = debouncedClick(onClick = onCancel),
            modifier = Modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .testTag("parent_gate_cancel_button")
        ) {
            Text(
                text = "Cancel",
                style = MaterialTheme.typography.titleMedium,
                color = accessible.accentText
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
    }
}
