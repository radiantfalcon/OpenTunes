package com.opentunes.app.core.download

import com.opentunes.app.core.models.TrackStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadNotificationCoordinatorTest {

    @Test
    fun `throttles rapid progress ticks below 650ms while keeping active song pinned`() {
        val coordinator = DownloadNotificationCoordinator(minUpdateIntervalMs = 650L)

        val batch1 = listOf(
            DownloadTaskSnapshot("t1", "Song Alpha", TrackStatus.DOWNLOADING, 20f, "2.5 MB/s"),
            DownloadTaskSnapshot("t2", "Song Beta", TrackStatus.DOWNLOADING, 45f, "3.1 MB/s")
        )
        val first = coordinator.evaluate(batch1, nowMs = 1_000L)
        assertNotNull(first)
        assertEquals("t2", first?.activeTaskId)
        assertEquals("Song Beta", first?.summary?.activeTrackTitle)

        // Worker 1 speeds ahead cleanly 200ms later: MUST throttle AND keep Song Beta pinned
        val batch2 = listOf(
            DownloadTaskSnapshot("t1", "Song Alpha", TrackStatus.DOWNLOADING, 80f, "4.0 MB/s"),
            DownloadTaskSnapshot("t2", "Song Beta", TrackStatus.DOWNLOADING, 48f, "3.0 MB/s")
        )
        val suppressed = coordinator.evaluate(batch2, nowMs = 1_200L)
        assertNull(suppressed)

        // Past throttle interval (700ms later): emits updated progress, still pinned on Song Beta
        val batch3 = listOf(
            DownloadTaskSnapshot("t1", "Song Alpha", TrackStatus.DOWNLOADING, 88f, "4.2 MB/s"),
            DownloadTaskSnapshot("t2", "Song Beta", TrackStatus.DOWNLOADING, 56f, "2.8 MB/s")
        )
        val next = coordinator.evaluate(batch3, nowMs = 1_750L)
        assertNotNull(next)
        assertEquals("Song Beta", next?.summary?.activeTrackTitle)
        assertEquals("t2", next?.activeTaskId)
    }

    @Test
    fun `emits immediately on song completion handoff or pause transition even within throttle window`() {
        val coordinator = DownloadNotificationCoordinator(minUpdateIntervalMs = 650L)

        val initial = listOf(
            DownloadTaskSnapshot("t1", "Song Alpha", TrackStatus.DOWNLOADING, 75f, "3.0 MB/s"),
            DownloadTaskSnapshot("t2", "Song Beta", TrackStatus.DOWNLOADING, 20f, "1.5 MB/s")
        )
        val first = coordinator.evaluate(initial, nowMs = 5_000L)
        assertEquals("Song Alpha", first?.summary?.activeTrackTitle)

        // Song Alpha completes 100ms later -> must emit immediately & switch cleanly to Song Beta
        val handedOff = listOf(
            DownloadTaskSnapshot("t1", "Song Alpha", TrackStatus.COMPLETED, 100f, ""),
            DownloadTaskSnapshot("t2", "Song Beta", TrackStatus.DOWNLOADING, 35f, "2.1 MB/s")
        )
        val immediateHandoff = coordinator.evaluate(handedOff, nowMs = 5_100L)
        assertNotNull(immediateHandoff)
        assertEquals("Song Beta", immediateHandoff?.summary?.activeTrackTitle)
        assertEquals(1, immediateHandoff?.summary?.completedCount)

        // User hits Pause 50ms later -> must emit immediately with Downloads Paused header
        val paused = listOf(
            DownloadTaskSnapshot("t1", "Song Alpha", TrackStatus.COMPLETED, 100f, ""),
            DownloadTaskSnapshot("t2", "Song Beta", TrackStatus.PAUSED, 35f, "")
        )
        val immediatePause = coordinator.evaluate(paused, nowMs = 5_150L)
        assertNotNull(immediatePause)
        assertTrue(immediatePause?.summary?.isPaused == true)
        assertFalse(immediatePause?.summary?.isActive == true)
    }
}
