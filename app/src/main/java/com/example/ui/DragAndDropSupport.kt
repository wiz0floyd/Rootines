package com.example.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.isActive

/**
 * Viewport-locked drag-and-drop state controller for LazyColumn lists with optional fixed headers
 * and non-draggable footers.
 *
 * Key invariants:
 * - Tracks the held card in LazyColumn viewport coordinates (`draggedVisualTop`), so
 *   `translationY = draggedVisualTop - currentItem.offset` has zero jump across unequal-height
 *   swaps and programmatic scrolling.
 * - Owns the drag gesture on the LazyColumn container (`PointerEventPass.Initial`) hit-tested
 *   against registered drag handles, preventing ModalBottomSheet/LazyColumn scroll hijacking,
 *   scale distortion, and item-disposal stuck states (`try / finally` always cleans up).
 * - Preserves `LazyListState.firstVisibleItemIndex` anchor on swaps involving the top visible item.
 * - Locks swaps until keys + layout reflect the in-flight move and uses 0.48/0.52 midpoint
 *   hysteresis to prevent double-swaps or ping-pong oscillation.
 * - Auto-scrolls strictly within the draggable item range and clamps scroll deltas so the
 *   dragged item's layout slot stays mounted in LazyColumn.
 */
class LazyColumnDragDropState(
    val listState: LazyListState,
    private val getKeys: () -> List<String>,
    private val onMove: (fromIndex: Int, toIndex: Int) -> Unit,
    private val onDragEnd: () -> Unit,
    private val densityPxPerDp: Float = 2.75f
) {
    var draggingKey by mutableStateOf<String?>(null)
        private set

    private var draggedVisualTop by mutableFloatStateOf(0f)
    private var draggedItemSize by mutableIntStateOf(0)

    internal var autoScrollVelocityPxPerSec by mutableFloatStateOf(0f)
        private set

    internal var hasPendingSwap by mutableStateOf(false)
        private set

    internal val needsFrameLoop: Boolean
        get() = draggingKey != null && (autoScrollVelocityPxPerSec != 0f || hasPendingSwap)

    val draggingOffsetY: Float
        get() = draggingKey?.let { itemOffsetY(it) } ?: 0f

    private var pendingSwapExpectedKeyIndex: Int? = null
    private var pendingSwapExpectedLazyIndex: Int? = null
    private var pendingSwapRequestedAtMs: Long = 0L

    private var pendingAnchorIndex: Int? = null
    private var pendingAnchorOffset: Int = 0
    private var pendingAnchorSourceKeys: List<String>? = null

    private var containerCoords: LayoutCoordinates? = null
    private val handleCoordsByKey = mutableMapOf<String, LayoutCoordinates>()

    fun itemOffsetY(itemKey: String): Float {
        if (draggingKey != itemKey) return 0f
        val currentItem = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == itemKey }
            ?: return 0f
        return draggedVisualTop - currentItem.offset.toFloat()
    }

    internal fun onContainerPositioned(coords: LayoutCoordinates) {
        containerCoords = coords
    }

    internal fun registerHandle(itemKey: String, coords: LayoutCoordinates) {
        handleCoordsByKey[itemKey] = coords
    }

    internal fun unregisterHandle(itemKey: String) {
        handleCoordsByKey.remove(itemKey)
    }

    internal fun findHandleAt(positionInContainer: Offset): String? {
        val container = containerCoords?.takeIf { it.isAttached } ?: return null
        val validKeys = getKeys().toSet()
        for ((key, handleCoords) in handleCoordsByKey) {
            if (key !in validKeys || !handleCoords.isAttached) continue
            val rect = try {
                container.localBoundingBoxOf(handleCoords, clipBounds = true)
            } catch (_: Throwable) {
                continue
            }
            if (!rect.isEmpty && rect.contains(positionInContainer)) {
                return key
            }
        }
        return null
    }

    fun startDrag(itemKey: String): Boolean {
        val currentItem = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == itemKey }
            ?: return false
        clearPendingSwap()
        draggingKey = itemKey
        draggedVisualTop = currentItem.offset.toFloat()
        draggedItemSize = currentItem.size
        autoScrollVelocityPxPerSec = 0f
        return true
    }

    /**
     * Applies a vertical pointer delta in unscaled LazyColumn viewport pixels.
     * Returns true if an item swap was triggered (so caller can fire haptics).
     */
    fun dragBy(deltaY: Float): Boolean {
        val activeKey = draggingKey ?: return false
        val layoutInfo = listState.layoutInfo
        val currentItem = layoutInfo.visibleItemsInfo.firstOrNull { it.key == activeKey }
        if (currentItem != null && currentItem.size > 0) {
            draggedItemSize = currentItem.size
        }

        val viewportStart = layoutInfo.viewportStartOffset.toFloat()
        val viewportEnd = layoutInfo.viewportEndOffset.toFloat()
        val halfSize = draggedItemSize / 2f
        val nextTop = draggedVisualTop + deltaY
        val minTop = minOf(draggedVisualTop, viewportStart - halfSize)
        val maxTop = maxOf(draggedVisualTop, viewportEnd - halfSize)
        draggedVisualTop = nextTop.coerceIn(minTop, maxTop)

        return evaluateSwapAndAutoScroll()
    }

    internal fun evaluateSwapAndAutoScroll(): Boolean {
        val activeKey = draggingKey ?: return false
        val keys = getKeys()
        val fromIndex = keys.indexOf(activeKey)
        if (fromIndex < 0) {
            endDrag()
            return false
        }

        val layoutInfo = listState.layoutInfo
        val currentItem = layoutInfo.visibleItemsInfo.firstOrNull { it.key == activeKey }
        if (currentItem == null) {
            autoScrollVelocityPxPerSec = 0f
            return false
        }
        if (currentItem.size > 0) {
            draggedItemSize = currentItem.size
        }

        val expectedKeyIdx = pendingSwapExpectedKeyIndex
        val expectedLazyIdx = pendingSwapExpectedLazyIndex
        if (expectedKeyIdx != null && expectedLazyIdx != null) {
            val settled = fromIndex == expectedKeyIdx && currentItem.index == expectedLazyIdx
            val timedOut = (System.currentTimeMillis() - pendingSwapRequestedAtMs) >= SWAP_LOCK_TIMEOUT_MS
            if (settled || timedOut) {
                clearPendingSwap()
            } else {
                autoScrollVelocityPxPerSec = 0f
                return false
            }
        }

        val draggedCenterY = draggedVisualTop + draggedItemSize / 2f

        // Check swap upward (0.48 threshold prevents oscillation for arbitrary unequal item heights)
        if (fromIndex > 0) {
            val prevKey = keys[fromIndex - 1]
            val prevItem = layoutInfo.visibleItemsInfo.firstOrNull { it.key == prevKey }
            if (prevItem != null && draggedCenterY < prevItem.offset + prevItem.size * 0.48f) {
                triggerSwap(
                    fromIndex = fromIndex,
                    toIndex = fromIndex - 1,
                    currentLazyIndex = currentItem.index,
                    targetLazyIndex = prevItem.index
                )
                return true
            }
        }

        // Check swap downward (0.52 threshold prevents oscillation for arbitrary unequal item heights)
        if (fromIndex < keys.lastIndex) {
            val nextKey = keys[fromIndex + 1]
            val nextItem = layoutInfo.visibleItemsInfo.firstOrNull { it.key == nextKey }
            if (nextItem != null && draggedCenterY > nextItem.offset + nextItem.size * 0.52f) {
                triggerSwap(
                    fromIndex = fromIndex,
                    toIndex = fromIndex + 1,
                    currentLazyIndex = currentItem.index,
                    targetLazyIndex = nextItem.index
                )
                return true
            }
        }

        updateBoundedAutoScrollVelocity(
            layoutInfo = layoutInfo,
            keys = keys,
            fromIndex = fromIndex
        )
        return false
    }

    private fun triggerSwap(
        fromIndex: Int,
        toIndex: Int,
        currentLazyIndex: Int,
        targetLazyIndex: Int
    ) {
        val currentKeysSnapshot = getKeys()
        pendingSwapExpectedKeyIndex = toIndex
        pendingSwapExpectedLazyIndex = targetLazyIndex
        pendingSwapRequestedAtMs = System.currentTimeMillis()
        hasPendingSwap = true
        autoScrollVelocityPxPerSec = 0f

        val firstVisibleIdx = listState.firstVisibleItemIndex
        val firstVisibleOffset = listState.firstVisibleItemScrollOffset
        val touchesFirstVisible = currentLazyIndex == firstVisibleIdx || targetLazyIndex == firstVisibleIdx

        if (touchesFirstVisible) {
            pendingAnchorIndex = firstVisibleIdx
            pendingAnchorOffset = firstVisibleOffset
            pendingAnchorSourceKeys = currentKeysSnapshot
        }

        onMove(fromIndex, toIndex)
    }

    /**
     * Records the current first-visible scroll position so that once [keys] recomposes with a
     * reordered list (e.g., from accessible Up/Down buttons), [LazyListState] keeps the viewport
     * anchored instead of chasing the moved first item.
     */
    fun preserveFirstVisibleAnchorForMove(fromLazyIndex: Int, toLazyIndex: Int) {
        val firstVisibleIdx = listState.firstVisibleItemIndex
        if (fromLazyIndex == firstVisibleIdx || toLazyIndex == firstVisibleIdx) {
            pendingAnchorIndex = firstVisibleIdx
            pendingAnchorOffset = listState.firstVisibleItemScrollOffset
            pendingAnchorSourceKeys = getKeys()
        }
    }

    internal fun applyPendingAnchorIfKeysChanged(latestKeys: List<String>) {
        val anchorIdx = pendingAnchorIndex ?: return
        if (latestKeys != pendingAnchorSourceKeys) {
            val anchorOffset = pendingAnchorOffset
            pendingAnchorIndex = null
            pendingAnchorOffset = 0
            pendingAnchorSourceKeys = null
            listState.requestScrollToItem(anchorIdx, anchorOffset)
        }
    }

    private fun updateBoundedAutoScrollVelocity(
        layoutInfo: LazyListLayoutInfo,
        keys: List<String>,
        fromIndex: Int
    ) {
        val viewportStart = layoutInfo.viewportStartOffset.toFloat()
        val viewportEnd = layoutInfo.viewportEndOffset.toFloat()
        val viewportHeight = (viewportEnd - viewportStart).coerceAtLeast(1f)
        val edgeZone = (viewportHeight * 0.16f).coerceIn(
            48f * densityPxPerDp,
            88f * densityPxPerDp
        )
        val maxSpeedPxPerSec = 280f * densityPxPerDp

        val itemTop = draggedVisualTop
        val itemBottom = draggedVisualTop + draggedItemSize

        val firstDraggable = layoutInfo.visibleItemsInfo.firstOrNull { it.key == keys.first() }
        val firstFullyVisibleAtTop = firstDraggable != null && firstDraggable.offset >= viewportStart
        val canScrollUp = fromIndex > 0 && listState.canScrollBackward && !firstFullyVisibleAtTop

        val lastDraggable = layoutInfo.visibleItemsInfo.firstOrNull { it.key == keys.last() }
        val lastFullyVisibleAtBottom =
            lastDraggable != null && (lastDraggable.offset + lastDraggable.size) <= viewportEnd
        val canScrollDown = fromIndex < keys.lastIndex && listState.canScrollForward && !lastFullyVisibleAtBottom

        val topPenetration = (viewportStart + edgeZone - itemTop).coerceAtLeast(0f)
        val bottomPenetration = (itemBottom - (viewportEnd - edgeZone)).coerceAtLeast(0f)

        autoScrollVelocityPxPerSec = when {
            topPenetration > 0f && topPenetration >= bottomPenetration && canScrollUp -> {
                val factor = (topPenetration / edgeZone).coerceIn(0.15f, 1f)
                -maxSpeedPxPerSec * factor
            }
            bottomPenetration > 0f && canScrollDown -> {
                val factor = (bottomPenetration / edgeZone).coerceIn(0.15f, 1f)
                maxSpeedPxPerSec * factor
            }
            else -> 0f
        }
    }

    internal fun clampAutoScrollDelta(rawDelta: Float): Float {
        if (rawDelta == 0f) return 0f
        val activeKey = draggingKey ?: return 0f
        val layoutInfo = listState.layoutInfo
        val currentItem = layoutInfo.visibleItemsInfo.firstOrNull { it.key == activeKey }
            ?: return 0f
        val viewportStart = layoutInfo.viewportStartOffset.toFloat()
        val viewportEnd = layoutInfo.viewportEndOffset.toFloat()
        val minKeepAlivePx = minOf(currentItem.size * 0.25f, 24f * densityPxPerDp)

        return if (rawDelta > 0f) {
            val maxAllowed = (currentItem.offset + currentItem.size - (viewportStart + minKeepAlivePx))
                .coerceAtLeast(0f)
            rawDelta.coerceAtMost(maxAllowed)
        } else {
            val maxAllowedUp = ((viewportEnd - minKeepAlivePx) - currentItem.offset)
                .coerceAtLeast(0f)
            rawDelta.coerceAtLeast(-maxAllowedUp)
        }
    }

    internal fun clearAutoScroll() {
        autoScrollVelocityPxPerSec = 0f
    }

    private fun clearPendingSwap() {
        pendingSwapExpectedKeyIndex = null
        pendingSwapExpectedLazyIndex = null
        pendingSwapRequestedAtMs = 0L
        hasPendingSwap = false
    }

    fun endDrag() {
        val wasDragging = draggingKey != null
        clearPendingSwap()
        draggingKey = null
        draggedVisualTop = 0f
        draggedItemSize = 0
        autoScrollVelocityPxPerSec = 0f
        if (wasDragging) {
            onDragEnd()
        }
    }

    companion object {
        private const val SWAP_LOCK_TIMEOUT_MS = 250L
    }
}

@Composable
fun rememberLazyColumnDragDropState(
    listState: LazyListState,
    keys: List<String>,
    onMove: (fromIndex: Int, toIndex: Int) -> Unit,
    onDragEnd: () -> Unit = {}
): LazyColumnDragDropState {
    val currentKeys by rememberUpdatedState(keys)
    val currentOnMove by rememberUpdatedState(onMove)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current

    val state = remember(listState, density) {
        LazyColumnDragDropState(
            listState = listState,
            getKeys = { currentKeys },
            onMove = { from, to -> currentOnMove(from, to) },
            onDragEnd = { currentOnDragEnd() },
            densityPxPerDp = density.density
        )
    }

    // Apply first-visible-item anchor lock AFTER composition updates the item list,
    // right before LazyColumn measures the reordered provider.
    SideEffect {
        state.applyPendingAnchorIfKeysChanged(keys)
    }

    // Cancel any residual fling when a drag begins
    LaunchedEffect(state.draggingKey) {
        if (state.draggingKey != null) {
            listState.scrollBy(0f)
        }
    }

    // Only run the frame loop while auto-scrolling or settling an in-flight swap
    LaunchedEffect(state.draggingKey, state.needsFrameLoop) {
        if (!state.needsFrameLoop) return@LaunchedEffect

        var lastFrameNanos = withFrameNanos { it }
        while (isActive && state.needsFrameLoop) {
            val frameNanos = withFrameNanos { it }
            val dtSeconds = ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastFrameNanos = frameNanos

            val swappedBeforeScroll = state.evaluateSwapAndAutoScroll()
            if (swappedBeforeScroll) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }

            val velocity = state.autoScrollVelocityPxPerSec
            if (velocity != 0f && dtSeconds > 0f) {
                val safeDelta = state.clampAutoScrollDelta(velocity * dtSeconds)
                if (safeDelta != 0f) {
                    val consumed = listState.scrollBy(safeDelta)
                    if (consumed != 0f) {
                        val swappedAfterScroll = state.evaluateSwapAndAutoScroll()
                        if (swappedAfterScroll) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    } else {
                        state.clearAutoScroll()
                    }
                } else {
                    state.clearAutoScroll()
                }
            }
        }
    }

    return state
}

/**
 * Attaches container-level drag-handle gesture handling to the LazyColumn.
 * Running on the container in [PointerEventPass.Initial] ensures:
 * - Item recycling / graphicsLayer scaling never cancels or distorts the drag.
 * - LazyColumn scroll and ModalBottomSheet swipe-to-dismiss never hijack drag-handle gestures.
 * - `finally` unconditionally ends the drag on release or cancellation so cards never get stuck.
 */
@Composable
fun Modifier.dragDropContainer(state: LazyColumnDragDropState): Modifier {
    val haptics = LocalHapticFeedback.current
    return this
        .onGloballyPositioned { coords ->
            state.onContainerPositioned(coords)
        }
        .pointerInput(state) {
            awaitEachGesture {
                val down = awaitFirstDown(
                    requireUnconsumed = false,
                    pass = PointerEventPass.Initial
                )
                val hitKey = state.findHandleAt(down.position) ?: return@awaitEachGesture
                down.consume()

                var dragStarted = false
                val startPosition = down.position
                var lastPosition = down.position
                val startThreshold = (viewConfiguration.touchSlop * 0.25f).coerceAtMost(8f)

                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        val currentPosition = change.position
                        val deltaY = currentPosition.y - lastPosition.y
                        lastPosition = currentPosition
                        change.consume()

                        if (!dragStarted) {
                            val distance = (currentPosition - startPosition).getDistance()
                            if (distance >= startThreshold) {
                                if (state.startDrag(hitKey)) {
                                    dragStarted = true
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    val initialDeltaY = currentPosition.y - startPosition.y
                                    if (initialDeltaY != 0f) {
                                        val swapped = state.dragBy(initialDeltaY)
                                        if (swapped) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    }
                                } else {
                                    break
                                }
                            }
                        } else if (deltaY != 0f) {
                            val swapped = state.dragBy(deltaY)
                            if (swapped) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    }
                } finally {
                    if (dragStarted) {
                        state.endDrag()
                    }
                }
            }
        }
}

/**
 * Registers a drag handle's live layout bounds with [LazyColumnDragDropState].
 */
@Composable
fun Modifier.dragDropHandle(
    state: LazyColumnDragDropState,
    itemKey: String,
    enabled: Boolean = true
): Modifier {
    DisposableEffect(state, itemKey, enabled) {
        if (!enabled) {
            state.unregisterHandle(itemKey)
        }
        onDispose {
            state.unregisterHandle(itemKey)
        }
    }
    return if (enabled) {
        this.onGloballyPositioned { coords ->
            state.registerHandle(itemKey, coords)
        }
    } else {
        this
    }
}
