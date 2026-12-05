package com.opentunes.app.core.download

import com.opentunes.app.core.models.DownloadOptions
import com.opentunes.app.core.models.DownloadTask
import com.opentunes.app.core.models.TrackMetadata
import com.opentunes.app.core.models.TrackStatus
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class DownloadSkipSyncTest {

    @Test
    fun `registerSkippedExistingFile updates task state and notifies library repository`() {
        val tempFile = File.createTempFile("opentunes_skip_test_", ".mp3")
        try {
            tempFile.writeBytes(ByteArray(60_000) { 1 })
            val track = TrackMetadata(
                title = "Blinding Lights",
                artists = listOf("The Weeknd"),
                sourceId = "fHI8X4OXluQ",
                youtubeId = "fHI8X4OXluQ"
            )
            val task = DownloadTask(
                id = "task-skip-1",
                track = track,
                options = DownloadOptions(overwrite = false),
                playlistTitle = "Favorites"
            )

            val notified = mutableListOf<Pair<File, TrackMetadata?>>()
            DownloadManager.registerSkippedExistingFile(
                destFile = tempFile,
                task = task,
                notifyLibrary = { f, t -> notified.add(f to t) }
            )

            assertEquals(TrackStatus.SKIPPED, task.status.value)
            assertEquals(100f, task.progressPercent.value)
            assertEquals(tempFile.absolutePath, task.outputPath.value)
            assertEquals(1, notified.size)
            assertEquals(tempFile.absolutePath, notified.first().first.absolutePath)
            assertEquals(track, notified.first().second)
        } finally {
            tempFile.delete()
        }
    }
}
