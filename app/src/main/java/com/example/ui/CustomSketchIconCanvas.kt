package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.CustomIconImageCodec
import com.example.data.CustomSketchIcon
import com.example.data.CustomSketchStroke
import com.example.data.SketchPoint
import com.example.data.SketchStrokeCodec
import com.example.data.SketchStrokeWidth
import com.example.domain.EmojiIconCodec
import com.example.domain.MaterialIconCatalog
import com.example.ui.theme.AccessibleContrast
import com.example.ui.theme.ColoredPencilSwatchCircle
import com.example.ui.theme.GraphiteInkLight
import com.example.ui.theme.LocalSketchbookColors
import com.example.ui.theme.PencilBox
import com.example.ui.theme.SketchCardLight
import com.example.ui.theme.SketchIconButton
import com.example.ui.theme.SketchPrimaryButton
import com.example.ui.theme.SketchSecondaryButton
import com.example.ui.theme.SketchbookPaperBackground
import com.example.ui.theme.TapDebounceTier
import com.example.ui.theme.debouncedClick
import com.example.ui.theme.debouncedClickable
import com.example.ui.theme.pencilBorder
import com.example.ui.theme.pencilWashBackground
import kotlin.math.hypot

data class SketchPencilColorOption(
    val key: String,
    val label: String,
    val fill: Color,
    val stroke: Color,
    val checkTint: Color = Color(0xFFFFFDF7)
)

object SketchPencilPalette {
    val Ink = SketchPencilColorOption(
        key = "ink",
        label = "Graphite",
        fill = GraphiteInkLight,
        stroke = Color(0xFF1A1715),
        checkTint = Color(0xFFFFFDF7)
    )
    val Eraser = SketchPencilColorOption(
        key = "eraser",
        label = "Paper Eraser",
        fill = SketchCardLight,
        stroke = Color(0xFFB5A790),
        checkTint = GraphiteInkLight
    )

    val all: List<SketchPencilColorOption> = buildList {
        add(Ink)
        PencilBox.all.forEach { swatch ->
            add(
                SketchPencilColorOption(
                    key = swatch.key,
                    label = swatch.label,
                    fill = swatch.fill,
                    stroke = swatch.stroke,
                    checkTint = swatch.onFill
                )
            )
        }
        add(Eraser)
    }

    fun colorFor(key: String): Color = when (key) {
        "ink" -> GraphiteInkLight
        "eraser" -> SketchCardLight
        else -> PencilBox.fromKey(key).fill
    }

    fun coreColorFor(key: String): Color = when (key) {
        "ink" -> Color(0xFF1F1C1A)
        "eraser" -> SketchCardLight
        else -> PencilBox.fromKey(key).stroke
    }
}

/**
 * Renders any step card icon:
 * 1. Custom uploaded image or hand-drawn sketchbook icon ("sketch_<id>")
 * 2. Arbitrary Unicode emoji ("emoji_<glyph>" or font-colored "emojic_<color>:<glyph>")
 * 3. Built-in Material rounded icon from [MaterialIconCatalog]
 */
@Composable
fun StepIconArtwork(
    iconKey: String,
    customIconsByKey: Map<String, CustomSketchIcon>,
    tint: Color,
    contentDescription: String?,
    modifier: Modifier = Modifier
) {
    val customIcon = if (CustomSketchIcon.isCustomIconKey(iconKey)) {
        customIconsByKey[iconKey]
    } else {
        null
    }
    val parsedEmoji = remember(iconKey) {
        if (EmojiIconCodec.isEmojiIconKey(iconKey)) EmojiIconCodec.parse(iconKey) else null
    }

    when {
        customIcon != null && customIcon.strokesData.isNotBlank() -> {
            CustomSketchArtwork(
                strokesData = customIcon.strokesData,
                contentDescription = contentDescription ?: customIcon.label,
                modifier = modifier
            )
        }
        parsedEmoji != null -> {
            val fontColor = EmojiIconCodec.resolveColor(parsedEmoji.fontColorKey, tint)
            EmojiGlyphArtwork(
                emoji = parsedEmoji.emoji,
                fontColor = fontColor,
                contentDescription = contentDescription ?: parsedEmoji.emoji,
                modifier = modifier
            )
        }
        else -> {
            Icon(
                imageVector = MaterialIconCatalog.iconFor(iconKey),
                contentDescription = contentDescription,
                tint = tint,
                modifier = modifier
            )
        }
    }
}

/**
 * Renders any Unicode emoji using the system font, auto-scaled to fill [modifier]'s bounds.
 * When [fontColor] is non-null, colors both text-presentation symbols and full-color emoji glyphs
 * cleanly using font color + an offscreen SrcIn tint pass.
 */
@Composable
fun EmojiGlyphArtwork(
    emoji: String,
    fontColor: Color?,
    modifier: Modifier = Modifier,
    contentDescription: String? = null
) {
    val density = LocalDensity.current
    val semanticModifier = if (contentDescription != null) {
        modifier.semantics { this.contentDescription = contentDescription }
    } else {
        modifier
    }

    BoxWithConstraints(
        modifier = semanticModifier,
        contentAlignment = Alignment.Center
    ) {
        val minDimDp = minOf(maxWidth, maxHeight)
        val fontSizeSp = with(density) {
            (minDimDp * 0.74f).toPx().coerceAtLeast(12f).toSp()
        }
        val tintModifier = if (fontColor != null) {
            Modifier
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    drawRect(color = fontColor, blendMode = BlendMode.SrcIn)
                }
        } else {
            Modifier
        }

        Text(
            text = emoji,
            style = TextStyle(
                fontSize = fontSizeSp,
                lineHeight = fontSizeSp,
                textAlign = TextAlign.Center,
                color = fontColor ?: Color.Unspecified,
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            ),
            maxLines = 1,
            softWrap = false,
            modifier = tintModifier
        )
    }
}

/**
 * Renders a saved [CustomSketchIcon]: either an uploaded WebP image icon ("img_webp:...")
 * or authentic dual-pass colored-pencil vector strokes.
 */
@Composable
fun CustomSketchArtwork(
    strokesData: String,
    modifier: Modifier = Modifier,
    contentDescription: String? = null
) {
    val isImage = remember(strokesData) { CustomIconImageCodec.isImageIconData(strokesData) }
    if (isImage) {
        val imageBitmap = remember(strokesData) {
            CustomIconImageCodec.decodeToBitmap(strokesData)?.asImageBitmap()
        }
        if (imageBitmap != null) {
            Image(
                bitmap = imageBitmap,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = modifier.clip(CircleShape)
            )
        }
        return
    }

    val strokes = remember(strokesData) { SketchStrokeCodec.decode(strokesData) }
    val semanticModifier = if (contentDescription != null) {
        modifier.semantics { this.contentDescription = contentDescription }
    } else {
        modifier
    }

    Canvas(modifier = semanticModifier) {
        for (stroke in strokes) {
            drawColoredPencilStroke(stroke)
        }
    }
}

private fun DrawScope.drawColoredPencilStroke(stroke: CustomSketchStroke) {
    if (stroke.points.isEmpty()) return
    val baseDim = size.minDimension.coerceAtLeast(1f)
    val widthSpec = SketchStrokeWidth.fromCode(stroke.widthCode)
    val strokePx = (baseDim * widthSpec.widthFraction).coerceAtLeast(2.2f)
    val outerColor = SketchPencilPalette.colorFor(stroke.colorKey)
    val coreColor = SketchPencilPalette.coreColorFor(stroke.colorKey)
    val isEraser = stroke.colorKey == "eraser"

    if (stroke.points.size == 1) {
        val pt = stroke.points[0]
        val center = Offset(pt.x * size.width, pt.y * size.height)
        if (!isEraser) {
            drawCircle(
                color = outerColor.copy(alpha = 0.32f),
                radius = strokePx * 0.72f,
                center = center
            )
        }
        drawCircle(
            color = if (isEraser) outerColor else outerColor.copy(alpha = 0.92f),
            radius = strokePx * 0.52f,
            center = center
        )
        return
    }

    val path = Path().apply {
        val first = stroke.points.first()
        moveTo(first.x * size.width, first.y * size.height)
        for (i in 1 until stroke.points.size) {
            val prev = stroke.points[i - 1]
            val curr = stroke.points[i]
            val midX = ((prev.x + curr.x) * 0.5f) * size.width
            val midY = ((prev.y + curr.y) * 0.5f) * size.height
            quadraticTo(
                prev.x * size.width,
                prev.y * size.height,
                midX,
                midY
            )
        }
        val last = stroke.points.last()
        lineTo(last.x * size.width, last.y * size.height)
    }

    if (isEraser) {
        drawPath(
            path = path,
            color = outerColor,
            style = Stroke(width = strokePx * 1.45f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    } else {
        // Soft colored-pencil wax feathering under-pass
        drawPath(
            path = path,
            color = outerColor.copy(alpha = 0.34f),
            style = Stroke(width = strokePx * 1.38f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        // Rich colored-pencil pigment main pass
        drawPath(
            path = path,
            color = outerColor.copy(alpha = 0.92f),
            style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        // Subtle deeper pencil grain core
        drawPath(
            path = path,
            color = coreColor.copy(alpha = 0.38f),
            style = Stroke(width = strokePx * 0.42f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

/**
 * Interactive kid-friendly colored-pencil Sketchpad sheet for drawing custom step icons.
 */
@Composable
fun SketchIconDrawerSheetContent(
    initialLabel: String = "",
    onCancel: () -> Unit,
    onSaveDrawing: (label: String, strokesData: String) -> Unit
) {
    val sketch = LocalSketchbookColors.current
    var label by remember { mutableStateOf(initialLabel) }
    var selectedColorKey by remember { mutableStateOf("coral") }
    var selectedWidth by remember { mutableStateOf(SketchStrokeWidth.MEDIUM) }

    val committedStrokes = remember { mutableStateListOf<CustomSketchStroke>() }
    var activePoints by remember { mutableStateOf<List<SketchPoint>>(emptyList()) }

    val hasDrawing = committedStrokes.isNotEmpty() || activePoints.isNotEmpty()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Brush,
                contentDescription = null,
                tint = PencilBox.fromKey(
                    if (selectedColorKey == "ink" || selectedColorKey == "eraser") "coral" else selectedColorKey
                ).stroke,
                modifier = Modifier.size(28.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Draw Your Own Icon",
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = "Use colored pencils to sketch anything for your routine!",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Square cold-press cream sketchbook drawing canvas
        Box(
            modifier = Modifier
                .widthIn(max = 310.dp)
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(28.dp))
                .background(SketchCardLight)
                .pencilBorder(
                    color = sketch.barkBrown.copy(alpha = 0.85f),
                    cornerRadius = 28.dp,
                    strokeWidth = 2.8.dp,
                    seed = 4.1f
                )
                .testTag("sketchpad_canvas")
                .pointerInput(selectedColorKey, selectedWidth) {
                    detectTapGestures { offset ->
                        val nx = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        val ny = (offset.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                        if (committedStrokes.size < SketchStrokeCodec.MAX_STROKES) {
                            committedStrokes.add(
                                CustomSketchStroke(
                                    colorKey = selectedColorKey,
                                    widthCode = selectedWidth.code,
                                    points = listOf(SketchPoint(nx, ny))
                                )
                            )
                        }
                    }
                }
                .pointerInput(selectedColorKey, selectedWidth) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            val nx = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            val ny = (offset.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                            activePoints = listOf(SketchPoint(nx, ny))
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val nx = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            val ny = (change.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                            val last = activePoints.lastOrNull()
                            if (last == null || hypot(nx - last.x, ny - last.y) >= 0.012f) {
                                activePoints = activePoints + SketchPoint(nx, ny)
                            }
                        },
                        onDragEnd = {
                            if (activePoints.isNotEmpty() && committedStrokes.size < SketchStrokeCodec.MAX_STROKES) {
                                committedStrokes.add(
                                    CustomSketchStroke(
                                        colorKey = selectedColorKey,
                                        widthCode = selectedWidth.code,
                                        points = activePoints
                                    )
                                )
                            }
                            activePoints = emptyList()
                        },
                        onDragCancel = {
                            activePoints = emptyList()
                        }
                    )
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                // Subtle dashed circular medallion guide so drawings frame nicely inside badges
                val guideRadius = size.minDimension * 0.43f
                drawCircle(
                    color = Color(0xFFD6C7AF).copy(alpha = 0.45f),
                    radius = guideRadius,
                    center = Offset(size.width / 2f, size.height / 2f),
                    style = Stroke(
                        width = 1.6.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
                    )
                )

                for (stroke in committedStrokes) {
                    drawColoredPencilStroke(stroke)
                }
                if (activePoints.isNotEmpty()) {
                    drawColoredPencilStroke(
                        CustomSketchStroke(
                            colorKey = selectedColorKey,
                            widthCode = selectedWidth.code,
                            points = activePoints
                        )
                    )
                }
            }

            if (!hasDrawing) {
                Text(
                    text = "Draw here with your finger!",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color(0xFF9C8F7C),
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }

        // Colored-pencil color tray
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SketchPencilPalette.all.forEach { option ->
                ColoredPencilSwatchCircle(
                    fillColor = option.fill,
                    strokeColor = option.stroke,
                    selected = selectedColorKey == option.key,
                    label = option.label,
                    checkTint = option.checkTint,
                    onClick = { selectedColorKey = option.key },
                    modifier = Modifier.testTag("sketch_color_${option.key}")
                )
            }
        }

        // Tip size + Undo / Clear controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SketchStrokeWidth.entries.forEach { widthOption ->
                val isSelected = selectedWidth == widthOption
                val dotSize = when (widthOption) {
                    SketchStrokeWidth.FINE -> 8.dp
                    SketchStrokeWidth.MEDIUM -> 14.dp
                    SketchStrokeWidth.CHUNKY -> 21.dp
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier
                        .height(52.dp)
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .debouncedClickable { selectedWidth = widthOption }
                        .pencilBorder(
                            color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                            cornerRadius = 16.dp,
                            strokeWidth = 2.dp
                        )
                        .testTag("sketch_size_${widthOption.code}")
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(dotSize)
                                .clip(CircleShape)
                                .background(
                                    if (selectedColorKey == "eraser") {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        SketchPencilPalette.colorFor(selectedColorKey)
                                    }
                                )
                        )
                    }
                }
            }

            SketchSecondaryButton(
                onClick = {
                    if (committedStrokes.isNotEmpty()) {
                        committedStrokes.removeAt(committedStrokes.lastIndex)
                    }
                },
                enabled = committedStrokes.isNotEmpty(),
                tintColor = sketch.barkBrown,
                strokeColor = sketch.barkBrown,
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                debounceTier = TapDebounceTier.Stepper,
                modifier = Modifier
                    .height(52.dp)
                    .testTag("sketch_undo_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Undo,
                    contentDescription = stringResource(id = R.string.undo_stroke),
                    modifier = Modifier.size(22.dp)
                )
            }

            SketchSecondaryButton(
                onClick = {
                    committedStrokes.clear()
                    activePoints = emptyList()
                },
                enabled = hasDrawing,
                tintColor = PencilBox.Coral.fill,
                strokeColor = PencilBox.Coral.stroke,
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier
                    .height(52.dp)
                    .testTag("sketch_clear_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteSweep,
                    contentDescription = stringResource(id = R.string.clear_canvas),
                    tint = PencilBox.Coral.stroke,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        OutlinedTextField(
            value = label,
            onValueChange = { label = it.take(30) },
            label = { Text("Name your drawing (optional)") },
            placeholder = { Text("e.g., Cookie, Dino, Rocket") },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("sketch_label_input")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SketchSecondaryButton(
                onClick = onCancel,
                tintColor = sketch.barkBrown,
                strokeColor = sketch.barkBrown,
                cornerRadius = 20.dp,
                modifier = Modifier
                    .height(60.dp)
                    .weight(0.4f)
            ) {
                Text("Cancel", style = MaterialTheme.typography.titleMedium)
            }

            SketchPrimaryButton(
                onClick = {
                    val encoded = SketchStrokeCodec.encode(committedStrokes.toList())
                    if (encoded.isNotBlank()) {
                        onSaveDrawing(label.trim().ifBlank { "My Drawing" }, encoded)
                    }
                },
                enabled = committedStrokes.isNotEmpty(),
                fillColor = MaterialTheme.colorScheme.primary,
                strokeColor = if (sketch.isDark) PencilBox.Mint.fill else Color(0xFF1D4D25),
                contentColor = MaterialTheme.colorScheme.onPrimary,
                cornerRadius = 20.dp,
                modifier = Modifier
                    .height(60.dp)
                    .weight(0.6f)
                    .testTag("save_drawing_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(id = R.string.save_drawing),
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

/**
 * Full-screen edge-to-edge drawing studio for creating OR editing existing custom vector drawings.
 *
 * UI/UX & WCAG 2.1 AA enhancements:
 * - Decluttered Top Bar (Close, Title, Save) for spacious 360dp layouts.
 * - Dedicated Canvas Action Row beneath the canvas: Undo, Redo, Recoverable Clear, and Save Copy.
 * - Unsaved-change guard only prompts when strokes or label actually differ from initial values.
 */
@Composable
fun FullScreenSketchpadDialog(
    initialLabel: String = "",
    initialStrokesData: String? = null,
    isEditingExisting: Boolean = false,
    onCancel: () -> Unit,
    onSaveDrawing: (label: String, strokesData: String) -> Unit,
    onSaveAsCopy: ((label: String, strokesData: String) -> Unit)? = null
) {
    val sketch = LocalSketchbookColors.current
    val accessible = AccessibleContrast.rememberUiColors()
    val decodedInitialStrokes = remember(initialStrokesData) {
        initialStrokesData?.let { SketchStrokeCodec.decode(it) }.orEmpty()
    }
    val initialEncodedSnapshot = remember(decodedInitialStrokes) {
        SketchStrokeCodec.encode(decodedInitialStrokes)
    }

    var label by remember(initialLabel) { mutableStateOf(initialLabel) }
    var selectedColorKey by remember { mutableStateOf("coral") }
    var selectedWidth by remember { mutableStateOf(SketchStrokeWidth.MEDIUM) }
    var toolsExpanded by remember { mutableStateOf(true) }
    var showDiscardConfirm by remember { mutableStateOf(false) }

    val committedStrokes = remember(initialStrokesData) {
        mutableStateListOf<CustomSketchStroke>().apply { addAll(decodedInitialStrokes) }
    }
    val undoSnapshots = remember(initialStrokesData) { mutableStateListOf<List<CustomSketchStroke>>() }
    val redoSnapshots = remember(initialStrokesData) { mutableStateListOf<List<CustomSketchStroke>>() }
    var activePoints by remember { mutableStateOf<List<SketchPoint>>(emptyList()) }
    val hasDrawing = committedStrokes.isNotEmpty() || activePoints.isNotEmpty()
    val canUndo = undoSnapshots.isNotEmpty() || committedStrokes.isNotEmpty()
    val canRedo = redoSnapshots.isNotEmpty()

    val hasUnsavedChanges = remember(committedStrokes.toList(), activePoints, label, initialEncodedSnapshot, initialLabel, isEditingExisting) {
        if (isEditingExisting) {
            activePoints.isNotEmpty() ||
                label.trim() != initialLabel.trim() ||
                SketchStrokeCodec.encode(committedStrokes.toList()) != initialEncodedSnapshot
        } else {
            committedStrokes.isNotEmpty() || activePoints.isNotEmpty()
        }
    }

    fun pushStrokeWithHistory(stroke: CustomSketchStroke) {
        if (committedStrokes.size >= SketchStrokeCodec.MAX_STROKES) return
        undoSnapshots.add(committedStrokes.toList())
        redoSnapshots.clear()
        committedStrokes.add(stroke)
    }

    fun performUndo() {
        if (undoSnapshots.isNotEmpty()) {
            redoSnapshots.add(committedStrokes.toList())
            val prev = undoSnapshots.removeAt(undoSnapshots.lastIndex)
            committedStrokes.clear()
            committedStrokes.addAll(prev)
        } else if (committedStrokes.isNotEmpty()) {
            redoSnapshots.add(committedStrokes.toList())
            committedStrokes.removeAt(committedStrokes.lastIndex)
        }
    }

    fun performRedo() {
        if (redoSnapshots.isNotEmpty()) {
            undoSnapshots.add(committedStrokes.toList())
            val next = redoSnapshots.removeAt(redoSnapshots.lastIndex)
            committedStrokes.clear()
            committedStrokes.addAll(next)
        }
    }

    fun performClear() {
        if (committedStrokes.isNotEmpty()) {
            undoSnapshots.add(committedStrokes.toList())
            redoSnapshots.clear()
            committedStrokes.clear()
        }
        activePoints = emptyList()
    }

    val selectedColorOption = remember(selectedColorKey) {
        SketchPencilPalette.all.firstOrNull { it.key == selectedColorKey } ?: SketchPencilPalette.Ink
    }

    fun requestClose() {
        if (hasUnsavedChanges) {
            showDiscardConfirm = true
        } else {
            onCancel()
        }
    }

    Dialog(
        onDismissRequest = { requestClose() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BackHandler { requestClose() }

        SketchbookPaperBackground(
            modifier = Modifier
                .fillMaxSize()
                .testTag("fullscreen_sketchpad_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Decluttered Top Bar: Close, Studio/Edit Title, Save (spacious even on 360dp phones)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SketchIconButton(
                        onClick = { requestClose() },
                        icon = Icons.Rounded.Close,
                        contentDescription = "Close drawing studio",
                        tint = MaterialTheme.colorScheme.onBackground,
                        ringColor = accessible.cardBorder,
                        buttonSize = 48.dp,
                        ringSize = 42.dp,
                        iconSize = 22.dp,
                        modifier = Modifier.testTag("fullscreen_sketch_close")
                    )

                    Text(
                        text = if (isEditingExisting) {
                            stringResource(id = R.string.edit_drawing_title)
                        } else {
                            stringResource(id = R.string.fullscreen_drawing_title)
                        },
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f),
                        maxLines = 1
                    )

                    SketchPrimaryButton(
                        onClick = {
                            val encoded = SketchStrokeCodec.encode(committedStrokes.toList())
                            if (encoded.isNotBlank()) {
                                onSaveDrawing(label.trim().ifBlank { "My Drawing" }, encoded)
                            }
                        },
                        enabled = committedStrokes.isNotEmpty(),
                        fillColor = accessible.primaryActionFill,
                        strokeColor = accessible.selectedChipBorder,
                        contentColor = accessible.onPrimaryAction,
                        cornerRadius = 18.dp,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("save_drawing_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Save",
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                }

                // Maximized square cold-press sketchbook paper canvas
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    val canvasSide = minOf(maxWidth, maxHeight).coerceAtLeast(200.dp)
                    Box(
                        modifier = Modifier
                            .size(canvasSide)
                            .clip(RoundedCornerShape(30.dp))
                            .background(SketchCardLight)
                            .pencilBorder(
                                color = accessible.cardBorder,
                                cornerRadius = 30.dp,
                                strokeWidth = 3.dp,
                                seed = 4.1f
                            )
                            .testTag("sketchpad_canvas")
                            .pointerInput(selectedColorKey, selectedWidth) {
                                detectTapGestures { offset ->
                                    val nx = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    val ny = (offset.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    pushStrokeWithHistory(
                                        CustomSketchStroke(
                                            colorKey = selectedColorKey,
                                            widthCode = selectedWidth.code,
                                            points = listOf(SketchPoint(nx, ny))
                                        )
                                    )
                                }
                            }
                            .pointerInput(selectedColorKey, selectedWidth) {
                                detectDragGestures(
                                    onDragStart = { offset ->
                                        val nx = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                        val ny = (offset.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                        activePoints = listOf(SketchPoint(nx, ny))
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        val nx = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                        val ny = (change.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                        val last = activePoints.lastOrNull()
                                        if (last == null || hypot(nx - last.x, ny - last.y) >= 0.010f) {
                                            activePoints = activePoints + SketchPoint(nx, ny)
                                        }
                                    },
                                    onDragEnd = {
                                        if (activePoints.isNotEmpty()) {
                                            pushStrokeWithHistory(
                                                CustomSketchStroke(
                                                    colorKey = selectedColorKey,
                                                    widthCode = selectedWidth.code,
                                                    points = activePoints
                                                )
                                            )
                                        }
                                        activePoints = emptyList()
                                    },
                                    onDragCancel = {
                                        activePoints = emptyList()
                                    }
                                )
                            }
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val guideRadius = size.minDimension * 0.43f
                            drawCircle(
                                color = Color(0xFFD6C7AF).copy(alpha = 0.48f),
                                radius = guideRadius,
                                center = Offset(size.width / 2f, size.height / 2f),
                                style = Stroke(
                                    width = 1.8.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 12f), 0f)
                                )
                            )

                            for (stroke in committedStrokes) {
                                drawColoredPencilStroke(stroke)
                            }
                            if (activePoints.isNotEmpty()) {
                                drawColoredPencilStroke(
                                    CustomSketchStroke(
                                        colorKey = selectedColorKey,
                                        widthCode = selectedWidth.code,
                                        points = activePoints
                                    )
                                )
                            }
                        }

                        if (!hasDrawing) {
                            Text(
                                text = "Draw here with your finger!",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color(0xFF6B625B),
                                modifier = Modifier.align(Alignment.Center)
                            )
                        }
                    }
                }

                // Dedicated Canvas Action Row: Undo, Redo, Recoverable Clear, and Save as Copy
                Row(
                    modifier = Modifier
                        .widthIn(max = 620.dp)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SketchIconButton(
                        onClick = { performUndo() },
                        enabled = canUndo,
                        icon = Icons.AutoMirrored.Rounded.Undo,
                        contentDescription = stringResource(id = R.string.undo_stroke),
                        tint = if (canUndo) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                        ringColor = if (canUndo) accessible.cardBorder else MaterialTheme.colorScheme.outline,
                        buttonSize = 48.dp,
                        ringSize = 42.dp,
                        iconSize = 22.dp,
                        debounceTier = TapDebounceTier.Stepper,
                        modifier = Modifier.testTag("sketch_undo_button")
                    )

                    SketchIconButton(
                        onClick = { performRedo() },
                        enabled = canRedo,
                        icon = Icons.AutoMirrored.Rounded.Redo,
                        contentDescription = stringResource(id = R.string.redo_stroke),
                        tint = if (canRedo) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                        ringColor = if (canRedo) accessible.cardBorder else MaterialTheme.colorScheme.outline,
                        buttonSize = 48.dp,
                        ringSize = 42.dp,
                        iconSize = 22.dp,
                        debounceTier = TapDebounceTier.Stepper,
                        modifier = Modifier.testTag("sketch_redo_button")
                    )

                    Spacer(modifier = Modifier.weight(1f))

                    if (isEditingExisting && onSaveAsCopy != null) {
                        SketchSecondaryButton(
                            onClick = {
                                val encoded = SketchStrokeCodec.encode(committedStrokes.toList())
                                if (encoded.isNotBlank()) {
                                    onSaveAsCopy(label.trim().ifBlank { "My Drawing" }, encoded)
                                }
                            },
                            enabled = committedStrokes.isNotEmpty(),
                            tintColor = accessible.cardBorder,
                            strokeColor = accessible.cardBorder,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            cornerRadius = 16.dp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("save_drawing_copy_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = stringResource(id = R.string.save_as_copy),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    SketchIconButton(
                        onClick = { performClear() },
                        enabled = hasDrawing,
                        icon = Icons.Rounded.DeleteSweep,
                        contentDescription = stringResource(id = R.string.clear_canvas),
                        tint = if (hasDrawing) accessible.destructiveText else MaterialTheme.colorScheme.outline,
                        ringColor = if (hasDrawing) accessible.destructiveText else MaterialTheme.colorScheme.outline,
                        washColor = PencilBox.Coral.fill,
                        buttonSize = 48.dp,
                        ringSize = 42.dp,
                        iconSize = 22.dp,
                        modifier = Modifier.testTag("sketch_clear_button")
                    )
                }

                // Collapsible Color & Brush Tool Dock
                AnimatedContent(
                    targetState = toolsExpanded,
                    transitionSpec = { fadeIn().togetherWith(fadeOut()) },
                    label = "fullscreen_sketch_tools_dock",
                    modifier = Modifier.fillMaxWidth()
                ) { expanded ->
                    if (expanded) {
                        Box(
                            modifier = Modifier
                                .widthIn(max = 620.dp)
                                .fillMaxWidth()
                                .pencilWashBackground(
                                    paperBase = MaterialTheme.colorScheme.surface,
                                    washColor = selectedColorOption.fill,
                                    cornerRadius = 24.dp,
                                    hatchAlpha = 0.08f
                                )
                                .pencilBorder(
                                    color = sketch.barkBrown.copy(alpha = 0.72f),
                                    cornerRadius = 24.dp,
                                    strokeWidth = 2.dp
                                )
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                // Tool dock header with active color readout + Collapse button
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(20.dp)
                                                .clip(CircleShape)
                                                .background(selectedColorOption.fill)
                                                .pencilBorder(
                                                    color = selectedColorOption.stroke,
                                                    cornerRadius = 10.dp,
                                                    strokeWidth = 1.6.dp
                                                )
                                        )
                                        Text(
                                            text = selectedColorOption.label,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }

                                    SketchSecondaryButton(
                                        onClick = { toolsExpanded = false },
                                        tintColor = sketch.barkBrown,
                                        strokeColor = sketch.barkBrown,
                                        cornerRadius = 14.dp,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("toggle_drawing_tools_button")
                                    ) {
                                        Text(
                                            text = stringResource(id = R.string.hide_drawing_tools),
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Icon(
                                            imageVector = Icons.Rounded.KeyboardArrowDown,
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }

                                // Colored-pencil color tray
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    SketchPencilPalette.all.forEach { option ->
                                        ColoredPencilSwatchCircle(
                                            fillColor = option.fill,
                                            strokeColor = option.stroke,
                                            selected = selectedColorKey == option.key,
                                            label = option.label,
                                            checkTint = option.checkTint,
                                            onClick = { selectedColorKey = option.key },
                                            modifier = Modifier.testTag("sketch_color_${option.key}")
                                        )
                                    }
                                }

                                // Brush sizes + optional label input side by side
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    SketchStrokeWidth.entries.forEach { widthOption ->
                                        val isSelected = selectedWidth == widthOption
                                        val dotSize = when (widthOption) {
                                            SketchStrokeWidth.FINE -> 8.dp
                                            SketchStrokeWidth.MEDIUM -> 14.dp
                                            SketchStrokeWidth.CHUNKY -> 21.dp
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                                            },
                                            modifier = Modifier
                                                .height(48.dp)
                                                .weight(1f)
                                                .clip(RoundedCornerShape(14.dp))
                                                .debouncedClickable { selectedWidth = widthOption }
                                                .pencilBorder(
                                                    color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                                    cornerRadius = 14.dp,
                                                    strokeWidth = 2.dp
                                                )
                                                .testTag("sketch_size_${widthOption.code}")
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxSize(),
                                                horizontalArrangement = Arrangement.Center,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(dotSize)
                                                        .clip(CircleShape)
                                                        .background(
                                                            if (selectedColorKey == "eraser") {
                                                                MaterialTheme.colorScheme.onSurface
                                                            } else {
                                                                SketchPencilPalette.colorFor(selectedColorKey)
                                                            }
                                                        )
                                                )
                                            }
                                        }
                                    }
                                }

                                OutlinedTextField(
                                    value = label,
                                    onValueChange = { label = it.take(30) },
                                    label = { Text("Name your drawing (optional)") },
                                    placeholder = { Text("e.g., Cookie, Dino, Rocket") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("sketch_label_input")
                                )
                            }
                        }
                    } else {
                        // Collapsed floating pill to maximize full-screen drawing area
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                shape = RoundedCornerShape(26.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                                shadowElevation = 4.dp,
                                modifier = Modifier
                                    .height(52.dp)
                                    .clip(RoundedCornerShape(26.dp))
                                    .debouncedClickable { toolsExpanded = true }
                                    .pencilBorder(
                                        color = selectedColorOption.stroke,
                                        cornerRadius = 26.dp,
                                        strokeWidth = 2.2.dp
                                    )
                                    .testTag("toggle_drawing_tools_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(selectedColorOption.fill)
                                            .pencilBorder(
                                                color = selectedColorOption.stroke,
                                                cornerRadius = 11.dp,
                                                strokeWidth = 1.6.dp
                                            )
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.Palette,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "${stringResource(id = R.string.show_drawing_tools)} · ${selectedColorOption.label}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowUp,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showDiscardConfirm) {
            AlertDialog(
                onDismissRequest = { showDiscardConfirm = false },
                title = { Text(stringResource(id = R.string.discard_drawing_title)) },
                text = { Text(stringResource(id = R.string.discard_drawing_body)) },
                confirmButton = {
                    TextButton(
                        onClick = debouncedClick {
                            showDiscardConfirm = false
                            onCancel()
                        },
                        modifier = Modifier.testTag("confirm_discard_drawing_button")
                    ) {
                        Text(
                            text = stringResource(id = R.string.discard),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = debouncedClick { showDiscardConfirm = false }) {
                        Text(stringResource(id = R.string.keep_drawing))
                    }
                }
            )
        }
    }
}

