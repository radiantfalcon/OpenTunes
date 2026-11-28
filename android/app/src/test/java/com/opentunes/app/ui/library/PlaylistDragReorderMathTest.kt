package com.opentunes.app.ui.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistDragReorderMathTest {

    @Test
    fun `swaps downward once neighbor midpoint plus hysteresis is crossed and resists small tremor back`() {
        val visible = listOf(
            DragItemBounds(trackIndex = 0, offset = 0, size = 100),
            DragItemBounds(trackIndex = 1, offset = 100, size = 100),
            DragItemBounds(trackIndex = 2, offset = 200, size = 100)
        )

        // Not past center (150) + hysteresis (4) yet
        val beforeThreshold = PlaylistDragReorderMath.findSwapTarget(
            currentTrackIndex = 0,
            dragDeltaY = 100f,
            pointerDeltaY = 5f,
            totalTrackCount = 3,
            visibleItems = visible
        )
        assertNull(beforeThreshold)

        // Visual top 106 -> center 156 > 154 -> swap 0 -> 1
        val swap = PlaylistDragReorderMath.findSwapTarget(
            currentTrackIndex = 0,
            dragDeltaY = 106f,
            pointerDeltaY = 5f,
            totalTrackCount = 3,
            visibleItems = visible
        )
        assertNotNull(swap)
        assertEquals(1, swap!!.targetTrackIndex)
        assertEquals(-100f, swap.translationAdjustment, 0.01f)

        // Immediately after swap (before sibling finished animating or small -2px finger tremor),
        // should NOT oscillate back to index 0
        val newDragDelta = 106f + swap.translationAdjustment - 2f
        val afterSwapSmallTremor = PlaylistDragReorderMath.findSwapTarget(
            currentTrackIndex = 1,
            dragDeltaY = newDragDelta,
            pointerDeltaY = -2f,
            totalTrackCount = 3,
            visibleItems = visible
        )
        assertNull(afterSwapSmallTremor)
    }

    @Test
    fun `unequal row heights preserve lifted center without jump`() {
        val preSwapVisible = listOf(
            DragItemBounds(trackIndex = 0, offset = 0, size = 68),
            DragItemBounds(trackIndex = 1, offset = 68, size = 120)
        )
        // center = 68 + 60 = 128; dragged item center = 0 + dragDelta + 34 = 133 -> dragDelta = 99
        val swap = PlaylistDragReorderMath.findSwapTarget(
            currentTrackIndex = 0,
            dragDeltaY = 99f,
            pointerDeltaY = 4f,
            totalTrackCount = 2,
            visibleItems = preSwapVisible
        )
        assertNotNull(swap)
        assertEquals(1, swap!!.targetTrackIndex)
        // Row 1 moves to 0..120 so row 0 lands at 120..188 -> adjustment is 0 - 120 = -120
        assertEquals(-120f, swap.translationAdjustment, 0.01f)

        // Verify post-swap center in new slot (120) matches pre-swap visual center (133)
        val newVisualCenter = 120f + (99f + swap.translationAdjustment) + 34f
        assertEquals(133f, newVisualCenter, 0.01f)
    }

    @Test
    fun `swaps upward only when dragging upward past previous neighbor center`() {
        val visible = listOf(
            DragItemBounds(trackIndex = 0, offset = 0, size = 100),
            DragItemBounds(trackIndex = 1, offset = 100, size = 100)
        )

        // Pointer still moving downward does not swap with previous row
        val downwardIgnore = PlaylistDragReorderMath.findSwapTarget(
            currentTrackIndex = 1,
            dragDeltaY = -120f,
            pointerDeltaY = 2f,
            totalTrackCount = 2,
            visibleItems = visible
        )
        assertNull(downwardIgnore)

        // Dragging upward past 50 - 4 = 46 -> center 40 (dragDeltaY = -110 -> top = -10, center = 40)
        val upwardSwap = PlaylistDragReorderMath.findSwapTarget(
            currentTrackIndex = 1,
            dragDeltaY = -110f,
            pointerDeltaY = -6f,
            totalTrackCount = 2,
            visibleItems = visible
        )
        assertNotNull(upwardSwap)
        assertEquals(0, upwardSwap!!.targetTrackIndex)
        assertEquals(100f, upwardSwap.translationAdjustment, 0.01f)
    }

    @Test
    fun `computeEdgeScrollDelta triggers near viewport bounds and stays zero inside safe band`() {
        assertTrue(
            PlaylistDragReorderMath.computeEdgeScrollDelta(
                visualTop = 40f,
                itemSize = 100,
                viewportStart = 0f,
                viewportEnd = 1000f
            ) < 0f
        )
        assertTrue(
            PlaylistDragReorderMath.computeEdgeScrollDelta(
                visualTop = 880f,
                itemSize = 100,
                viewportStart = 0f,
                viewportEnd = 1000f
            ) > 0f
        )
        assertEquals(
            0f,
            PlaylistDragReorderMath.computeEdgeScrollDelta(
                visualTop = 400f,
                itemSize = 100,
                viewportStart = 0f,
                viewportEnd = 1000f
            ),
            0.001f
        )
    }
}
