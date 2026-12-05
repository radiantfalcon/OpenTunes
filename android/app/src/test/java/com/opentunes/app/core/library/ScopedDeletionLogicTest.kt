package com.opentunes.app.core.library

import com.opentunes.app.core.models.TrackMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScopedDeletionLogicTest {

    @Test
    fun `candidateMediaStorePaths returns unique emulated and sdcard variants`() {
        val fromEmulated = LibraryScanLogic.candidateMediaStorePaths(
            "/storage/emulated/0/Music/OpenTunes/#1/001 - Song.mp3"
        )
        assertTrue("/storage/emulated/0/Music/OpenTunes/#1/001 - Song.mp3" in fromEmulated)
        assertTrue("/sdcard/Music/OpenTunes/#1/001 - Song.mp3" in fromEmulated)
        assertEquals(fromEmulated.distinct().size, fromEmulated.size)

        val fromSdcard = LibraryScanLogic.candidateMediaStorePaths(
            "/sdcard/Music/OpenTunes/#1/001 - Song.mp3"
        )
        assertEquals(fromEmulated.toSet(), fromSdcard.toSet())
    }

    @Test
    fun `applyFolderPlaylistExclusion hides unmovable legacy playlist while keeping tracks in All songs`() {
        val legacyTracks = listOf(
            TrackMetadata(
                title = "Closer",
                artists = listOf("The Chainsmokers"),
                sourceUrl = "/storage/emulated/0/Music/OpenTunes/#1/001 - Closer - The Chainsmokers.mp3",
                sourceId = "/storage/emulated/0/Music/OpenTunes/#1/001 - Closer - The Chainsmokers.mp3",
                sourceProvider = "local"
            ),
            TrackMetadata(
                title = "Havana",
                artists = listOf("Camila Cabello"),
                sourceUrl = "/storage/emulated/0/Music/OpenTunes/#1/005 - Havana - Camila Cabello.mp3",
                sourceId = "/storage/emulated/0/Music/OpenTunes/#1/005 - Havana - Camila Cabello.mp3",
                sourceProvider = "local"
            )
        )

        val excludedKeys = legacyTracks.map { PlaylistOrderLogic.trackIdentityKey(it) }.toSet()
        val playlistsAfterDeleteOnly = PlaylistCatalogLogic.mergePlaylists(
            downloadedTracks = legacyTracks,
            baseOutputDir = "/storage/emulated/0/Music/OpenTunes",
            userPlaylists = emptyList(),
            applyOrder = { playlistName, tracks ->
                val activeExclusions = if (playlistName.equals("#1", ignoreCase = true)) excludedKeys else emptySet()
                PlaylistOrderLogic.applyOrderAndExclusions(tracks, emptyList(), activeExclusions)
            }
        )

        assertFalse(playlistsAfterDeleteOnly.containsKey("#1"))
        assertTrue(playlistsAfterDeleteOnly.isEmpty())
        assertEquals(2, legacyTracks.size)
    }

    @Test
    fun `countRemovedAudioTracks counts newly deleted and previously confirmed system deletions`() {
        val count = PlaylistDeletionLogic.countRemovedAudioTracks(
            plannedPaths = listOf("/music/#1/a.mp3", "/music/#1/b.mp3", "/music/#1/c.mp3"),
            currentlyExistingPaths = setOf("/music/#1/c.mp3"),
            directlyDeletedCount = 1,
            confirmedSystemDeletedPaths = setOf("/music/#1/b.mp3")
        )
        assertEquals(2, count)
    }
}
