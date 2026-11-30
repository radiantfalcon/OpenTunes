package com.opentunes.app.core.library

import com.opentunes.app.core.models.DownloadOptions
import com.opentunes.app.core.models.DownloadTask
import com.opentunes.app.core.models.TrackMetadata
import com.opentunes.app.core.models.TrackStatus
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistTrackMenuLogicTest {

    private fun liveTrack(
        title: String = "Blinding Lights",
        artist: String = "The Weeknd",
        vid: String = "fHI8X4OXluQ"
    ) = TrackMetadata(
        title = title,
        artists = listOf(artist),
        sourceUrl = "https://www.youtube.com/watch?v=$vid",
        sourceId = vid,
        sourceProvider = "youtube",
        youtubeId = vid,
        youtubeUrl = "https://www.youtube.com/watch?v=$vid"
    )

    private fun localTrack(
        title: String = "Blinding Lights",
        artist: String = "The Weeknd",
        path: String = "/storage/emulated/0/Music/OpenTunes/Blinding Lights.mp3",
        youtubeId: String? = null
    ) = TrackMetadata(
        title = title,
        artists = listOf(artist),
        sourceUrl = path,
        sourceId = path,
        sourceProvider = "local",
        youtubeId = youtubeId
    )

    private fun downloadTask(
        track: TrackMetadata,
        status: TrackStatus,
        playlistTitle: String = "Workout"
    ) = DownloadTask(
        id = "task-${track.title}-${status.name}",
        track = track,
        options = DownloadOptions(),
        playlistTitle = playlistTitle,
        status = MutableStateFlow(status)
    )

    @Test
    fun `non-downloaded track inside playlist resolves full menu with Download and Delete`() {
        val items = PlaylistTrackMenuLogic.resolveMenuItems(
            PlaylistTrackMenuInput(
                inPlaylistContext = true,
                isDownloaded = false,
                isDownloadActive = false
            )
        )

        assertEquals(
            listOf(
                PlaylistSongMenuAction.PLAY_NEXT,
                PlaylistSongMenuAction.ADD_TO_QUEUE,
                PlaylistSongMenuAction.DOWNLOAD,
                PlaylistSongMenuAction.REMOVE_FROM_PLAYLIST,
                PlaylistSongMenuAction.DELETE
            ),
            items.map { it.action }
        )

        val downloadItem = items.first { it.action == PlaylistSongMenuAction.DOWNLOAD }
        assertTrue(downloadItem.enabled)
        assertFalse(downloadItem.isInProgress)
    }

    @Test
    fun `non-downloaded track inside playlist while download in progress disables Download cleanly`() {
        val items = PlaylistTrackMenuLogic.resolveMenuItems(
            PlaylistTrackMenuInput(
                inPlaylistContext = true,
                isDownloaded = false,
                isDownloadActive = true
            )
        )

        assertEquals(
            listOf(
                PlaylistSongMenuAction.PLAY_NEXT,
                PlaylistSongMenuAction.ADD_TO_QUEUE,
                PlaylistSongMenuAction.DOWNLOAD,
                PlaylistSongMenuAction.REMOVE_FROM_PLAYLIST,
                PlaylistSongMenuAction.DELETE
            ),
            items.map { it.action }
        )

        val downloadItem = items.first { it.action == PlaylistSongMenuAction.DOWNLOAD }
        assertFalse(downloadItem.enabled)
        assertTrue(downloadItem.isInProgress)
        assertTrue(items.first { it.action == PlaylistSongMenuAction.REMOVE_FROM_PLAYLIST }.enabled)
        assertTrue(items.first { it.action == PlaylistSongMenuAction.DELETE }.enabled)
    }

    @Test
    fun `non-downloaded track inside playlist still allows Delete when allowDeleteOutsidePlaylist is false`() {
        val actions = PlaylistTrackMenuLogic.resolveMenuActions(
            PlaylistTrackMenuInput(
                inPlaylistContext = true,
                isDownloaded = false,
                isDownloadActive = false,
                allowDeleteOutsidePlaylist = false
            )
        )

        assertTrue(PlaylistSongMenuAction.DELETE in actions)
        assertTrue(PlaylistSongMenuAction.DOWNLOAD in actions)
        assertTrue(PlaylistSongMenuAction.REMOVE_FROM_PLAYLIST in actions)
    }

    @Test
    fun `downloaded track inside playlist hides Download and keeps Remove and Delete`() {
        val actions = PlaylistTrackMenuLogic.resolveMenuActions(
            PlaylistTrackMenuInput(
                inPlaylistContext = true,
                isDownloaded = true,
                isDownloadActive = false
            )
        )

        assertEquals(
            listOf(
                PlaylistSongMenuAction.PLAY_NEXT,
                PlaylistSongMenuAction.ADD_TO_QUEUE,
                PlaylistSongMenuAction.REMOVE_FROM_PLAYLIST,
                PlaylistSongMenuAction.DELETE
            ),
            actions
        )
        assertFalse(PlaylistSongMenuAction.DOWNLOAD in actions)
    }

    @Test
    fun `outside playlist context hides Remove from playlist and gates Delete on downloaded flag`() {
        val localAllowed = PlaylistTrackMenuLogic.resolveMenuActions(
            PlaylistTrackMenuInput(
                inPlaylistContext = false,
                isDownloaded = true,
                isDownloadActive = false,
                allowDeleteOutsidePlaylist = true
            )
        )
        assertEquals(
            listOf(
                PlaylistSongMenuAction.PLAY_NEXT,
                PlaylistSongMenuAction.ADD_TO_QUEUE,
                PlaylistSongMenuAction.DELETE
            ),
            localAllowed
        )

        val localFeedDisallowed = PlaylistTrackMenuLogic.resolveMenuActions(
            PlaylistTrackMenuInput(
                inPlaylistContext = false,
                isDownloaded = true,
                isDownloadActive = false,
                allowDeleteOutsidePlaylist = false
            )
        )
        assertEquals(
            listOf(
                PlaylistSongMenuAction.PLAY_NEXT,
                PlaylistSongMenuAction.ADD_TO_QUEUE
            ),
            localFeedDisallowed
        )

        val remoteOutsidePlaylist = PlaylistTrackMenuLogic.resolveMenuActions(
            PlaylistTrackMenuInput(
                inPlaylistContext = false,
                isDownloaded = false,
                isDownloadActive = false,
                allowDeleteOutsidePlaylist = true
            )
        )
        assertEquals(
            listOf(
                PlaylistSongMenuAction.PLAY_NEXT,
                PlaylistSongMenuAction.ADD_TO_QUEUE,
                PlaylistSongMenuAction.DOWNLOAD
            ),
            remoteOutsidePlaylist
        )
    }

    @Test
    fun `shouldRemoveFromGlobalRecentsAndQueue returns true when absent from other playlists and library`() {
        val deleted = liveTrack("Midnight", "Nova", "vid123")
        val otherPlaylistTrack = liveTrack("Solar", "Echo", "vid999")
        val otherLocalTrack = localTrack("Aurora", "Sky", "/music/Aurora.mp3")

        val shouldRemove = PlaylistTrackMenuLogic.shouldRemoveFromGlobalRecentsAndQueue(
            deletedTrack = deleted,
            remainingPlaylistsTracks = listOf(otherPlaylistTrack),
            libraryTracks = listOf(otherLocalTrack)
        )

        assertTrue(shouldRemove)
    }

    @Test
    fun `shouldRemoveFromGlobalRecentsAndQueue returns false when another playlist still references track`() {
        val deleted = liveTrack("Midnight", "Nova", "vid123")
        val duplicateInOtherPlaylist = liveTrack("Midnight (Official Audio)", "Nova - Topic", "vid123")

        val shouldRemove = PlaylistTrackMenuLogic.shouldRemoveFromGlobalRecentsAndQueue(
            deletedTrack = deleted,
            remainingPlaylistsTracks = listOf(duplicateInOtherPlaylist),
            libraryTracks = emptyList()
        )

        assertFalse(shouldRemove)
    }

    @Test
    fun `shouldRemoveFromGlobalRecentsAndQueue returns false when offline library contains local match`() {
        val deleted = liveTrack("Blinding Lights (Official Audio)", "The Weeknd - Topic", "fHI8X4OXluQ")
        val localCopy = localTrack("Blinding Lights", "The Weeknd", "/music/Blinding Lights.mp3")

        val shouldRemove = PlaylistTrackMenuLogic.shouldRemoveFromGlobalRecentsAndQueue(
            deletedTrack = deleted,
            remainingPlaylistsTracks = emptyList(),
            libraryTracks = listOf(localCopy)
        )

        assertFalse(shouldRemove)
    }

    @Test
    fun `isTrackDownloading detects active statuses and ignores terminal or paused statuses`() {
        val target = liveTrack("Starboy", "The Weeknd", "34Na4j8AVgA")
        val variantTarget = liveTrack("Starboy (Official Video)", "The Weeknd - Topic", "34Na4j8AVgA")

        val activeStatuses = listOf(
            TrackStatus.QUEUED,
            TrackStatus.MATCHING,
            TrackStatus.DOWNLOADING,
            TrackStatus.CONVERTING,
            TrackStatus.TAGGING
        )
        for (status in activeStatuses) {
            assertTrue(
                "Expected status $status to count as active download",
                PlaylistTrackOps.isTrackDownloading(
                    track = target,
                    tasks = listOf(downloadTask(variantTarget, status))
                )
            )
        }

        val inactiveStatuses = listOf(
            TrackStatus.COMPLETED,
            TrackStatus.SKIPPED,
            TrackStatus.PAUSED,
            TrackStatus.CANCELLED,
            TrackStatus.FAILED
        )
        for (status in inactiveStatuses) {
            assertFalse(
                "Expected status $status NOT to count as active download",
                PlaylistTrackOps.isTrackDownloading(
                    track = target,
                    tasks = listOf(downloadTask(variantTarget, status))
                )
            )
        }
    }
}
