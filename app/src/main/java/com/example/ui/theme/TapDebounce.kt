package com.example.ui.theme

import android.os.SystemClock
import androidx.compose.foundation.Indication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role

/**
 * Tiered anti-double-tap cooldown windows tuned for toddler fingers and parent controls.
 *
 * - [Stepper]: Shorter window for repeat-tap +/- numeric adjustments and sketchpad Undo.
 * - [Standard]: Default window for all buttons, cards, tiles, chips, toggles, and dialogs.
 * - [DoneAction]: Extended window for step-completing actions (e.g. "All Done!") to prevent
 *   accidental double-skips or palm grazes on neighboring controls.
 */
enum class TapDebounceTier(val cooldownMs: Long) {
    Stepper(250L),
    Standard(500L),
    DoneAction(1000L)
}

/**
 * Shared leading-edge tap cooldown guard backed by a monotonic clock.
 *
 * When a tap succeeds, [lockedUntilUptimeMs] is set to `now + tier.cooldownMs`.
 * Any tap on any button or clickable tile before that deadline is silently ignored
 * without extending the cooldown window.
 */
class TapDebouncer(
    private val clockMs: () -> Long = { SystemClock.uptimeMillis() }
) {
    @Volatile
    private var lockedUntilUptimeMs: Long = Long.MIN_VALUE

    @Synchronized
    fun tryAcquire(tier: TapDebounceTier = TapDebounceTier.Standard): Boolean {
        val now = clockMs()
        if (now < lockedUntilUptimeMs) {
            return false
        }
        lockedUntilUptimeMs = now + tier.cooldownMs
        return true
    }

    fun runIfAllowed(
        tier: TapDebounceTier = TapDebounceTier.Standard,
        action: () -> Unit
    ) {
        if (tryAcquire(tier)) {
            action()
        }
    }

    @Synchronized
    fun reset() {
        lockedUntilUptimeMs = Long.MIN_VALUE
    }
}

/**
 * Process-wide shared debouncer so accidental multi-finger / palm taps across
 * screens, bottom sheets, and alert dialogs share one unified cooldown window.
 */
val AppTapDebouncer = TapDebouncer()

val LocalTapDebouncer = staticCompositionLocalOf { AppTapDebouncer }

/**
 * Debounced equivalent of [Modifier.clickable] using the shared [LocalTapDebouncer].
 */
@Composable
fun Modifier.debouncedClickable(
    enabled: Boolean = true,
    onClickLabel: String? = null,
    role: Role? = null,
    debounceTier: TapDebounceTier = TapDebounceTier.Standard,
    onClick: () -> Unit
): Modifier {
    val debouncer = LocalTapDebouncer.current
    return this.clickable(
        enabled = enabled,
        onClickLabel = onClickLabel,
        role = role,
        onClick = { debouncer.runIfAllowed(debounceTier, onClick) }
    )
}

/**
 * Debounced equivalent of [Modifier.clickable] with explicit interactionSource & indication.
 */
@Composable
fun Modifier.debouncedClickable(
    interactionSource: MutableInteractionSource?,
    indication: Indication?,
    enabled: Boolean = true,
    onClickLabel: String? = null,
    role: Role? = null,
    debounceTier: TapDebounceTier = TapDebounceTier.Standard,
    onClick: () -> Unit
): Modifier {
    val debouncer = LocalTapDebouncer.current
    return this.clickable(
        interactionSource = interactionSource,
        indication = indication,
        enabled = enabled,
        onClickLabel = onClickLabel,
        role = role,
        onClick = { debouncer.runIfAllowed(debounceTier, onClick) }
    )
}

/**
 * Wraps a click lambda (for Material 3 Button, TextButton, IconButton, FilterChip, etc.)
 * with the shared [LocalTapDebouncer].
 */
@Composable
fun debouncedClick(
    debounceTier: TapDebounceTier = TapDebounceTier.Standard,
    onClick: () -> Unit
): () -> Unit {
    val debouncer = LocalTapDebouncer.current
    return { debouncer.runIfAllowed(debounceTier, onClick) }
}

/**
 * Wraps a value-change callback (for Material 3 Switch, Checkbox, etc.)
 * with the shared [LocalTapDebouncer].
 */
@Composable
fun <T> debouncedValueChange(
    debounceTier: TapDebounceTier = TapDebounceTier.Standard,
    onValueChange: (T) -> Unit
): (T) -> Unit {
    val debouncer = LocalTapDebouncer.current
    return { value -> debouncer.runIfAllowed(debounceTier) { onValueChange(value) } }
}
