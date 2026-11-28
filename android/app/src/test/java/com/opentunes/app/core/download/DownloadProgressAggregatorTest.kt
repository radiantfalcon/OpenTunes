package com.opentunes.app.core.download

import com.opentunes.app.core.models.TrackStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadProgressAggregatorTest {

    @Test
    fun `empty or all-cancelled tasks return hidden summary`() {
        val empty = DownloadProgressAggregator.summarize(emptyList())
        assertFalse(empty.isVisible)
        assertFalse(empty.isActive)
        assertEquals(0, empty.totalCount)

        val cancelledOnly = DownloadProgressAggregator.summarize(
            listOf(DownloadTaskSnapshot("1", "Song A", TrackStatus.CANCELLED, 40f, "1.2 MB/s"))
        )
        assertFalse(cancelledOnly.isVisible)
        assertEquals(0, cancelledOnly.totalCount)
    }

    @Test
    fun `multi-song batch computes completed count, overall progress, active title and summed speed`() {
        val tasks = listOf(
            DownloadTaskSnapshot("1", "Track 1", TrackStatus.COMPLETED, 100f, ""),
            DownloadTaskSnapshot("2", "Track 2", TrackStatus.SKIPPED, 100f, ""),
            DownloadTaskSnapshot("3", "Track 3", TrackStatus.DOWNLOADING, 50f, "2.4 MB/s"),
            DownloadTaskSnapshot("4", "Track 4", TrackStatus.DOWNLOADING, 25f, "1.6 MB/s"),
            DownloadTaskSnapshot("5", "Track 5", TrackStatus.QUEUED, 0f, ""),
            DownloadTaskSnapshot("6", "Track 6", TrackStatus.CANCELLED, 0f, "")
        )

        val summary = DownloadProgressAggregator.summarize(tasks)

        assertTrue(summary.isVisible)
        assertTrue(summary.isActive)
        assertEquals(2, summary.completedCount)
        assertEquals(5, summary.totalCount)
        assertEquals("Track 3", summary.activeTrackTitle)
        assertEquals("4.0 MB/s", summary.formattedSpeed)
        // Track 1 (1.0) + Track 2 (1.0) + Track 3 (0.45) + Track 4 (0.225) + Track 5 (0.0) = 2.675 / 5 = 0.535
        assertEquals(0.535f, summary.overallProgress, 0.01f)
    }

    @Test
    fun `kb speed converts cleanly and converting task shows preparing fallback speed`() {
        val tasks = listOf(
            DownloadTaskSnapshot("1", "Flac Track", TrackStatus.DOWNLOADING, 80f, "512 KB/s"),
            DownloadTaskSnapshot("2", "Converting Track", TrackStatus.CONVERTING, 100f, "")
        )
        val summary = DownloadProgressAggregator.summarize(tasks)
        assertEquals("0.5 MB/s", summary.formattedSpeed)

        val convertingOnly = DownloadProgressAggregator.summarize(
            listOf(DownloadTaskSnapshot("2", "Converting Track", TrackStatus.CONVERTING, 100f, ""))
        )
        assertEquals("Converting Track", convertingOnly.activeTrackTitle)
        assertEquals("0.0 MB/s", convertingOnly.formattedSpeed)
        assertTrue(convertingOnly.isActive)
    }

    @Test
    fun `completed batch marks inactive while remaining visible with full progress`() {
        val tasks = listOf(
            DownloadTaskSnapshot("1", "Song A", TrackStatus.COMPLETED, 100f, ""),
            DownloadTaskSnapshot("2", "Song B", TrackStatus.COMPLETED, 100f, "")
        )
        val summary = DownloadProgressAggregator.summarize(tasks)
        assertTrue(summary.isVisible)
        assertFalse(summary.isActive)
        assertEquals(2, summary.completedCount)
        assertEquals(2, summary.totalCount)
        assertEquals(1.0f, summary.overallProgress, 0.001f)
        assertEquals("Song B", summary.activeTrackTitle)
        assertEquals("0.0 MB/s", summary.formattedSpeed)
    }

    @Test
    fun `paused and failed tasks compute honest completion without freezing active count`() {
        val tasks = listOf(
            DownloadTaskSnapshot("1", "Failed Song", TrackStatus.FAILED, 10f, ""),
            DownloadTaskSnapshot("2", "Paused Song", TrackStatus.PAUSED, 40f, ""),
            DownloadTaskSnapshot("3", "Done Song", TrackStatus.COMPLETED, 100f, "")
        )
        val summary = DownloadProgressAggregator.summarize(tasks)
        assertTrue(summary.isVisible)
        assertFalse(summary.isActive)
        assertEquals(1, summary.completedCount)
        assertEquals(3, summary.totalCount)
        assertEquals("Paused Song", summary.activeTrackTitle)
        assertEquals("0.0 MB/s", summary.formattedSpeed)
    }
}
