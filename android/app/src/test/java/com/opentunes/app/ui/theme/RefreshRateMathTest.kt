package com.opentunes.app.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RefreshRateMathTest {

    @Test
    fun `selectOptimalMode selects highest refresh rate matching current physical dimensions`() {
        val current = DisplayModeCandidate(modeId = 2, physicalWidth = 1272, physicalHeight = 2800, refreshRateHz = 60.0f)
        val modes = listOf(
            DisplayModeCandidate(modeId = 1, physicalWidth = 1272, physicalHeight = 2800, refreshRateHz = 120.0f),
            current,
            DisplayModeCandidate(modeId = 3, physicalWidth = 1272, physicalHeight = 2800, refreshRateHz = 90.0f),
            DisplayModeCandidate(modeId = 4, physicalWidth = 1272, physicalHeight = 2800, refreshRateHz = 144.00002f),
            DisplayModeCandidate(modeId = 5, physicalWidth = 1080, physicalHeight = 2400, refreshRateHz = 165.0f)
        )

        val optimal = RefreshRateMath.selectOptimalMode(current, modes)
        assertEquals(4, optimal?.modeId)
        assertEquals(144.00002f, optimal?.refreshRateHz ?: 0f, 0.01f)
    }

    @Test
    fun `selectOptimalMode returns null when already on max matching refresh rate`() {
        val current = DisplayModeCandidate(modeId = 4, physicalWidth = 1272, physicalHeight = 2800, refreshRateHz = 144.0f)
        val modes = listOf(
            DisplayModeCandidate(modeId = 2, physicalWidth = 1272, physicalHeight = 2800, refreshRateHz = 60.0f),
            current
        )
        assertNull(RefreshRateMath.selectOptimalMode(current, modes))
    }

    @Test
    fun `clampFrameDeltaSeconds adapts to 60-144Hz and clamps cold-start stalls safely`() {
        val delta144 = RefreshRateMath.clampFrameDeltaSeconds(elapsedNanos = 6_944_444L, activeRefreshHz = 144f)
        assertEquals(0.006944f, delta144, 0.0005f)

        val delta120 = RefreshRateMath.clampFrameDeltaSeconds(elapsedNanos = 8_333_333L, activeRefreshHz = 120f)
        assertEquals(0.008333f, delta120, 0.0005f)

        // Massive 500ms GC/startup stall must clamp so animations never teleport
        val stalled = RefreshRateMath.clampFrameDeltaSeconds(elapsedNanos = 500_000_000L, activeRefreshHz = 120f)
        assertEquals(true, stalled <= 0.042f && stalled >= 0.01f)
    }

    @Test
    fun `interpolatePlaybackPositionMs tracks elapsed nanos smoothly while playing and freezes when paused`() {
        val anchorNanos = 1_000_000_000L
        val playingPos = RefreshRateMath.interpolatePlaybackPositionMs(
            anchorPositionMs = 10_000L,
            anchorElapsedNanos = anchorNanos,
            nowElapsedNanos = anchorNanos + 125_000_000L,
            isPlaying = true,
            playbackSpeed = 1.0f,
            durationMs = 200_000L
        )
        assertEquals(10_125L, playingPos)

        val clampedAtEnd = RefreshRateMath.interpolatePlaybackPositionMs(
            anchorPositionMs = 199_900L,
            anchorElapsedNanos = anchorNanos,
            nowElapsedNanos = anchorNanos + 500_000_000L,
            isPlaying = true,
            playbackSpeed = 1.0f,
            durationMs = 200_000L
        )
        assertEquals(200_000L, clampedAtEnd)

        val pausedPos = RefreshRateMath.interpolatePlaybackPositionMs(
            anchorPositionMs = 42_500L,
            anchorElapsedNanos = anchorNanos,
            nowElapsedNanos = anchorNanos + 500_000_000L,
            isPlaying = false,
            playbackSpeed = 1.0f,
            durationMs = 200_000L
        )
        assertEquals(42_500L, pausedPos)
    }
}
