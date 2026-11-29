package com.opentunes.app.ui.library

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import com.opentunes.app.ui.theme.LocalReducedMotion
import com.opentunes.app.ui.theme.OpenTunesMotion
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay

class PlaylistDragReorderState(
    val lazyListState: LazyListState,
    private val itemOffsetInLazyList: Int = 1,
    private val onMove: (fromTrackIndex: Int, toTrackIndex: Int) -> Unit
) {
    var draggingTrackIndex by mutableStateOf<Int?>(null)
        internal set

    var draggingTrackKey by mutableStateOf<Any?>(null)
        internal set

    var dragDeltaY by mutableFloatStateOf(0f)
        internal set

    private var activeTotalTrackCount by mutableIntStateOf(0)
    internal val scrollChannel = Channel<Float>(Channel.CONFLATED)

    fun startDrag(trackIndex: Int, trackKey: Any, totalTrackCount: Int) {
        val listIndex = trackIndex + itemOffsetInLazyList
        val visible = lazyListState.layoutInfo.visibleItemsInfo
        if (visible.none { it.index == listIndex }) return
        draggingTrackIndex = trackIndex
        draggingTrackKey = trackKey
        activeTotalTrackCount = totalTrackCount
        dragDeltaY = 0f
    }

    fun onDrag(deltaY: Float, totalTrackCount: Int) {
        activeTotalTrackCount = totalTrackCount
        if (draggingTrackIndex == null) return
        dragDeltaY += deltaY
        evaluateSwapAndAutoScroll(pointerDeltaY = deltaY)
    }

    internal fun onListScrolled(consumedDelta: Float) {
        if (draggingTrackIndex == null || consumedDelta == 0f) return
        dragDeltaY += consumedDelta
        evaluateSwapAndAutoScroll(pointerDeltaY = consumedDelta)
    }

    private fun evaluateSwapAndAutoScroll(pointerDeltaY: Float) {
        val currentTrackIdx = draggingTrackIndex ?: return
        val layoutInfo = lazyListState.layoutInfo
        val visibleBounds = layoutInfo.visibleItemsInfo.mapNotNull { info ->
            val trackIdx = info.index - itemOffsetInLazyList
            if (trackIdx in 0 until activeTotalTrackCount) {
                DragItemBounds(trackIndex = trackIdx, offset = info.offset, size = info.size)
            } else {
                null
            }
        }

        val currentItemBounds = visibleBounds.firstOrNull { it.trackIndex == currentTrackIdx } ?: return
        val swap = PlaylistDragReorderMath.findSwapTarget(
            currentTrackIndex = currentTrackIdx,
            dragDeltaY = dragDeltaY,
            pointerDeltaY = pointerDeltaY,
            totalTrackCount = activeTotalTrackCount,
            visibleItems = visibleBounds
        )

        if (swap != null) {
            dragDeltaY += swap.translationAdjustment
            draggingTrackIndex = swap.targetTrackIndex
            onMove(currentTrackIdx, swap.targetTrackIndex)
        }

        val visualTop = currentItemBounds.offset + dragDeltaY
        val overscroll = PlaylistDragReorderMath.computeEdgeScrollDelta(
            visualTop = visualTop,
            itemSize = currentItemBounds.size,
            viewportStart = layoutInfo.viewportStartOffset.toFloat(),
            viewportEnd = layoutInfo.viewportEndOffset.toFloat()
        )
        scrollChannel.trySend(overscroll)
    }

    fun stopDrag() {
        draggingTrackIndex = null
        draggingTrackKey = null
        dragDeltaY = 0f
        activeTotalTrackCount = 0
        scrollChannel.trySend(0f)
    }
}

@Composable
fun rememberPlaylistDragReorderState(
    lazyListState: LazyListState,
    itemOffsetInLazyList: Int = 1,
    onMove: (fromTrackIndex: Int, toTrackIndex: Int) -> Unit
): PlaylistDragReorderState {
    val currentOnMove by rememberUpdatedState(onMove)
    val state = remember(lazyListState, itemOffsetInLazyList) {
        PlaylistDragReorderState(
            lazyListState = lazyListState,
            itemOffsetInLazyList = itemOffsetInLazyList,
            onMove = { from, to -> currentOnMove(from, to) }
        )
    }

    LaunchedEffect(state) {
        var activeDelta = 0f
        while (true) {
            val pending = state.scrollChannel.tryReceive().getOrNull()
            if (pending != null) {
                activeDelta = pending
            }
            if (activeDelta != 0f && state.draggingTrackIndex != null) {
                val consumed = state.lazyListState.scrollBy(activeDelta)
                if (consumed != 0f) {
                    state.onListScrolled(consumed)
                    delay(16L)
                } else {
                    activeDelta = state.scrollChannel.receive()
                }
            } else {
                activeDelta = state.scrollChannel.receive()
            }
        }
    }

    return state
}

fun Modifier.dragReorderItemVisuals(
    isDragging: Boolean,
    dragDeltaY: Float
): Modifier = composed {
    val reducedMotion = LocalReducedMotion.current
    val liftScale by animateFloatAsState(
        targetValue = if (isDragging && !reducedMotion) 1.03f else 1.0f,
        animationSpec = OpenTunesMotion.DragLiftSpring,
        label = "DragLiftScale"
    )
    this
        .zIndex(if (isDragging) 2f else 0f)
        .graphicsLayer {
            translationY = if (isDragging) dragDeltaY else 0f
            scaleX = liftScale
            scaleY = liftScale
            shadowElevation = if (isDragging) 24f else 0f
        }
}

fun Modifier.dragHandlePointerInput(
    trackKey: Any,
    trackIndex: Int,
    totalCount: Int,
    dragState: PlaylistDragReorderState,
    enabled: Boolean
): Modifier {
    if (!enabled) return this
    return composed {
        val currentTrackIndex by rememberUpdatedState(trackIndex)
        val currentTotalCount by rememberUpdatedState(totalCount)
        val currentDragState by rememberUpdatedState(dragState)

        pointerInput(trackKey) {
            detectDragGestures(
                onDragStart = {
                    currentDragState.startDrag(currentTrackIndex, trackKey, currentTotalCount)
                },
                onDrag = { change, dragAmount ->
                    change.consume()
                    currentDragState.onDrag(dragAmount.y, currentTotalCount)
                },
                onDragEnd = { currentDragState.stopDrag() },
                onDragCancel = { currentDragState.stopDrag() }
            )
        }
    }
}
