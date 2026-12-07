package com.example.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Full-bleed cold-press watercolor & colored-pencil paper backdrop with subtle paper fibers,
 * warm tinted pastel washes in the corners, and delicate hand-drawn botanical/star flourishes.
 */
@Composable
fun SketchbookPaperBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val sketch = LocalSketchbookColors.current
    val cornerWashTop = when {
        sketch.isChristmas && sketch.isDark -> sketch.hollyRed.copy(alpha = 0.11f)
        sketch.isChristmas -> sketch.vineGreen.copy(alpha = 0.10f)
        sketch.isDark -> PencilBox.Periwinkle.fill.copy(alpha = 0.08f)
        else -> PencilBox.Mint.fill.copy(alpha = 0.09f)
    }
    val cornerWashBottom = when {
        sketch.isChristmas && sketch.isDark -> sketch.starGold.copy(alpha = 0.09f)
        sketch.isChristmas -> sketch.hollyRed.copy(alpha = 0.09f)
        sketch.isDark -> PencilBox.Gold.fill.copy(alpha = 0.06f)
        else -> PencilBox.Gold.fill.copy(alpha = 0.10f)
    }
    val doodleStroke = when {
        sketch.isChristmas -> sketch.hollyRed.copy(alpha = if (sketch.isDark) 0.22f else 0.16f)
        sketch.isDark -> sketch.starGold.copy(alpha = 0.14f)
        else -> sketch.vineGreen.copy(alpha = 0.13f)
    }

    val grainColor = sketch.pencilGrain
    val bgBrush = remember(sketch.paperBackground, sketch.paperWarm) {
        Brush.verticalGradient(
            colors = listOf(
                sketch.paperBackground,
                sketch.paperWarm.copy(alpha = 0.62f),
                sketch.paperBackground
            )
        )
    }

    Box(
        modifier = modifier
            .background(bgBrush)
            .drawWithCache {
                val topCenter = Offset(size.width * 0.88f, size.height * 0.06f)
                val topRadius = (size.width * 0.62f).coerceAtLeast(1f)
                val topWashBrush = Brush.radialGradient(
                    colors = listOf(cornerWashTop, Color.Transparent),
                    center = topCenter,
                    radius = topRadius
                )
                val bottomCenter = Offset(size.width * 0.12f, size.height * 0.92f)
                val bottomRadius = (size.width * 0.65f).coerceAtLeast(1f)
                val bottomWashBrush = Brush.radialGradient(
                    colors = listOf(cornerWashBottom, Color.Transparent),
                    center = bottomCenter,
                    radius = bottomRadius
                )

                // Batch paper tooth flecks and micro-fibers ONCE per size change into a single Path + Point list
                val fiberPath = Path()
                val grainDots = ArrayList<Offset>(128)
                val step = 48.dp.toPx().coerceAtLeast(36f)
                var row = 0
                var y = 12f
                while (y < size.height) {
                    var x = if (row % 2 == 0) 10f else 24f
                    var col = 0
                    while (x < size.width) {
                        val hash = (row * 73 + col * 41 + row * col * 7) and 0x1F
                        val dx = (hash - 15) * 0.7f
                        val dy = (((hash * 5) and 0x0F) - 7) * 0.7f
                        val px = x + dx
                        val py = y + dy
                        if (hash % 4 == 0) {
                            val len = (3.5f + (hash % 5)) * density * 0.45f
                            val angle = ((hash * 17) % 180) * PI / 180.0
                            fiberPath.moveTo(px, py)
                            fiberPath.lineTo(
                                px + (cos(angle) * len).toFloat(),
                                py + (sin(angle) * len).toFloat()
                            )
                        } else {
                            grainDots.add(Offset(px, py))
                        }
                        x += step
                        col++
                    }
                    y += step
                    row++
                }

                val fiberStroke = Stroke(width = 0.85.dp.toPx(), cap = StrokeCap.Round)
                val fiberColor = grainColor.copy(alpha = grainColor.alpha * 0.75f)
                val dotStrokeWidth = 2.0f * density * 0.55f

                // Pre-build margin doodles once
                val starTopPath = buildHandDrawnStarPath(
                    center = Offset(size.width * 0.91f, size.height * 0.14f),
                    outerRadius = 9.dp.toPx(),
                    innerRadius = 4.2.dp.toPx()
                )
                val starBottomPath = buildHandDrawnStarPath(
                    center = Offset(size.width * 0.08f, size.height * 0.79f),
                    outerRadius = 7.dp.toPx(),
                    innerRadius = 3.2.dp.toPx()
                )
                val sprigBase = Offset(size.width - 18.dp.toPx(), size.height * 0.085f)
                val stemPath = Path().apply {
                    moveTo(sprigBase.x, sprigBase.y)
                    quadraticTo(
                        sprigBase.x - 16.dp.toPx(),
                        sprigBase.y - 6.dp.toPx(),
                        sprigBase.x - 28.dp.toPx(),
                        sprigBase.y + 8.dp.toPx()
                    )
                }
                val starDoodleStroke = Stroke(width = 1.9.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round)
                val stemStroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)

                onDrawBehind {
                    drawCircle(brush = topWashBrush, radius = topRadius, center = topCenter)
                    drawCircle(brush = bottomWashBrush, radius = bottomRadius, center = bottomCenter)
                    if (grainDots.isNotEmpty()) {
                        drawPoints(
                            points = grainDots,
                            pointMode = PointMode.Points,
                            color = grainColor,
                            strokeWidth = dotStrokeWidth,
                            cap = StrokeCap.Round
                        )
                    }
                    drawPath(path = fiberPath, color = fiberColor, style = fiberStroke)
                    drawPath(path = starTopPath, color = doodleStroke, style = starDoodleStroke)
                    drawPath(path = starBottomPath, color = doodleStroke, style = starDoodleStroke)
                    drawPath(path = stemPath, color = doodleStroke, style = stemStroke)
                }
            }
    ) {
        if (sketch.isChristmas) {
            GentleSnowfallLayer(
                isDark = sketch.isDark,
                snowColor = sketch.snowColor,
                modifier = Modifier.fillMaxSize()
            )
        }
        content()
    }
}

private data class SnowFlakeSpec(
    val xFraction: Float,
    val yOffset: Float,
    val radiusDp: Float,
    val speedFactor: Float,
    val swayAmpDp: Float,
    val swayPhase: Float,
    val isStarFlake: Boolean,
    val alpha: Float
)

/**
 * Lightweight, dreamy hand-sketched snowfall drifting behind cards in Christmas mode.
 */
@Composable
private fun GentleSnowfallLayer(
    isDark: Boolean,
    snowColor: Color,
    modifier: Modifier = Modifier
) {
    val flakes = remember {
        List(26) { i ->
            val seed = (i * 37 + 13) % 100
            SnowFlakeSpec(
                xFraction = ((i * 19 + 7) % 94 + 3) / 100f,
                yOffset = (seed % 100) / 100f,
                radiusDp = 2.0f + (i % 4) * 1.15f,
                speedFactor = 0.65f + (i % 3) * 0.35f,
                swayAmpDp = 6f + (i % 4) * 4f,
                swayPhase = i * 0.85f,
                isStarFlake = i % 5 == 0,
                alpha = 0.36f + (i % 4) * 0.12f
            )
        }
    }
    val transition = rememberInfiniteTransition(label = "xmas_snowfall")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "snow_cycle"
    )
    val flakeTint = if (isDark) snowColor else Color(0xFF9FB8C4)

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val strokePx = 1.2.dp.toPx()

        for (flake in flakes) {
            val yFrac = (flake.yOffset + progress * flake.speedFactor) % 1f
            val sway = sin((progress * 2f * PI + flake.swayPhase).toDouble()).toFloat() * flake.swayAmpDp.dp.toPx()
            val cx = (flake.xFraction * w + sway).coerceIn(0f, w)
            val cy = yFrac * h
            val r = flake.radiusDp.dp.toPx()
            val color = flakeTint.copy(alpha = if (isDark) flake.alpha else flake.alpha * 0.72f)

            if (flake.isStarFlake) {
                val arm = r * 1.45f
                drawLine(color, Offset(cx - arm, cy), Offset(cx + arm, cy), strokeWidth = strokePx, cap = StrokeCap.Round)
                drawLine(color, Offset(cx, cy - arm), Offset(cx, cy + arm), strokeWidth = strokePx, cap = StrokeCap.Round)
                val diag = arm * 0.68f
                drawLine(color, Offset(cx - diag, cy - diag), Offset(cx + diag, cy + diag), strokeWidth = strokePx * 0.8f, cap = StrokeCap.Round)
                drawLine(color, Offset(cx - diag, cy + diag), Offset(cx + diag, cy - diag), strokeWidth = strokePx * 0.8f, cap = StrokeCap.Round)
            } else {
                drawCircle(color = color, radius = r, center = Offset(cx, cy))
                if (!isDark) {
                    drawCircle(color = Color.White.copy(alpha = flake.alpha * 0.9f), radius = r * 0.6f, center = Offset(cx, cy))
                }
            }
        }
    }
}

/**
 * Builds an organic hand-sketched rounded rectangle path whose edges gently wobble like a real
 * colored pencil moving across textured drawing paper, with slight corner overlap.
 */
fun buildOrganicRoundedRectPath(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    cornerRadius: Float,
    wobbleAmp: Float,
    phase: Float,
    overshoot: Float = 0f
): Path {
    val w = (right - left).coerceAtLeast(1f)
    val h = (bottom - top).coerceAtLeast(1f)
    val r = min(cornerRadius, min(w, h) / 2f)
    val path = Path()

    fun wobble(t: Float, idx: Int): Float =
        (sin(t * 9.3f + phase + idx * 1.7f) * 0.62f +
            cos(t * 21.7f + phase * 1.3f + idx * 0.9f) * 0.38f) * wobbleAmp

    val stepsEdge = 6
    val stepsCorner = 3

    // Start along top edge (slight overshoot before start if requested)
    val startX = left + r - overshoot
    val startY = top + wobble(0f, 0)
    path.moveTo(startX, startY)

    // Top edge
    for (i in 1..stepsEdge) {
        val t = i.toFloat() / stepsEdge
        val x = left + r + (w - 2f * r) * t
        val y = top + wobble(t, 1)
        path.lineTo(x, y)
    }
    // Top-right corner arc
    for (i in 1..stepsCorner) {
        val angle = (-90.0 + 90.0 * i / stepsCorner) * PI / 180.0
        val jitter = wobble(i.toFloat() / stepsCorner, 2) * 0.55f
        val x = right - r + ((r + jitter) * cos(angle)).toFloat()
        val y = top + r + ((r + jitter) * sin(angle)).toFloat()
        path.lineTo(x, y)
    }
    // Right edge
    for (i in 1..stepsEdge) {
        val t = i.toFloat() / stepsEdge
        val x = right + wobble(t, 3)
        val y = top + r + (h - 2f * r) * t
        path.lineTo(x, y)
    }
    // Bottom-right corner arc
    for (i in 1..stepsCorner) {
        val angle = (0.0 + 90.0 * i / stepsCorner) * PI / 180.0
        val jitter = wobble(i.toFloat() / stepsCorner, 4) * 0.55f
        val x = right - r + ((r + jitter) * cos(angle)).toFloat()
        val y = bottom - r + ((r + jitter) * sin(angle)).toFloat()
        path.lineTo(x, y)
    }
    // Bottom edge
    for (i in 1..stepsEdge) {
        val t = i.toFloat() / stepsEdge
        val x = right - r - (w - 2f * r) * t
        val y = bottom + wobble(t, 5)
        path.lineTo(x, y)
    }
    // Bottom-left corner arc
    for (i in 1..stepsCorner) {
        val angle = (90.0 + 90.0 * i / stepsCorner) * PI / 180.0
        val jitter = wobble(i.toFloat() / stepsCorner, 6) * 0.55f
        val x = left + r + ((r + jitter) * cos(angle)).toFloat()
        val y = bottom - r + ((r + jitter) * sin(angle)).toFloat()
        path.lineTo(x, y)
    }
    // Left edge
    for (i in 1..stepsEdge) {
        val t = i.toFloat() / stepsEdge
        val x = left + wobble(t, 7)
        val y = bottom - r - (h - 2f * r) * t
        path.lineTo(x, y)
    }
    // Top-left corner arc
    for (i in 1..stepsCorner) {
        val angle = (180.0 + 90.0 * i / stepsCorner) * PI / 180.0
        val jitter = wobble(i.toFloat() / stepsCorner, 8) * 0.55f
        val x = left + r + ((r + jitter) * cos(angle)).toFloat()
        val y = top + r + ((r + jitter) * sin(angle)).toFloat()
        path.lineTo(x, y)
    }
    if (overshoot > 0f) {
        path.lineTo(left + r + overshoot * 1.4f, top + wobble(0.08f, 1))
    } else {
        path.close()
    }
    return path
}

/**
 * Draws an organic hand-sketched double-pass colored-pencil outline around any surface or card,
 * with realistic subtle line wobble, corner overlap, and optional warm cardstock shadow.
 */
fun Modifier.pencilBorder(
    color: Color,
    cornerRadius: Dp = 24.dp,
    strokeWidth: Dp = 2.4.dp,
    dashed: Boolean = false,
    seed: Float = 0.7f
): Modifier {
    if (color == Color.Transparent) return this
    return this.drawWithCache {
        val cr = cornerRadius.toPx()
        val sw = strokeWidth.toPx()
        val pad = sw * 0.75f
        val wobbleAmp = if (dashed) 0.7.dp.toPx() else 0.95.dp.toPx()
        val dashEffect = if (dashed) {
            PathEffect.dashPathEffect(floatArrayOf(15f, 11f), 0f)
        } else {
            null
        }

        val primaryPath = buildOrganicRoundedRectPath(
            left = pad,
            top = pad,
            right = size.width - pad,
            bottom = size.height - pad,
            cornerRadius = cr,
            wobbleAmp = wobbleAmp,
            phase = seed,
            overshoot = if (dashed) 0f else 4.dp.toPx()
        )
        val underStroke = Stroke(
            width = sw * 1.85f,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
            pathEffect = dashEffect
        )
        val coreStroke = Stroke(
            width = sw,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
            pathEffect = dashEffect
        )
        val underColor = color.copy(alpha = if (dashed) 0.22f else 0.26f)
        val coreColor = color.copy(alpha = if (dashed) 0.75f else 0.92f)

        val secondaryPath = if (!dashed) {
            val echoOffset = sw * 0.52f
            buildOrganicRoundedRectPath(
                left = pad + echoOffset,
                top = pad + echoOffset * 0.6f,
                right = size.width - pad - echoOffset * 0.7f,
                bottom = size.height - pad - echoOffset * 0.9f,
                cornerRadius = cr,
                wobbleAmp = wobbleAmp * 1.15f,
                phase = seed + 2.3f,
                overshoot = 0f
            )
        } else {
            null
        }
        val echoStroke = Stroke(
            width = sw * 0.58f,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
        val echoColor = color.copy(alpha = 0.36f)

        onDrawWithContent {
            drawContent()
            drawPath(path = primaryPath, color = underColor, style = underStroke)
            drawPath(path = primaryPath, color = coreColor, style = coreStroke)
            if (secondaryPath != null) {
                drawPath(path = secondaryPath, color = echoColor, style = echoStroke)
            }
        }
    }
}

/**
 * Draws a warm textured colored-pencil paper fill with soft diagonal wax-pencil shading strokes
 * and a gentle offset hand-shaded cardstock drop shadow behind the card (fully cached per size).
 */
fun Modifier.pencilWashBackground(
    paperBase: Color,
    washColor: Color,
    cornerRadius: Dp = 26.dp,
    shadowColor: Color = Color.Transparent,
    hatchAlpha: Float = 0.14f,
    accentStripeColor: Color = Color.Transparent
): Modifier = this.drawWithCache {
    val cr = cornerRadius.toPx()
    val cornerRad = CornerRadius(cr, cr)
    val shadowOffset = 3.5.dp.toPx()

    val cardClip = Path().apply {
        addRoundRect(
            RoundRect(
                rect = Rect(Offset.Zero, size),
                cornerRadius = cornerRad
            )
        )
    }

    val washBrush = if (washColor != Color.Transparent && hatchAlpha > 0f) {
        Brush.linearGradient(
            colors = listOf(
                washColor.copy(alpha = hatchAlpha * 1.35f),
                washColor.copy(alpha = hatchAlpha * 0.45f),
                washColor.copy(alpha = hatchAlpha * 1.1f)
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height)
        )
    } else {
        null
    }

    // Batch diagonal wax strokes into 2 cached Paths instead of 40+ drawLine calls per frame
    val strongHatchPath = Path()
    val softHatchPath = Path()
    val hasHatch = washColor != Color.Transparent && hatchAlpha > 0f
    if (hasHatch) {
        val spacing = 20.dp.toPx().coerceAtLeast(16f)
        var sx = -size.height
        var idx = 0
        while (sx < size.width + size.height) {
            val wobbleY = ((idx * 7) % 11 - 5).dp.toPx()
            val target = if (idx % 2 == 0) strongHatchPath else softHatchPath
            target.moveTo(sx, size.height + wobbleY)
            target.lineTo(sx + size.height * 0.62f, wobbleY)
            sx += spacing
            idx++
        }
    }
    val strongHatchStroke = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
    val softHatchStroke = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
    val strongHatchColor = washColor.copy(alpha = hatchAlpha * 0.68f)
    val softHatchColor = washColor.copy(alpha = hatchAlpha * 0.40f)

    val stripeHeight = 7.dp.toPx()
    val stripeToothPath = if (accentStripeColor != Color.Transparent) {
        Path().apply {
            var tx = 6.dp.toPx()
            val step = 14.dp.toPx().coerceAtLeast(10f)
            val dx = 5.dp.toPx()
            while (tx < size.width) {
                moveTo(tx, 0f)
                lineTo(tx + dx, stripeHeight)
                tx += step
            }
        }
    } else {
        null
    }
    val stripeToothStroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
    val stripeFillColor = accentStripeColor.copy(alpha = 0.78f)
    val stripeToothColor = paperBase.copy(alpha = 0.35f)

    onDrawBehind {
        if (shadowColor != Color.Transparent) {
            drawRoundRect(
                color = shadowColor,
                topLeft = Offset(shadowOffset, shadowOffset),
                size = size,
                cornerRadius = cornerRad
            )
        }

        clipPath(cardClip) {
            drawRect(color = paperBase)
            if (washBrush != null) {
                drawRect(brush = washBrush)
            }
            if (hasHatch) {
                drawPath(path = strongHatchPath, color = strongHatchColor, style = strongHatchStroke)
                drawPath(path = softHatchPath, color = softHatchColor, style = softHatchStroke)
            }
            if (stripeToothPath != null) {
                drawRect(
                    color = stripeFillColor,
                    topLeft = Offset.Zero,
                    size = Size(size.width, stripeHeight)
                )
                drawPath(path = stripeToothPath, color = stripeToothColor, style = stripeToothStroke)
            }
        }
    }
}

/**
 * Hand-drawn colored-pencil horizontal divider with gentle organic wave.
 */
@Composable
fun SketchDivider(
    modifier: Modifier = Modifier,
    color: Color = LocalSketchbookColors.current.barkBrown.copy(alpha = 0.25f)
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(8.dp)
            .drawWithCache {
                val midY = size.height / 2f
                val pad = 2.dp.toPx()
                val amp = 1.1.dp.toPx()
                val path = Path().apply {
                    moveTo(pad, midY)
                    val segs = 18
                    val dx = (size.width - pad * 2f) / segs
                    for (i in 1..segs) {
                        val x = pad + dx * i
                        val y = midY + sin(i * 1.25f) * amp
                        lineTo(x, y)
                    }
                }
                val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                onDrawBehind {
                    drawPath(path = path, color = color, style = stroke)
                }
            }
    )
}

/**
 * Compact hand-shaded colored-pencil progress bar for the Growing Tree card.
 */
@Composable
fun MiniPencilProgressBar(
    progress: Float,
    fillColor: Color,
    strokeColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier
) {
    val clamped = progress.coerceIn(0.06f, 1f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(16.dp)
            .drawWithCache {
                val r = size.height / 2f
                val cornerRad = CornerRadius(r, r)
                val barPath = Path().apply {
                    addRoundRect(RoundRect(Rect(Offset.Zero, size), cornerRad))
                }
                val hatchPath = Path().apply {
                    var sx = -size.height
                    val step = 9.dp.toPx().coerceAtLeast(8f)
                    while (sx < size.width + size.height) {
                        moveTo(sx, size.height)
                        lineTo(sx + size.height * 0.7f, 0f)
                        sx += step
                    }
                }
                val hatchStroke = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                val hatchColor = Color.White.copy(alpha = 0.28f)
                val outline = buildOrganicRoundedRectPath(
                    left = 1.dp.toPx(),
                    top = 1.dp.toPx(),
                    right = size.width - 1.dp.toPx(),
                    bottom = size.height - 1.dp.toPx(),
                    cornerRadius = r,
                    wobbleAmp = 0.55.dp.toPx(),
                    phase = 1.2f
                )
                val outlineStroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val outlineColor = strokeColor.copy(alpha = 0.85f)

                onDrawBehind {
                    drawPath(path = barPath, color = trackColor)
                    clipPath(barPath) {
                        val fillW = (size.width * clamped).coerceAtLeast(size.height * 0.9f)
                        drawRoundRect(
                            color = fillColor,
                            topLeft = Offset.Zero,
                            size = Size(fillW, size.height),
                            cornerRadius = cornerRad
                        )
                        drawPath(path = hatchPath, color = hatchColor, style = hatchStroke)
                    }
                    drawPath(path = outline, color = outlineColor, style = outlineStroke)
                }
            }
    )
}

/**
 * Wide, chunky colored-pencil countdown bar filled with diagonal wax-pencil shading strokes.
 * Smoothly shrinks left-to-right and warms in hue during the final 30 seconds.
 */
@Composable
fun ColoredPencilCountdownBar(
    progress: Float,
    fillColor: Color,
    strokeColor: Color,
    trackColor: Color,
    isFinalWarning: Boolean,
    modifier: Modifier = Modifier,
    isOvertime: Boolean = false,
    notchCount: Int = 1
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 140, easing = LinearEasing),
        label = "countdown_bar_progress"
    )
    val pulseTransition = rememberInfiniteTransition(label = "countdown_pulse")
    val edgePulse by pulseTransition.animateFloat(
        initialValue = 0.86f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "edge_dot_pulse"
    )
    val overtimeAlpha by pulseTransition.animateFloat(
        initialValue = 0.24f,
        targetValue = 0.44f,
        animationSpec = infiniteRepeatable(
            animation = tween(950, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "overtime_bar_pulse"
    )

    val activeFill = if (isOvertime || isFinalWarning) PencilBox.Coral.fill else fillColor
    val activeStroke = if (isOvertime || isFinalWarning) PencilBox.Coral.stroke else strokeColor

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .drawWithCache {
                val radius = size.height / 2f
                val cornerRad = CornerRadius(radius, radius)
                val clipBarPath = Path().apply {
                    addRoundRect(RoundRect(Rect(Offset.Zero, size), cornerRad))
                }
                val emptyHatchPath = Path().apply {
                    val emptyHatchSpacing = 14.dp.toPx().coerceAtLeast(12f)
                    var hx = -size.height
                    while (hx < size.width + size.height) {
                        moveTo(hx, size.height)
                        lineTo(hx + size.height * 0.7f, 0f)
                        hx += emptyHatchSpacing
                    }
                }
                val emptyHatchStroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                val emptyHatchColor = activeStroke.copy(alpha = if (isOvertime) 0.24f else 0.10f)

                val fillLightHatch = Path()
                val fillDarkHatch = Path()
                val strokeGap = 11.dp.toPx().coerceAtLeast(10f)
                val shift = 5.dp.toPx()
                var sx = -size.height
                while (sx < size.width + size.height) {
                    fillLightHatch.moveTo(sx, size.height)
                    fillLightHatch.lineTo(sx + size.height * 0.65f, 0f)
                    fillDarkHatch.moveTo(sx + shift, size.height)
                    fillDarkHatch.lineTo(sx + shift + size.height * 0.65f, 0f)
                    sx += strokeGap
                }
                val fillLightStroke = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
                val fillDarkStroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                val fillLightColor = Color.White.copy(alpha = 0.25f)
                val fillDarkColor = activeStroke.copy(alpha = 0.20f)
                val fillBrush = Brush.horizontalGradient(
                    colors = listOf(activeFill, activeFill.copy(alpha = 0.88f)),
                    startX = 0f,
                    endX = size.width.coerceAtLeast(1f)
                )

                val sw = 2.6.dp.toPx()
                val organicBar = buildOrganicRoundedRectPath(
                    left = sw * 0.5f,
                    top = sw * 0.5f,
                    right = size.width - sw * 0.5f,
                    bottom = size.height - sw * 0.5f,
                    cornerRadius = radius,
                    wobbleAmp = 0.85.dp.toPx(),
                    phase = 0.6f,
                    overshoot = 4.dp.toPx()
                )
                val echoBar = buildOrganicRoundedRectPath(
                    left = sw * 1.1f,
                    top = sw * 0.4f,
                    right = size.width - sw * 1.0f,
                    bottom = size.height - sw * 0.9f,
                    cornerRadius = radius,
                    wobbleAmp = 1.0.dp.toPx(),
                    phase = 2.9f
                )
                val barStroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
                val echoStroke = Stroke(width = sw * 0.55f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                val barStrokeColor = activeStroke.copy(alpha = 0.92f)
                val echoStrokeColor = activeStroke.copy(alpha = 0.36f)
                val notchDash = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f)
                val notchWhiteWidth = 4.dp.toPx()
                val notchStrokeWidth = 2.dp.toPx()
                val notchInset = 4.dp.toPx()
                val topHighlightWidth = 4.dp.toPx()
                val outerDotBase = 7.dp.toPx()
                val innerDotRadius = 3.5.dp.toPx()

                onDrawBehind {
                    drawRoundRect(color = trackColor, cornerRadius = cornerRad)

                    clipPath(clipBarPath) {
                        if (isOvertime) {
                            drawRoundRect(
                                color = PencilBox.Coral.fill.copy(alpha = overtimeAlpha),
                                cornerRadius = cornerRad
                            )
                            drawPath(path = fillDarkHatch, color = PencilBox.Coral.stroke.copy(alpha = 0.22f), style = fillDarkStroke)
                            drawPath(path = emptyHatchPath, color = emptyHatchColor, style = emptyHatchStroke)
                            // Gentle breathing coral beacon showing overtime is actively counting
                            val beaconCenter = Offset(size.width * 0.5f, size.height / 2f)
                            drawCircle(
                                color = Color.White.copy(alpha = 0.88f),
                                radius = outerDotBase * edgePulse,
                                center = beaconCenter
                            )
                            drawCircle(
                                color = PencilBox.Coral.stroke,
                                radius = innerDotRadius,
                                center = beaconCenter
                            )
                        } else {
                            drawPath(path = emptyHatchPath, color = emptyHatchColor, style = emptyHatchStroke)

                            val fillWidth = (size.width * animatedProgress).coerceAtLeast(
                                if (animatedProgress > 0.005f) size.height * 0.55f else 0f
                            )
                            if (fillWidth > 0f) {
                                val fillPath = Path().apply {
                                    addRoundRect(
                                        RoundRect(
                                            left = 0f,
                                            top = 0f,
                                            right = fillWidth,
                                            bottom = size.height,
                                            cornerRadius = cornerRad
                                        )
                                    )
                                }
                                drawPath(path = fillPath, brush = fillBrush)

                                clipPath(fillPath) {
                                    drawPath(path = fillLightHatch, color = fillLightColor, style = fillLightStroke)
                                    drawPath(path = fillDarkHatch, color = fillDarkColor, style = fillDarkStroke)
                                    drawLine(
                                        color = Color.White.copy(alpha = 0.40f),
                                        start = Offset(radius * 0.5f, size.height * 0.22f),
                                        end = Offset((fillWidth - radius * 0.5f).coerceAtLeast(radius * 0.5f), size.height * 0.22f),
                                        strokeWidth = topHighlightWidth,
                                        cap = StrokeCap.Round
                                    )
                                }

                                val dotCenterX = (fillWidth - radius * 0.45f)
                                    .coerceIn(radius * 0.45f, size.width - radius * 0.45f)
                                drawCircle(
                                    color = Color.White.copy(alpha = 0.92f),
                                    radius = outerDotBase * edgePulse,
                                    center = Offset(dotCenterX, size.height / 2f)
                                )
                                drawCircle(
                                    color = activeStroke,
                                    radius = innerDotRadius,
                                    center = Offset(dotCenterX, size.height / 2f)
                                )
                            }

                            if (notchCount > 1) {
                                val safeNotches = notchCount.coerceAtMost(12)
                                for (i in 1 until safeNotches) {
                                    val nx = size.width * (i.toFloat() / safeNotches.toFloat())
                                    drawLine(
                                        color = Color.White.copy(alpha = 0.72f),
                                        start = Offset(nx, notchInset),
                                        end = Offset(nx, size.height - notchInset),
                                        strokeWidth = notchWhiteWidth,
                                        cap = StrokeCap.Round
                                    )
                                    drawLine(
                                        color = activeStroke.copy(alpha = 0.85f),
                                        start = Offset(nx, notchInset),
                                        end = Offset(nx, size.height - notchInset),
                                        strokeWidth = notchStrokeWidth,
                                        cap = StrokeCap.Round,
                                        pathEffect = notchDash
                                    )
                                }
                            }
                        }
                    }

                    drawPath(path = organicBar, color = barStrokeColor, style = barStroke)
                    drawPath(path = echoBar, color = echoStrokeColor, style = echoStroke)
                }
            }
    )
}

/**
 * Hand-drawn climbing vine progress bar that grows across the top of the timer
 * and sprouts golden colored-pencil stars for each completed step.
 */
@Composable
fun ClimbingVineProgressBar(
    completedSteps: Int,
    totalActiveSteps: Int,
    modifier: Modifier = Modifier
) {
    val sketch = LocalSketchbookColors.current
    val safeTotal = totalActiveSteps.coerceAtLeast(1)
    val targetFraction = (completedSteps.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f)
    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "vine_growth_fraction"
    )
    val twinkleTransition = rememberInfiniteTransition(label = "holiday_vine_twinkle")
    val lightPulse by twinkleTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "holiday_bulb_pulse"
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(if (sketch.isChristmas) 34.dp else 28.dp)
    ) {
        val midY = size.height * 0.52f
        val pad = 12.dp.toPx()
        val usableWidth = (size.width - pad * 2f).coerceAtLeast(1f)

        // Sketched root-brown dotted guide stem (or evergreen garland cord in Christmas mode)
        drawLine(
            color = if (sketch.isChristmas) {
                sketch.vineGreen.copy(alpha = 0.35f)
            } else {
                sketch.barkBrown.copy(alpha = 0.30f)
            },
            start = Offset(pad, midY),
            end = Offset(size.width - pad, midY),
            strokeWidth = 3.8.dp.toPx(),
            cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
        )

        // Twinkling holiday string lights draped along the full vine in Christmas mode
        if (sketch.isChristmas) {
            val bulbCount = (safeTotal * 2 + 3).coerceIn(7, 15)
            val lights = sketch.holidayLights
            for (b in 0 until bulbCount) {
                val frac = (b + 0.5f) / bulbCount.toFloat()
                val bx = pad + usableWidth * frac
                val sag = if (b % 2 == 0) 6.5.dp.toPx() else -6.5.dp.toPx()
                val by = midY + sag
                val bulbColor = lights[b % lights.size]
                val glowAlpha = if (b % 2 == 0) lightPulse else (1.55f - lightPulse)
                // Tiny wire stem connecting to garland
                drawLine(
                    color = sketch.vineGreen.copy(alpha = 0.55f),
                    start = Offset(bx, midY),
                    end = Offset(bx, by),
                    strokeWidth = 1.3.dp.toPx(),
                    cap = StrokeCap.Round
                )
                // Soft warm glow halo
                drawCircle(
                    color = bulbColor.copy(alpha = glowAlpha * 0.32f),
                    radius = 6.5.dp.toPx(),
                    center = Offset(bx, by)
                )
                // Colored holiday bulb
                drawCircle(
                    color = bulbColor.copy(alpha = 0.85f + glowAlpha * 0.15f),
                    radius = 3.4.dp.toPx(),
                    center = Offset(bx, by)
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.65f),
                    radius = 1.1.dp.toPx(),
                    center = Offset(bx - 0.9.dp.toPx(), by - 0.9.dp.toPx())
                )
            }
        }

        // Growing green colored-pencil vine with gentle organic wave
        val vineEndX = pad + usableWidth * animatedFraction
        if (animatedFraction > 0.01f) {
            val vinePath = Path().apply {
                moveTo(pad, midY)
                val segments = 16
                val dx = (vineEndX - pad) / segments
                for (i in 1..segments) {
                    val x = pad + dx * i
                    val waveY = midY + sin(i * 0.9f) * 2.5.dp.toPx()
                    lineTo(x, waveY)
                }
            }
            drawPath(
                path = vinePath,
                color = sketch.vineGreen,
                style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = vinePath,
                color = if (sketch.isChristmas) sketch.starGold.copy(alpha = 0.45f) else PencilBox.Mint.fill.copy(alpha = 0.55f),
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        // Leaf & golden star notches along the vine
        for (i in 1..safeTotal) {
            val x = pad + usableWidth * (i.toFloat() / safeTotal.toFloat())
            val isCompleted = i <= completedSteps
            if (isCompleted) {
                drawHandDrawnStar(
                    center = Offset(x, midY - 1.dp.toPx()),
                    outerRadius = 9.5.dp.toPx(),
                    innerRadius = 4.5.dp.toPx(),
                    fillColor = sketch.starGold,
                    strokeColor = sketch.starStroke
                )
            } else {
                drawCircle(
                    color = sketch.paperBackground,
                    radius = 5.5.dp.toPx(),
                    center = Offset(x, midY)
                )
                drawCircle(
                    color = if (sketch.isChristmas) sketch.hollyRed.copy(alpha = 0.62f) else sketch.vineGreen.copy(alpha = 0.48f),
                    radius = 5.5.dp.toPx(),
                    center = Offset(x, midY),
                    style = Stroke(width = 1.8.dp.toPx())
                )
            }
        }
    }
}

/**
 * Full-card joyful golden star-pop & fluttering colored-pencil leaf celebration
 * triggered every time the toddler completes a routine segment.
 */
@Composable
fun StarPopCelebrationOverlay(
    triggerKey: Int,
    modifier: Modifier = Modifier
) {
    if (triggerKey <= 0) return

    val progress = remember(triggerKey) { Animatable(0f) }
    val sketch = LocalSketchbookColors.current

    LaunchedEffect(triggerKey) {
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 1250, easing = FastOutSlowInEasing)
        )
    }

    val p = progress.value
    if (p >= 0.99f) return

    Canvas(modifier = modifier.fillMaxSize()) {
        val center = Offset(size.width / 2f, size.height * 0.44f)
        val alpha = when {
            p < 0.15f -> p / 0.15f
            p > 0.72f -> ((1f - p) / 0.28f).coerceIn(0f, 1f)
            else -> 1f
        }
        val starScale = when {
            p < 0.28f -> (p / 0.28f) * 1.22f
            p < 0.45f -> 1.22f - ((p - 0.28f) / 0.17f) * 0.22f
            else -> 1.0f + (p - 0.45f) * 0.15f
        }
        val riseOffset = -p * 52.dp.toPx()
        val starCenter = Offset(center.x, center.y + riseOffset)

        val rayCount = 12
        val rayInner = (38.dp.toPx() + p * 34.dp.toPx()) * starScale
        val rayOuter = (62.dp.toPx() + p * 64.dp.toPx()) * starScale
        for (i in 0 until rayCount) {
            val angle = (i * (360.0 / rayCount)) * PI / 180.0
            val rayColor = if (i % 2 == 0) sketch.starGold else PencilBox.Mint.fill
            drawLine(
                color = rayColor.copy(alpha = alpha * 0.85f),
                start = Offset(
                    starCenter.x + (cos(angle) * rayInner).toFloat(),
                    starCenter.y + (sin(angle) * rayInner).toFloat()
                ),
                end = Offset(
                    starCenter.x + (cos(angle) * rayOuter).toFloat(),
                    starCenter.y + (sin(angle) * rayOuter).toFloat()
                ),
                strokeWidth = 4.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        val confettiColors = if (sketch.isChristmas) {
            listOf(
                sketch.hollyRed,
                sketch.vineGreen,
                sketch.starGold,
                sketch.snowColor,
                PencilBox.Sky.fill,
                sketch.hollyRed
            )
        } else {
            listOf(
                PencilBox.Mint.fill,
                PencilBox.Gold.fill,
                PencilBox.Coral.fill,
                PencilBox.Sky.fill,
                PencilBox.Tangerine.fill,
                PencilBox.Berry.fill
            )
        }
        for (i in 0 until 14) {
            val angle = (i * 25.7 + 12.0) * PI / 180.0
            val dist = (28.dp.toPx() + p * (95.dp.toPx() + (i % 3) * 28.dp.toPx()))
            val gravity = p * p * 44.dp.toPx()
            val px = center.x + (cos(angle) * dist).toFloat()
            val py = center.y + (sin(angle) * dist).toFloat() + gravity - 24.dp.toPx()
            val color = confettiColors[i % confettiColors.size].copy(alpha = alpha)
            if (i % 3 == 0) {
                drawHandDrawnStar(
                    center = Offset(px, py),
                    outerRadius = 9.dp.toPx(),
                    innerRadius = 4.2.dp.toPx(),
                    fillColor = sketch.starGold.copy(alpha = alpha),
                    strokeColor = sketch.starStroke.copy(alpha = alpha)
                )
            } else {
                drawOval(
                    color = color,
                    topLeft = Offset(px - 7.dp.toPx(), py - 4.dp.toPx()),
                    size = Size(14.dp.toPx(), 8.dp.toPx())
                )
            }
        }

        drawHandDrawnStar(
            center = starCenter,
            outerRadius = 46.dp.toPx() * starScale,
            innerRadius = 22.dp.toPx() * starScale,
            fillColor = sketch.starGold.copy(alpha = alpha),
            strokeColor = sketch.starStroke.copy(alpha = alpha)
        )
    }
}

/**
 * Twinkling hand-drawn golden stars overlaid onto the growing tree canopy based on
 * total on-time completions.
 */
@Composable
fun TreeCanopyStarOverlay(
    starCount: Int,
    modifier: Modifier = Modifier
) {
    val visibleStars = starCount.coerceIn(0, 12)
    if (visibleStars == 0) return

    val sketch = LocalSketchbookColors.current
    val pulse = rememberInfiniteTransition(label = "canopy_stars")
    val twinkle by pulse.animateFloat(
        initialValue = 0.78f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "canopy_twinkle"
    )

    val anchors = remember {
        listOf(
            Offset(0.50f, 0.22f),
            Offset(0.36f, 0.31f),
            Offset(0.64f, 0.30f),
            Offset(0.47f, 0.39f),
            Offset(0.28f, 0.43f),
            Offset(0.72f, 0.44f),
            Offset(0.57f, 0.24f),
            Offset(0.41f, 0.24f),
            Offset(0.35f, 0.50f),
            Offset(0.63f, 0.50f),
            Offset(0.51f, 0.30f),
            Offset(0.24f, 0.34f)
        )
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        for (i in 0 until visibleStars) {
            val anchor = anchors[i]
            val scale = if (i % 2 == 0) twinkle else (1.93f - twinkle)
            val center = Offset(size.width * anchor.x, size.height * anchor.y)
            drawCircle(
                color = sketch.starGold.copy(alpha = 0.26f),
                radius = 12.dp.toPx() * scale,
                center = center
            )
            drawHandDrawnStar(
                center = center,
                outerRadius = 7.5.dp.toPx() * scale,
                innerRadius = 3.6.dp.toPx() * scale,
                fillColor = sketch.starGold,
                strokeColor = sketch.starStroke
            )
        }
    }
}

fun buildHandDrawnStarPath(
    center: Offset,
    outerRadius: Float,
    innerRadius: Float
): Path {
    val path = Path()
    val points = 5
    for (i in 0 until points * 2) {
        val r = if (i % 2 == 0) outerRadius else innerRadius
        val angle = (-90.0 + i * 36.0) * PI / 180.0
        val x = center.x + (cos(angle) * r).toFloat()
        val y = center.y + (sin(angle) * r).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}

fun DrawScope.drawHandDrawnStar(
    center: Offset,
    outerRadius: Float,
    innerRadius: Float,
    fillColor: Color,
    strokeColor: Color
) {
    val path = buildHandDrawnStarPath(center, outerRadius, innerRadius)
    if (fillColor != Color.Transparent) {
        drawPath(path = path, color = fillColor)
    }
    drawPath(
        path = path,
        color = strokeColor,
        style = Stroke(width = 1.9.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round)
    )
}
