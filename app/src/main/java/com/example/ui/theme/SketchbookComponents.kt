package com.example.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Tactile hand-colored storybook primary button filled with diagonal colored-pencil wax shading,
 * a subtle top cream highlight stroke, an organic hand-sketched outline, and a warm paper shadow.
 */
@Composable
fun SketchPrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    fillColor: Color = MaterialTheme.colorScheme.primary,
    strokeColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    contentColor: Color = Color(0xFFFFFDF7),
    cornerRadius: Dp = 20.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    content: @Composable RowScope.() -> Unit
) {
    val sketch = LocalSketchbookColors.current
    val effectiveStroke = if (sketch.isDark) fillColor.copy(alpha = 0.95f) else strokeColor
    val shadowColor = if (sketch.isDark) Color(0x55090B12) else effectiveStroke.copy(alpha = 0.24f)

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 52.dp)
            .alpha(if (enabled) 1f else 0.55f)
            .drawBehind {
                val cr = cornerRadius.toPx()
                // Warm cardstock offset shadow
                drawRoundRect(
                    color = shadowColor,
                    topLeft = Offset(2.5.dp.toPx(), 3.5.dp.toPx()),
                    size = size,
                    cornerRadius = CornerRadius(cr, cr)
                )
            }
            .clip(RoundedCornerShape(cornerRadius))
            .drawBehind {
                val cr = cornerRadius.toPx()
                val clip = Path().apply {
                    addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(cr, cr)))
                }
                clipPath(clip) {
                    drawRect(color = fillColor)
                    // Diagonal wax-pencil shading texture
                    val gap = 10.dp.toPx()
                    var sx = -size.height
                    var i = 0
                    while (sx < size.width + size.height) {
                        drawLine(
                            color = Color.White.copy(alpha = if (i % 2 == 0) 0.16f else 0.08f),
                            start = Offset(sx, size.height),
                            end = Offset(sx + size.height * 0.65f, 0f),
                            strokeWidth = 3.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = effectiveStroke.copy(alpha = 0.12f),
                            start = Offset(sx + 4.dp.toPx(), size.height),
                            end = Offset(sx + 4.dp.toPx() + size.height * 0.65f, 0f),
                            strokeWidth = 1.8.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        sx += gap
                        i++
                    }
                    // Gentle hand-drawn top cream highlight
                    drawLine(
                        color = Color.White.copy(alpha = 0.28f),
                        start = Offset(cr * 0.6f, 5.dp.toPx()),
                        end = Offset((size.width - cr * 0.6f).coerceAtLeast(cr * 0.6f), 5.dp.toPx()),
                        strokeWidth = 2.6.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .pencilBorder(
                color = effectiveStroke,
                cornerRadius = cornerRadius,
                strokeWidth = 2.2.dp,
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
 * Warm cream-paper secondary button with subtle colored-pencil tint wash and hand-sketched outline.
 */
@Composable
fun SketchSecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tintColor: Color = MaterialTheme.colorScheme.primary,
    strokeColor: Color = tintColor,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    cornerRadius: Dp = 18.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    content: @Composable RowScope.() -> Unit
) {
    val sketch = LocalSketchbookColors.current
    val basePaper = MaterialTheme.colorScheme.surface
    val shadowColor = if (sketch.isDark) Color(0x44090B12) else strokeColor.copy(alpha = 0.16f)

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 50.dp)
            .alpha(if (enabled) 1f else 0.5f)
            .pencilWashBackground(
                paperBase = basePaper,
                washColor = tintColor,
                cornerRadius = cornerRadius,
                shadowColor = shadowColor,
                hatchAlpha = if (sketch.isDark) 0.14f else 0.10f
            )
            .clip(RoundedCornerShape(cornerRadius))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .pencilBorder(
                color = strokeColor.copy(alpha = 0.85f),
                cornerRadius = cornerRadius,
                strokeWidth = 2.dp,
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
 * Circular hand-sketched icon button (guaranteed >=48dp touch target) for secondary actions
 * such as theme toggle, sync, copy, and delete.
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
    iconSize: Dp = 21.dp
) {
    val sketch = LocalSketchbookColors.current
    val paperFill = MaterialTheme.colorScheme.surface

    Box(
        modifier = modifier
            .size(48.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .pencilWashBackground(
                    paperBase = paperFill,
                    washColor = washColor,
                    cornerRadius = 20.dp,
                    hatchAlpha = if (sketch.isDark) 0.18f else 0.13f
                )
                .pencilBorder(
                    color = ringColor.copy(alpha = 0.78f),
                    cornerRadius = 20.dp,
                    strokeWidth = 1.7.dp,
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
 * Hand-shaded colored-pencil circular medallion behind a step's Material icon.
 */
@Composable
fun SketchIconBadge(
    icon: ImageVector,
    contentDescription: String?,
    swatch: PencilSwatch,
    size: Dp = 44.dp,
    iconSize: Dp = 24.dp,
    dashed: Boolean = false,
    modifier: Modifier = Modifier
) {
    val sketch = LocalSketchbookColors.current
    val base = if (sketch.isDark) swatch.tintDark else Color(0xFFFFFDF7)

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .pencilWashBackground(
                paperBase = base,
                washColor = swatch.fill,
                cornerRadius = size / 2f,
                hatchAlpha = if (sketch.isDark) 0.28f else 0.26f
            )
            .pencilBorder(
                color = swatch.stroke,
                cornerRadius = size / 2f,
                strokeWidth = 1.9.dp,
                dashed = dashed,
                seed = swatch.key.hashCode().toFloat()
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
    checkTint: Color = Color(0xFFFFFDF7)
) {
    val selectionRing = MaterialTheme.colorScheme.onBackground

    Box(
        modifier = modifier
            .size(50.dp)
            .clip(CircleShape)
            .clickable(role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(46.dp)) {
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val radius = this.size.minDimension * 0.39f

            // Base soft wax dab
            drawCircle(
                color = fillColor.copy(alpha = 0.88f),
                radius = radius,
                center = center
            )

            // Diagonal colored-pencil scribble strokes inside the dab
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
            clipPath(clipCircle) {
                var sx = -radius * 2f
                var i = 0
                while (sx < radius * 3.5f) {
                    drawLine(
                        color = Color.White.copy(alpha = if (i % 2 == 0) 0.24f else 0.12f),
                        start = Offset(center.x - radius + sx, center.y + radius),
                        end = Offset(center.x - radius + sx + radius * 1.15f, center.y - radius),
                        strokeWidth = 2.6.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    sx += 6.5.dp.toPx()
                    i++
                }
            }

            // Organic hand-drawn sketchy circular rim
            val ringPath = Path()
            val segments = 24
            for (i in 0..segments) {
                val angle = (i * 360.0 / segments) * PI / 180.0
                val wobble = sin(i * 1.9f) * 0.9.dp.toPx()
                val r = radius + wobble
                val px = center.x + (cos(angle) * r).toFloat()
                val py = center.y + (sin(angle) * r).toFloat()
                if (i == 0) ringPath.moveTo(px, py) else ringPath.lineTo(px, py)
            }
            drawPath(
                path = ringPath,
                color = strokeColor,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // Double outer hand-sketched selection halo
            if (selected) {
                val outerPath = Path()
                val outerR = radius + 4.dp.toPx()
                for (i in 0..segments) {
                    val angle = (i * 360.0 / segments) * PI / 180.0
                    val wobble = cos(i * 1.7f) * 0.85.dp.toPx()
                    val r = outerR + wobble
                    val px = center.x + (cos(angle) * r).toFloat()
                    val py = center.y + (sin(angle) * r).toFloat()
                    if (i == 0) outerPath.moveTo(px, py) else outerPath.lineTo(px, py)
                }
                drawPath(
                    path = outerPath,
                    color = selectionRing,
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
        }

        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = label,
                tint = checkTint,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
