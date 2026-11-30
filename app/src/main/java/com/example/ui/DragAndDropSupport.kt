package com.example.ui

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.isActive

/**
 * Lightweight, smooth drag-and-drop state controller for LazyColumn lists with fixed headers.
 * Keeps the dragged item pinned under the user's finger across swaps with zero coordinate jump
 * and gently auto-scrolls when dragging near the top or bottom viewport edges.
 */
class LazyColumnDragDropState(
    val listState: LazyListState,
    private val getKeys: () -> List<String>,
    private val onMove: (fromIndex: Int, toIndex: Int) -> Unit,
    private val onDragEnd: () -> Unit
) {
    var draggingKey by mutableStateOf<String?>(null)
        private set

    var draggingOffsetY by mutableFloatStateOf(0f)
        private set

    internal var autoScrollSpeed by mutableFloatStateOf(0f)
        private set

    fun startDrag(itemKey: String) {
        draggingKey = itemKey
        draggingOffsetY = 0f
        autoScrollSpeed = 0f
    }

    /**
     * Applies a vertical drag delta. Returns true if an item swap occurred (so caller can fire haptics).
     */
    fun dragBy(deltaY: Float): Boolean {
        val activeKey = draggingKey ?: return false
        draggingOffsetY += deltaY

        val layoutInfo = listState.layoutInfo
        val currentItem = layoutInfo.visibleItemsInfo.firstOrNull { it.key == activeKey }
            ?: return false

        // Compute gentle edge auto-scroll speed
        val itemTop = currentItem.offset + draggingOffsetY
        val itemBottom = itemTop + currentItem.size
        val viewportStart = layoutInfo.viewportStartOffset.toFloat()
        val viewportEnd = layoutInfo.viewportEndOffset.toFloat()
        val edgeZone = 110f

        autoScrollSpeed = when {
            itemTop < viewportStart + edgeZone -> {
                val factor = ((viewportStart + edgeZone - itemTop) / edgeZone).coerceIn(0f, 1f)
                -14f * factor
            }
            itemBottom > viewportEnd - edgeZone -> {
                val factor = ((itemBottom - (viewportEnd - edgeZone)) / edgeZone).coerceIn(0f, 1f)
                14f * factor
            }
            else -> 0f
        }

        val keys = getKeys()
        val fromIndex = keys.indexOf(activeKey)
        if (fromIndex < 0) return false

        val draggedCenterY = currentItem.offset + draggingOffsetY + currentItem.size / 2f

        // Check swap upward
        if (fromIndex > 0) {
            val prevKey = keys[fromIndex - 1]
            val prevItem = layoutInfo.visibleItemsInfo.firstOrNull { it.key == prevKey }
            if (prevItem != null && draggedCenterY < prevItem.offset + prevItem.size * 0.55f) {
                val offsetDelta = (prevItem.offset - currentItem.offset).toFloat()
                onMove(fromIndex, fromIndex - 1)
                draggingOffsetY -= offsetDelta
                return true
            }
        }

        // Check swap downward
        if (fromIndex < keys.lastIndex) {
            val nextKey = keys[fromIndex + 1]
            val nextItem = layoutInfo.visibleItemsInfo.firstOrNull { it.key == nextKey }
            if (nextItem != null && draggedCenterY > nextItem.offset + nextItem.size * 0.45f) {
                val offsetDelta = (nextItem.offset - currentItem.offset).toFloat()
                onMove(fromIndex, fromIndex + 1)
                draggingOffsetY -= offsetDelta
                return true
            }
        }

        return false
    }

    fun endDrag() {
        val wasDragging = draggingKey != null
        draggingKey = null
        draggingOffsetY = 0f
        autoScrollSpeed = 0f
        if (wasDragging) {
            onDragEnd()
        }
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

    val state = remember(listState) {
        LazyColumnDragDropState(
            listState = listState,
            getKeys = { currentKeys },
            onMove = { from, to -> currentOnMove(from, to) },
            onDragEnd = { currentOnDragEnd() }
        )
    }

    LaunchedEffect(state.draggingKey) {
        while (isActive && state.draggingKey != null) {
            withFrameNanos { }
            val speed = state.autoScrollSpeed
            if (speed != 0f) {
                val consumed = listState.scrollBy(speed)
                if (consumed != 0f) {
                    state.dragBy(consumed)
                }
            }
        }
    }

    return state
}
