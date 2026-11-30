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
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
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
    val cornerWashTop = if (sketch.isDark) PencilBox.Periwinkle.fill.copy(alpha = 0.08f) else PencilBox.Mint.fill.copy(alpha = 0.09f)
    val cornerWashBottom = if (sketch.isDark) PencilBox.Gold.fill.copy(alpha = 0.06f) else PencilBox.Gold.fill.copy(alpha = 0.10f)
    val doodleStroke = if (sketch.isDark) sketch.starGold.copy(alpha = 0.14f) else sketch.vineGreen.copy(alpha = 0.13f)

    Box(
        modifier = modifier
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        sketch.paperBackground,
                        sketch.paperWarm.copy(alpha = 0.62f),
                        sketch.paperBackground
                    )
                )
            )
            .drawBehind {
                // Soft pastel colored-pencil corner washes
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(cornerWashTop, Color.Transparent),
                        center = Offset(size.width * 0.88f, size.height * 0.06f),
                        radius = size.width * 0.62f
                    ),
                    radius = size.width * 0.62f,
                    center = Offset(size.width * 0.88f, size.height * 0.06f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(cornerWashBottom, Color.Transparent),
                        center = Offset(size.width * 0.12f, size.height * 0.92f),
                        radius = size.width * 0.65f
                    ),
                    radius = size.width * 0.65f,
                    center = Offset(size.width * 0.12f, size.height * 0.92f)
                )

                // Cold-press paper fiber texture: fine organic tooth flecks & micro-fibers
                val grainColor = sketch.pencilGrain
                val step = 22.dp.toPx()
                var row = 0
                var y = 10f
                while (y < size.height) {
                    var x = if (row % 2 == 0) 8f else 19f
                    var col = 0
                    while (x < size.width) {
                        val hash = (row * 73 + col * 41 + row * col * 7) and 0x1F
                        val dx = (hash - 15) * 0.7f
                        val dy = (((hash * 5) and 0x0F) - 7) * 0.7f
                        val px = x + dx
                        val py = y + dy
                        if (hash % 4 == 0) {
                            // Subtle paper fiber hairline
                            val len = (3.5f + (hash % 5)) * density * 0.45f
                            val angle = ((hash * 17) % 180) * PI / 180.0
                            drawLine(
                                color = grainColor.copy(alpha = grainColor.alpha * 0.75f),
                                start = Offset(px, py),
                                end = Offset(
                                    px + (cos(angle) * len).toFloat(),
                                    py + (sin(angle) * len).toFloat()
                                ),
                                strokeWidth = 0.8.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        } else {
                            val radius = if (hash % 3 == 0) 1.25f else 0.75f
                            drawCircle(
                                color = grainColor,
                                radius = radius,
                                center = Offset(px, py)
                            )
                        }
                        x += step
                        col++
                    }
                    y += step
                    row++
                }

                // Delicate hand-drawn doodle accents tucked subtly into margins
                drawHandDrawnStar(
                    center = Offset(size.width * 0.91f, size.height * 0.14f),
                    outerRadius = 9.dp.toPx(),
                    innerRadius = 4.2.dp.toPx(),
                    fillColor = Color.Transparent,
                    strokeColor = doodleStroke
                )
                drawHandDrawnStar(
                    center = Offset(size.width * 0.08f, size.height * 0.79f),
                    outerRadius = 7.dp.toPx(),
                    innerRadius = 3.2.dp.toPx(),
                    fillColor = Color.Transparent,
                    strokeColor = doodleStroke
                )
                // Whisper-soft hand-drawn leaf sprig in top-right margin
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
                drawPath(
                    path = stemPath,
                    color = doodleStroke,
                    style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
                )
            },
        content = content
    )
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

    val stepsEdge = 10
    val stepsCorner = 5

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
): Modifier = composed {
    if (color == Color.Transparent) return@composed this
    this.drawWithContent {
        drawContent()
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
        // Soft wax feathered under-pass
        drawPath(
            path = primaryPath,
            color = color.copy(alpha = if (dashed) 0.22f else 0.26f),
            style = Stroke(
                width = sw * 1.85f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
                pathEffect = dashEffect
            )
        )
        // Crisp hand-drawn pigment core pass
        drawPath(
            path = primaryPath,
            color = color.copy(alpha = if (dashed) 0.75f else 0.92f),
            style = Stroke(
                width = sw,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
                pathEffect = dashEffect
            )
        )
        // Secondary fine sketchy pencil echo pass (slightly different wobble phase)
        if (!dashed) {
            val echoOffset = sw * 0.52f
            val secondaryPath = buildOrganicRoundedRectPath(
                left = pad + echoOffset,
                top = pad + echoOffset * 0.6f,
                right = size.width - pad - echoOffset * 0.7f,
                bottom = size.height - pad - echoOffset * 0.9f,
                cornerRadius = cr,
                wobbleAmp = wobbleAmp * 1.15f,
                phase = seed + 2.3f,
                overshoot = 0f
            )
            drawPath(
                path = secondaryPath,
                color = color.copy(alpha = 0.36f),
                style = Stroke(
                    width = sw * 0.58f,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
        }
    }
}

/**
 * Draws a warm textured colored-pencil paper fill with soft diagonal wax-pencil shading strokes
 * and a gentle offset hand-shaded cardstock drop shadow behind the card.
 */
fun Modifier.pencilWashBackground(
    paperBase: Color,
    washColor: Color,
    cornerRadius: Dp = 26.dp,
    shadowColor: Color = Color.Transparent,
    hatchAlpha: Float = 0.14f,
    accentStripeColor: Color = Color.Transparent
): Modifier = this.drawBehind {
    val cr = cornerRadius.toPx()

    // Soft offset hand-cut cardstock shadow
    if (shadowColor != Color.Transparent) {
        val shadowOffset = 3.5.dp.toPx()
        drawRoundRect(
            color = shadowColor,
            topLeft = Offset(shadowOffset, shadowOffset),
            size = size,
            cornerRadius = CornerRadius(cr, cr)
        )
    }

    val cardClip = Path().apply {
        addRoundRect(
            RoundRect(
                rect = Rect(Offset.Zero, size),
                cornerRadius = CornerRadius(cr, cr)
            )
        )
    }

    clipPath(cardClip) {
        // Warm base paper surface
        drawRect(color = paperBase)

        // Subtle tinted corner watercolor/pencil blush
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    washColor.copy(alpha = hatchAlpha * 1.35f),
                    washColor.copy(alpha = hatchAlpha * 0.45f),
                    washColor.copy(alpha = hatchAlpha * 1.1f)
                ),
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            )
        )

        // Authentic diagonal colored-pencil wax shading strokes across the card
        val spacing = 13.dp.toPx()
        var sx = -size.height
        var idx = 0
        while (sx < size.width + size.height) {
            val pressure = if (idx % 3 == 0) 1.0f else if (idx % 2 == 0) 0.65f else 0.42f
            val strokeW = (2.4f + (idx % 3) * 0.9f).dp.toPx()
            val wobbleY = ((idx * 7) % 11 - 5).dp.toPx()
            drawLine(
                color = washColor.copy(alpha = hatchAlpha * 0.72f * pressure),
                start = Offset(sx, size.height + wobbleY),
                end = Offset(sx + size.height * 0.62f, wobbleY),
                strokeWidth = strokeW,
                cap = StrokeCap.Round
            )
            sx += spacing
            idx++
        }

        // Optional hand-colored wax ribbon stripe along the top edge
        if (accentStripeColor != Color.Transparent) {
            val stripeHeight = 7.dp.toPx()
            drawRect(
                color = accentStripeColor.copy(alpha = 0.78f),
                topLeft = Offset.Zero,
                size = Size(size.width, stripeHeight)
            )
            // Tiny cream paper-tooth breaks inside the top wax stripe
            var tx = 6.dp.toPx()
            while (tx < size.width) {
                drawLine(
                    color = paperBase.copy(alpha = 0.35f),
                    start = Offset(tx, 0f),
                    end = Offset(tx + 5.dp.toPx(), stripeHeight),
                    strokeWidth = 1.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
                tx += 14.dp.toPx()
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
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(8.dp)
    ) {
        val midY = size.height / 2f
        val path = Path().apply {
            moveTo(2.dp.toPx(), midY)
            val segs = 18
            val dx = (size.width - 4.dp.toPx()) / segs
            for (i in 1..segs) {
                val x = 2.dp.toPx() + dx * i
                val y = midY + sin(i * 1.25f) * 1.1.dp.toPx()
                lineTo(x, y)
            }
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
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
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(16.dp)
    ) {
        val r = size.height / 2f
        val barPath = Path().apply {
            addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(r, r)))
        }
        drawPath(path = barPath, color = trackColor)

        clipPath(barPath) {
            val fillW = (size.width * clamped).coerceAtLeast(size.height * 0.9f)
            val fillPath = Path().apply {
                addRoundRect(RoundRect(0f, 0f, fillW, size.height, CornerRadius(r, r)))
            }
            drawPath(path = fillPath, color = fillColor)
            clipPath(fillPath) {
                var sx = -size.height
                while (sx < fillW + size.height) {
                    drawLine(
                        color = Color.White.copy(alpha = 0.28f),
                        start = Offset(sx, size.height),
                        end = Offset(sx + size.height * 0.7f, 0f),
                        strokeWidth = 2.4.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    sx += 8.dp.toPx()
                }
            }
        }

        val outline = buildOrganicRoundedRectPath(
            left = 1.dp.toPx(),
            top = 1.dp.toPx(),
            right = size.width - 1.dp.toPx(),
            bottom = size.height - 1.dp.toPx(),
            cornerRadius = r,
            wobbleAmp = 0.55.dp.toPx(),
            phase = 1.2f
        )
        drawPath(
            path = outline,
            color = strokeColor.copy(alpha = 0.85f),
            style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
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
    modifier: Modifier = Modifier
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

    val activeFill = if (isFinalWarning) PencilBox.Coral.fill else fillColor
    val activeStroke = if (isFinalWarning) PencilBox.Coral.stroke else strokeColor

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(46.dp)
    ) {
        val radius = size.height / 2f
        val barRect = Rect(Offset.Zero, size)
        val clipBarPath = Path().apply {
            addRoundRect(RoundRect(barRect, CornerRadius(radius, radius)))
        }

        // Paper track background
        drawRoundRect(
            color = trackColor,
            cornerRadius = CornerRadius(radius, radius)
        )

        // Subtle paper hatch inside empty track
        clipPath(clipBarPath) {
            val emptyHatchSpacing = 13.dp.toPx()
            var hx = -size.height
            while (hx < size.width + size.height) {
                drawLine(
                    color = activeStroke.copy(alpha = 0.10f),
                    start = Offset(hx, size.height),
                    end = Offset(hx + size.height * 0.7f, 0f),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
                hx += emptyHatchSpacing
            }

            // Filled colored-pencil bar with diagonal wax-crayon shading lines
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
                            cornerRadius = CornerRadius(radius, radius)
                        )
                    )
                }
                drawPath(
                    path = fillPath,
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            activeFill,
                            activeFill.copy(alpha = 0.88f)
                        ),
                        startX = 0f,
                        endX = fillWidth
                    )
                )

                // Diagonal colored-pencil strokes across the filled bar
                clipPath(fillPath) {
                    val strokeGap = 10.dp.toPx()
                    var sx = -size.height
                    while (sx < fillWidth + size.height) {
                        drawLine(
                            color = Color.White.copy(alpha = 0.25f),
                            start = Offset(sx, size.height),
                            end = Offset(sx + size.height * 0.65f, 0f),
                            strokeWidth = 3.5.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = activeStroke.copy(alpha = 0.20f),
                            start = Offset(sx + 5.dp.toPx(), size.height),
                            end = Offset(sx + 5.dp.toPx() + size.height * 0.65f, 0f),
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        sx += strokeGap
                    }
                    // Soft top wax highlight
                    drawLine(
                        color = Color.White.copy(alpha = 0.40f),
                        start = Offset(radius * 0.5f, size.height * 0.22f),
                        end = Offset((fillWidth - radius * 0.5f).coerceAtLeast(radius * 0.5f), size.height * 0.22f),
                        strokeWidth = 4.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                // Playful dancing pencil-dot marker at leading edge
                val dotCenterX = (fillWidth - radius * 0.45f).coerceIn(radius * 0.45f, size.width - radius * 0.45f)
                drawCircle(
                    color = Color.White.copy(alpha = 0.92f),
                    radius = 7.dp.toPx() * edgePulse,
                    center = Offset(dotCenterX, size.height / 2f)
                )
                drawCircle(
                    color = activeStroke,
                    radius = 3.5.dp.toPx(),
                    center = Offset(dotCenterX, size.height / 2f)
                )
            }
        }

        // Organic hand-sketched double colored-pencil border around the bar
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
        drawPath(
            path = organicBar,
            color = activeStroke.copy(alpha = 0.92f),
            style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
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
        drawPath(
            path = echoBar,
            color = activeStroke.copy(alpha = 0.36f),
            style = Stroke(width = sw * 0.55f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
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

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
    ) {
        val midY = size.height * 0.55f
        val pad = 12.dp.toPx()
        val usableWidth = (size.width - pad * 2f).coerceAtLeast(1f)

        // Sketched root-brown dotted guide stem
        drawLine(
            color = sketch.barkBrown.copy(alpha = 0.30f),
            start = Offset(pad, midY),
            end = Offset(size.width - pad, midY),
            strokeWidth = 3.8.dp.toPx(),
            cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
        )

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
                color = PencilBox.Mint.fill.copy(alpha = 0.55f),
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
                    color = sketch.vineGreen.copy(alpha = 0.48f),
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

        val confettiColors = listOf(
            PencilBox.Mint.fill,
            PencilBox.Gold.fill,
            PencilBox.Coral.fill,
            PencilBox.Sky.fill,
            PencilBox.Tangerine.fill,
            PencilBox.Berry.fill
        )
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

fun DrawScope.drawHandDrawnStar(
    center: Offset,
    outerRadius: Float,
    innerRadius: Float,
    fillColor: Color,
    strokeColor: Color
) {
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
    if (fillColor != Color.Transparent) {
        drawPath(path = path, color = fillColor)
    }
    drawPath(
        path = path,
        color = strokeColor,
        style = Stroke(width = 1.9.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round)
    )
}
