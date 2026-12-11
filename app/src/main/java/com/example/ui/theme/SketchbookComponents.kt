package com.example.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.CustomSketchIcon
import com.example.ui.StepIconArtwork
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Tactile hand-colored storybook primary button filled with diagonal colored-pencil wax shading,
 * a subtle top cream highlight stroke, an organic hand-sketched outline, a warm paper shadow,
 * and a joyful spring press bounce designed for small hands.
 */
@Composable
fun SketchPrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    fillColor: Color = MaterialTheme.colorScheme.primary,
    strokeColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    contentColor: Color = Color(0xFFFFFDF7),
    cornerRadius: Dp = 22.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 22.dp, vertical = 14.dp),
    debounceTier: TapDebounceTier = TapDebounceTier.Standard,
    content: @Composable RowScope.() -> Unit
) {
    val sketch = LocalSketchbookColors.current
    val effectiveStroke = if (sketch.isDark) fillColor.copy(alpha = 0.95f) else strokeColor
    val shadowColor = if (sketch.isDark) Color(0x55090B12) else effectiveStroke.copy(alpha = 0.26f)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.95f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "primary_btn_bounce"
    )

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 56.dp, minHeight = 60.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .alpha(if (enabled) 1f else 0.55f)
            .drawWithCache {
                val cr = cornerRadius.toPx()
                val cornerRad = CornerRadius(cr, cr)
                val shadowOffset = Offset(3.dp.toPx(), 4.dp.toPx())
                onDrawBehind {
                    drawRoundRect(
                        color = shadowColor,
                        topLeft = shadowOffset,
                        size = size,
                        cornerRadius = cornerRad
                    )
                }
            }
            .clip(RoundedCornerShape(cornerRadius))
            .drawWithCache {
                val cr = cornerRadius.toPx()
                val clip = Path().apply {
                    addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(cr, cr)))
                }
                val lightHatchPath = Path()
                val darkHatchPath = Path()
                val gap = 11.dp.toPx().coerceAtLeast(10f)
                val shift = 4.dp.toPx()
                var sx = -size.height
                while (sx < size.width + size.height) {
                    lightHatchPath.moveTo(sx, size.height)
                    lightHatchPath.lineTo(sx + size.height * 0.65f, 0f)
                    darkHatchPath.moveTo(sx + shift, size.height)
                    darkHatchPath.lineTo(sx + shift + size.height * 0.65f, 0f)
                    sx += gap
                }
                val lightStroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                val darkStroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
                val lightColor = Color.White.copy(alpha = 0.13f)
                val darkColor = effectiveStroke.copy(alpha = 0.12f)
                val highlightColor = Color.White.copy(alpha = 0.28f)
                val highlightStart = Offset(cr * 0.6f, 5.dp.toPx())
                val highlightEnd = Offset((size.width - cr * 0.6f).coerceAtLeast(cr * 0.6f), 5.dp.toPx())
                val highlightWidth = 2.8.dp.toPx()

                onDrawBehind {
                    clipPath(clip) {
                        drawRect(color = fillColor)
                        drawPath(path = lightHatchPath, color = lightColor, style = lightStroke)
                        drawPath(path = darkHatchPath, color = darkColor, style = darkStroke)
                        drawLine(
                            color = highlightColor,
                            start = highlightStart,
                            end = highlightEnd,
                            strokeWidth = highlightWidth,
                            cap = StrokeCap.Round
                        )
                    }
                }
            }
            .debouncedClickable(
                interactionSource = interactionSource,
                indication = ripple(color = contentColor),
                enabled = enabled,
                role = Role.Button,
                debounceTier = debounceTier,
                onClick = onClick
            )
            .pencilBorder(
                color = effectiveStroke,
                cornerRadius = cornerRadius,
                strokeWidth = 2.5.dp,
                seed = 1.4f
            ),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            Row(
                modifier = Modifier.padding(contentPadding),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }
    }
}

/**
 * Warm cream-paper secondary button with subtle colored-pencil tint wash, hand-sketched outline,
 * kid-friendly touch height, and bouncy press animation.
 */
@Composable
fun SketchSecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tintColor: Color = MaterialTheme.colorScheme.primary,
    strokeColor: Color = tintColor,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    cornerRadius: Dp = 20.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
    debounceTier: TapDebounceTier = TapDebounceTier.Standard,
    content: @Composable RowScope.() -> Unit
) {
    val sketch = LocalSketchbookColors.current
    val basePaper = MaterialTheme.colorScheme.surface
    val shadowColor = if (sketch.isDark) Color(0x44090B12) else strokeColor.copy(alpha = 0.18f)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.96f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "secondary_btn_bounce"
    )

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 54.dp, minHeight = 56.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .alpha(if (enabled) 1f else 0.5f)
            .pencilWashBackground(
                paperBase = basePaper,
                washColor = tintColor,
                cornerRadius = cornerRadius,
                shadowColor = shadowColor,
                hatchAlpha = if (sketch.isDark) 0.15f else 0.11f
            )
            .clip(RoundedCornerShape(cornerRadius))
            .debouncedClickable(
                interactionSource = interactionSource,
                indication = ripple(color = strokeColor),
                enabled = enabled,
                role = Role.Button,
                debounceTier = debounceTier,
                onClick = onClick
            )
            .pencilBorder(
                color = strokeColor.copy(alpha = 0.88f),
                cornerRadius = cornerRadius,
                strokeWidth = 2.2.dp,
                seed = 2.1f
            ),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            Row(
                modifier = Modifier.padding(contentPadding),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }
    }
}

/**
 * Circular hand-sketched icon button (oversized >=52dp touch target) with bouncy press feel.
 */
@Composable
fun SketchIconButton(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    ringColor: Color = MaterialTheme.colorScheme.outline,
    washColor: Color = ringColor,
    buttonSize: Dp = 52.dp,
    ringSize: Dp = 44.dp,
    iconSize: Dp = 23.dp,
    debounceTier: TapDebounceTier = TapDebounceTier.Standard
) {
    val sketch = LocalSketchbookColors.current
    val paperFill = MaterialTheme.colorScheme.surface
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.92f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "icon_btn_bounce"
    )

    Box(
        modifier = modifier
            .size(buttonSize)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .alpha(if (enabled) 1f else 0.4f)
            .clip(CircleShape)
            .debouncedClickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, color = ringColor),
                enabled = enabled,
                role = Role.Button,
                debounceTier = debounceTier,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(ringSize)
                .clip(CircleShape)
                .pencilWashBackground(
                    paperBase = paperFill,
                    washColor = washColor,
                    cornerRadius = ringSize / 2f,
                    hatchAlpha = if (sketch.isDark) 0.18f else 0.14f
                )
                .pencilBorder(
                    color = ringColor.copy(alpha = 0.80f),
                    cornerRadius = ringSize / 2f,
                    strokeWidth = 1.9.dp,
                    seed = 3.2f
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

/**
 * Lightweight single-pass hand-sketched circular medallion background & ring (zero clipPath).
 */
private fun Modifier.sketchMedallionSurface(
    baseColor: Color,
    washColor: Color,
    strokeColor: Color,
    washAlpha: Float,
    dashed: Boolean,
    seed: Float
): Modifier = this.drawWithCache {
    val center = Offset(size.width / 2f, size.height / 2f)
    val sw = 2.dp.toPx()
    val radius = (size.minDimension / 2f - sw * 0.7f).coerceAtLeast(2f)
    val washBrush = Brush.linearGradient(
        colors = listOf(
            washColor.copy(alpha = washAlpha * 1.25f),
            washColor.copy(alpha = washAlpha * 0.45f),
            washColor.copy(alpha = washAlpha * 1.05f)
        ),
        start = Offset.Zero,
        end = Offset(size.width, size.height)
    )
    val wobbleAmp = if (dashed) 0.55.dp.toPx() else 0.75.dp.toPx()
    val segments = 16
    val ringPath = Path().apply {
        for (i in 0..segments) {
            val angle = (i * 360.0 / segments) * PI / 180.0
            val wobble = sin(i * 1.85f + seed) * wobbleAmp
            val r = radius + wobble
            val px = center.x + (cos(angle) * r).toFloat()
            val py = center.y + (sin(angle) * r).toFloat()
            if (i == 0) moveTo(px, py) else lineTo(px, py)
        }
        close()
    }
    val dashEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(12f, 9f), 0f) else null
    val coreStroke = Stroke(
        width = sw,
        cap = StrokeCap.Round,
        join = StrokeJoin.Round,
        pathEffect = dashEffect
    )
    val coreColor = strokeColor.copy(alpha = if (dashed) 0.78f else 0.90f)
    val softRingColor = strokeColor.copy(alpha = 0.24f)
    val softStroke = Stroke(width = sw * 1.65f, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = dashEffect)

    onDrawBehind {
        drawCircle(color = baseColor, radius = radius, center = center)
        drawCircle(brush = washBrush, radius = radius, center = center)
        drawPath(path = ringPath, color = softRingColor, style = softStroke)
        drawPath(path = ringPath, color = coreColor, style = coreStroke)
    }
}

/**
 * Hand-shaded colored-pencil circular medallion behind a Material icon.
 */
@Composable
fun SketchIconBadge(
    icon: ImageVector,
    contentDescription: String?,
    swatch: PencilSwatch,
    size: Dp = 46.dp,
    iconSize: Dp = 25.dp,
    dashed: Boolean = false,
    modifier: Modifier = Modifier
) {
    val sketch = LocalSketchbookColors.current
    val base = if (sketch.isDark) swatch.tintDark else Color(0xFFFFFDF7)

    Box(
        modifier = modifier
            .size(size)
            .sketchMedallionSurface(
                baseColor = base,
                washColor = swatch.fill,
                strokeColor = swatch.stroke,
                washAlpha = if (sketch.isDark) 0.28f else 0.26f,
                dashed = dashed,
                seed = (swatch.key.hashCode() and 0xFF) * 0.1f
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (sketch.isDark) swatch.fill else swatch.stroke,
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * Hand-shaded colored-pencil circular medallion supporting BOTH built-in Material icons
 * and user-drawn custom sketchbook icons.
 */
@Composable
fun SketchStepIconBadge(
    iconKey: String,
    customIconsByKey: Map<String, CustomSketchIcon>,
    contentDescription: String?,
    swatch: PencilSwatch,
    size: Dp = 46.dp,
    iconSize: Dp = 26.dp,
    dashed: Boolean = false,
    modifier: Modifier = Modifier
) {
    val sketch = LocalSketchbookColors.current
    val isCustom = CustomSketchIcon.isCustomIconKey(iconKey) && customIconsByKey.containsKey(iconKey)
    val isEmoji = com.example.domain.EmojiIconCodec.isEmojiIconKey(iconKey)
    val base = if (isCustom) {
        Color(0xFFFFFDF7)
    } else if (sketch.isDark) {
        swatch.tintDark
    } else {
        Color(0xFFFFFDF7)
    }

    Box(
        modifier = modifier
            .size(size)
            .sketchMedallionSurface(
                baseColor = base,
                washColor = swatch.fill,
                strokeColor = swatch.stroke,
                washAlpha = if (isCustom) 0.10f else if (sketch.isDark) 0.28f else 0.26f,
                dashed = dashed,
                seed = (swatch.key.hashCode() and 0xFF) * 0.1f
            ),
        contentAlignment = Alignment.Center
    ) {
        StepIconArtwork(
            iconKey = iconKey,
            customIconsByKey = customIconsByKey,
            tint = if (sketch.isDark) swatch.fill else swatch.stroke,
            contentDescription = contentDescription,
            modifier = Modifier.size(
                when {
                    isCustom -> size * 0.80f
                    isEmoji -> size * 0.72f
                    else -> iconSize
                }
            )
        )
    }
}

/**
 * Hand-scribbled colored-pencil smudge circle used in color pickers instead of flat circles.
 */
@Composable
fun ColoredPencilSwatchCircle(
    fillColor: Color,
    strokeColor: Color,
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    checkTint: Color = Color(0xFFFFFDF7),
    debounceTier: TapDebounceTier = TapDebounceTier.Standard
) {
    val selectionRing = MaterialTheme.colorScheme.onBackground

    Box(
        modifier = modifier
            .size(56.dp)
            .clip(CircleShape)
            .debouncedClickable(
                role = Role.RadioButton,
                debounceTier = debounceTier,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(50.dp)
                .drawWithCache {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val radius = size.minDimension * 0.39f
                    val dabColor = fillColor.copy(alpha = 0.88f)
                    val clipCircle = Path().apply {
                        addOval(
                            Rect(
                                left = center.x - radius,
                                top = center.y - radius,
                                right = center.x + radius,
                                bottom = center.y + radius
                            )
                        )
                    }
                    val scribblePath = Path().apply {
                        var sx = -radius * 2f
                        val gap = 7.dp.toPx().coerceAtLeast(6f)
                        while (sx < radius * 3.5f) {
                            moveTo(center.x - radius + sx, center.y + radius)
                            lineTo(center.x - radius + sx + radius * 1.15f, center.y - radius)
                            sx += gap
                        }
                    }
                    val scribbleStroke = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                    val scribbleColor = Color.White.copy(alpha = 0.20f)

                    val ringPath = Path()
                    val segments = 20
                    for (i in 0..segments) {
                        val angle = (i * 360.0 / segments) * PI / 180.0
                        val wobble = sin(i * 1.9f) * 0.9.dp.toPx()
                        val r = radius + wobble
                        val px = center.x + (cos(angle) * r).toFloat()
                        val py = center.y + (sin(angle) * r).toFloat()
                        if (i == 0) ringPath.moveTo(px, py) else ringPath.lineTo(px, py)
                    }
                    val ringStroke = Stroke(width = 2.1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

                    val outerPath = if (selected) {
                        Path().apply {
                            val outerR = radius + 4.2.dp.toPx()
                            for (i in 0..segments) {
                                val angle = (i * 360.0 / segments) * PI / 180.0
                                val wobble = cos(i * 1.7f) * 0.85.dp.toPx()
                                val r = outerR + wobble
                                val px = center.x + (cos(angle) * r).toFloat()
                                val py = center.y + (sin(angle) * r).toFloat()
                                if (i == 0) moveTo(px, py) else lineTo(px, py)
                            }
                        }
                    } else {
                        null
                    }
                    val outerStroke = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

                    onDrawBehind {
                        drawCircle(color = dabColor, radius = radius, center = center)
                        clipPath(clipCircle) {
                            drawPath(path = scribblePath, color = scribbleColor, style = scribbleStroke)
                        }
                        drawPath(path = ringPath, color = strokeColor, style = ringStroke)
                        if (outerPath != null) {
                            drawPath(path = outerPath, color = selectionRing, style = outerStroke)
                        }
                    }
                }
        )

        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = label,
                tint = checkTint,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}
