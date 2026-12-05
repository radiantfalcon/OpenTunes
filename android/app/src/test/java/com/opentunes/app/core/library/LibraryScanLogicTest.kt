package com.opentunes.app.core.library

import com.opentunes.app.core.models.TrackMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryScanLogicTest {

    @Test
    fun `normalizeAndroidStoragePath unifies sdcard symlink and trailing slashes`() {
        assertEquals(
            "/storage/emulated/0/Music/OpenTunes",
            LibraryScanLogic.normalizeAndroidStoragePath("/sdcard/Music/OpenTunes/")
        )
        assertEquals(
            "/storage/emulated/0/Music/OpenTunes/Chill Mix/001 - Track.mp3",
            LibraryScanLogic.normalizeAndroidStoragePath("/sdcard/Music/OpenTunes/Chill Mix/001 - Track.mp3")
        )
        assertEquals(
            "/storage/emulated/0/Music/OpenTunes",
            LibraryScanLogic.normalizeAndroidStoragePath("/storage/emulated/0/Music/OpenTunes///")
        )
    }

    @Test
    fun `mergeDiscoveredAudioPaths recovers mediaStore paths, deduplicates aliases, and ignores non-audio or outside paths`() {
        val baseDir = "/storage/emulated/0/Music/OpenTunes"
        val walked = listOf(
            "/sdcard/Music/OpenTunes/Workout/001 - Alpha.mp3",
            "/storage/emulated/0/Music/OpenTunes/Workout/001 - Alpha.lrc",
            "/storage/emulated/0/Music/OpenTunes/temp.tmp"
        )
        val mediaStore = listOf(
            "/storage/emulated/0/Music/OpenTunes/Workout/001 - Alpha.mp3",
            "/storage/emulated/0/Music/OpenTunes/LegacyMix/002 - Beta.flac",
            "/storage/emulated/0/Music/OpenTunesExtra/Unrelated.mp3"
        )

        val merged = LibraryScanLogic.mergeDiscoveredAudioPaths(
            baseOutputDir = baseDir,
            walkedPaths = walked,
            mediaStorePaths = mediaStore
        )

        assertEquals(2, merged.size)
        assertTrue("/storage/emulated/0/Music/OpenTunes/Workout/001 - Alpha.mp3" in merged)
        assertTrue("/storage/emulated/0/Music/OpenTunes/LegacyMix/002 - Beta.flac" in merged)
    }

    @Test
    fun `resolvePlaylistFolderName handles sdcard alias and nested subfolders accurately`() {
        val baseDir = "/storage/emulated/0/Music/OpenTunes"
        assertNull(
            LibraryScanLogic.resolvePlaylistFolderName(
                trackPath = "/sdcard/Music/OpenTunes/Solo.mp3",
                baseOutputDir = baseDir
            )
        )
        assertEquals(
            "Chill Mix",
            LibraryScanLogic.resolvePlaylistFolderName(
                trackPath = "/storage/emulated/0/Music/OpenTunes/Chill Mix/001 - Song.mp3",
                baseOutputDir = baseDir
            )
        )
        assertEquals(
            "Road Trip",
            LibraryScanLogic.resolvePlaylistFolderName(
                trackPath = "/sdcard/Music/OpenTunes/Road Trip/Disc 1/002 - Drive.m4a",
                baseOutputDir = baseDir
            )
        )
    }

    @Test
    fun `mergePlaylists preserves legacy v1_0_1 folder playlists when userPlaylists is empty across sdcard alias`() {
        val legacyTracks = listOf(
            TrackMetadata(
                title = "Root Song",
                artists = listOf("Artist"),
                sourceUrl = "/sdcard/Music/OpenTunes/Root Song - Artist.mp3",
                sourceId = "/sdcard/Music/OpenTunes/Root Song - Artist.mp3",
                sourceProvider = "local"
            ),
            TrackMetadata(
                title = "Playlist Song",
                artists = listOf("Artist B"),
                sourceUrl = "/storage/emulated/0/Music/OpenTunes/Old Mix/001 - Playlist Song - Artist B.mp3",
                sourceId = "/storage/emulated/0/Music/OpenTunes/Old Mix/001 - Playlist Song - Artist B.mp3",
                sourceProvider = "local"
            )
        )

        val merged = PlaylistCatalogLogic.mergePlaylists(
            downloadedTracks = legacyTracks,
            baseOutputDir = "/storage/emulated/0/Music/OpenTunes",
            userPlaylists = emptyList(),
            applyOrder = { _, list -> list }
        )

        assertEquals(setOf("Old Mix"), merged.keys)
        assertEquals(1, merged.getValue("Old Mix").tracks.size)
        assertEquals("Playlist Song", merged.getValue("Old Mix").tracks.first().title)
    }
}
