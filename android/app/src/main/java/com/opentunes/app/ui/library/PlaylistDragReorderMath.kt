package com.opentunes.app.ui.library

data class DragItemBounds(
    val trackIndex: Int,
    val offset: Int,
    val size: Int
) {
    val center: Float get() = offset + size * 0.5f
}

data class DragSwapResult(
    val targetTrackIndex: Int,
    val translationAdjustment: Float
)

object PlaylistDragReorderMath {
    /**
     * Evaluates adjacent swap candidates when the dragged row's visual center crosses
     * a neighbor's midpoint + hysteresis deadband in the direction of movement.
     */
    fun findSwapTarget(
        currentTrackIndex: Int,
        dragDeltaY: Float,
        pointerDeltaY: Float,
        totalTrackCount: Int,
        visibleItems: List<DragItemBounds>,
        hysteresisPx: Float = 4f
    ): DragSwapResult? {
        if (currentTrackIndex !in 0 until totalTrackCount) return null
        val current = visibleItems.firstOrNull { it.trackIndex == currentTrackIndex } ?: return null
        val visualCenter = current.offset + dragDeltaY + current.size * 0.5f

        if (pointerDeltaY >= 0f && currentTrackIndex < totalTrackCount - 1) {
            val next = visibleItems.firstOrNull { it.trackIndex == currentTrackIndex + 1 }
            if (next != null && visualCenter > next.center + hysteresisPx) {
                val nextSlotOffset = next.offset + next.size - current.size
                return DragSwapResult(
                    targetTrackIndex = next.trackIndex,
                    translationAdjustment = (current.offset - nextSlotOffset).toFloat()
                )
            }
        }

        if (pointerDeltaY <= 0f && currentTrackIndex > 0) {
            val prev = visibleItems.firstOrNull { it.trackIndex == currentTrackIndex - 1 }
            if (prev != null && visualCenter < prev.center - hysteresisPx) {
                return DragSwapResult(
                    targetTrackIndex = prev.trackIndex,
                    translationAdjustment = (current.offset - prev.offset).toFloat()
                )
            }
        }

        return null
    }

    fun computeEdgeScrollDelta(
        visualTop: Float,
        itemSize: Int,
        viewportStart: Float,
        viewportEnd: Float,
        edgeThreshold: Float = 140f,
        maxStep: Float = 22f
    ): Float {
        if (edgeThreshold <= 0f || itemSize <= 0) return 0f
        val visualEnd = visualTop + itemSize
        return when {
            visualTop < viewportStart + edgeThreshold -> {
                -((viewportStart + edgeThreshold - visualTop) / edgeThreshold).coerceIn(0.15f, 1.0f) * maxStep
            }
            visualEnd > viewportEnd - edgeThreshold -> {
                ((visualEnd - (viewportEnd - edgeThreshold)) / edgeThreshold).coerceIn(0.15f, 1.0f) * maxStep
            }
            else -> 0f
        }
    }
}
