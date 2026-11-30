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
import kotlin.math.sin

/**
 * Full-bleed sketchbook paper backdrop with subtle hand-drawn colored-pencil tooth grain
 * and warm tinted corner wash.
 */
@Composable
fun SketchbookPaperBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val sketch = LocalSketchbookColors.current
    Box(
        modifier = modifier
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        sketch.paperBackground,
                        sketch.paperWarm.copy(alpha = 0.55f),
                        sketch.paperBackground
                    )
                )
            )
            .drawBehind {
                // Subtle warm paper grain & faint sketchbook tooth dots
                val grainColor = sketch.pencilGrain
                val step = 28.dp.toPx()
                var row = 0
                var y = 12f
                while (y < size.height) {
                    var x = if (row % 2 == 0) 10f else 24f
                    var col = 0
                    while (x < size.width) {
                        val hash = ((row * 73 + col * 37) % 19)
                        val dx = (hash - 9) * 0.9f
                        val dy = ((hash * 5) % 11 - 5) * 0.9f
                        val radius = if (hash % 3 == 0) 1.4f else 0.85f
                        drawCircle(
                            color = grainColor,
                            radius = radius,
                            center = Offset(x + dx, y + dy)
                        )
                        x += step
                        col++
                    }
                    y += step
                    row++
                }
            },
        content = content
    )
}

/**
 * Draws an organic double-pass colored-pencil outline around any surface or card.
 * Supports dashed sketchy borders for auto-trimmed flexible steps.
 */
fun Modifier.pencilBorder(
    color: Color,
    cornerRadius: Dp = 24.dp,
    strokeWidth: Dp = 2.5.dp,
    dashed: Boolean = false
): Modifier = composed {
    this.drawWithContent {
        drawContent()
        val cr = cornerRadius.toPx()
        val sw = strokeWidth.toPx()
        val dashEffect = if (dashed) {
            PathEffect.dashPathEffect(floatArrayOf(16f, 12f), 0f)
        } else {
            null
        }
        // Primary colored-pencil pass
        drawRoundRect(
            color = color.copy(alpha = if (dashed) 0.65f else 0.88f),
            topLeft = Offset(sw / 2f, sw / 2f),
            size = Size(size.width - sw, size.height - sw),
            cornerRadius = CornerRadius(cr, cr),
            style = Stroke(width = sw, cap = StrokeCap.Round, pathEffect = dashEffect)
        )
        // Secondary slight hand-sketched offset pass for colored-pencil authenticity
        if (!dashed) {
            val offset = sw * 0.55f
            drawRoundRect(
                color = color.copy(alpha = 0.34f),
                topLeft = Offset(offset * 1.4f, offset * 0.7f),
                size = Size(size.width - offset * 2.2f, size.height - offset * 1.8f),
                cornerRadius = CornerRadius(cr, cr),
                style = Stroke(width = sw * 0.65f, cap = StrokeCap.Round)
            )
        }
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
            .height(44.dp)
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
            val emptyHatchSpacing = 14.dp.toPx()
            var hx = -size.height
            while (hx < size.width + size.height) {
                drawLine(
                    color = activeStroke.copy(alpha = 0.08f),
                    start = Offset(hx, size.height),
                    end = Offset(hx + size.height * 0.7f, 0f),
                    strokeWidth = 2.dp.toPx()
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
                    val strokeGap = 11.dp.toPx()
                    var sx = -size.height
                    while (sx < fillWidth + size.height) {
                        drawLine(
                            color = Color.White.copy(alpha = 0.24f),
                            start = Offset(sx, size.height),
                            end = Offset(sx + size.height * 0.65f, 0f),
                            strokeWidth = 3.5.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = activeStroke.copy(alpha = 0.18f),
                            start = Offset(sx + 5.dp.toPx(), size.height),
                            end = Offset(sx + 5.dp.toPx() + size.height * 0.65f, 0f),
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        sx += strokeGap
                    }
                    // Soft top wax highlight
                    drawLine(
                        color = Color.White.copy(alpha = 0.38f),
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

        // Hand-sketched double colored-pencil border around the bar
        val sw = 2.8.dp.toPx()
        drawRoundRect(
            color = activeStroke.copy(alpha = 0.9f),
            topLeft = Offset(sw / 2f, sw / 2f),
            size = Size(size.width - sw, size.height - sw),
            cornerRadius = CornerRadius(radius, radius),
            style = Stroke(width = sw, cap = StrokeCap.Round)
        )
        drawRoundRect(
            color = activeStroke.copy(alpha = 0.35f),
            topLeft = Offset(sw * 1.1f, sw * 0.3f),
            size = Size(size.width - sw * 2.1f, size.height - sw * 1.1f),
            cornerRadius = CornerRadius(radius, radius),
            style = Stroke(width = sw * 0.55f, cap = StrokeCap.Round)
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
            .height(26.dp)
    ) {
        val midY = size.height * 0.55f
        val pad = 12.dp.toPx()
        val usableWidth = (size.width - pad * 2f).coerceAtLeast(1f)

        // Sketched root-brown dotted guide stem
        drawLine(
            color = sketch.barkBrown.copy(alpha = 0.28f),
            start = Offset(pad, midY),
            end = Offset(size.width - pad, midY),
            strokeWidth = 4.dp.toPx(),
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
            // Secondary light-green pencil highlight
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
                    outerRadius = 9.dp.toPx(),
                    innerRadius = 4.3.dp.toPx(),
                    fillColor = sketch.starGold,
                    strokeColor = sketch.starStroke
                )
            } else {
                // Little budding leaf circle waiting to bloom
                drawCircle(
                    color = sketch.paperBackground,
                    radius = 5.5.dp.toPx(),
                    center = Offset(x, midY)
                )
                drawCircle(
                    color = sketch.vineGreen.copy(alpha = 0.45f),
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
 * triggered every time the toddler completes a routine segment!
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

        // Radiating colored-pencil sparkle rays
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

        // Fluttering colored-pencil leaves & mini stars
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
                // Little oval colored-pencil leaf
                drawOval(
                    color = color,
                    topLeft = Offset(px - 7.dp.toPx(), py - 4.dp.toPx()),
                    size = Size(14.dp.toPx(), 8.dp.toPx())
                )
            }
        }

        // Big joyful golden colored-pencil hero star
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

    // Pre-balanced canopy positions in normalized coordinates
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
    drawPath(path = path, color = fillColor)
    drawPath(
        path = path,
        color = strokeColor,
        style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round)
    )
}
