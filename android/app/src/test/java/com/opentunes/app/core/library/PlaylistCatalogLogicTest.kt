package com.opentunes.app.core.library

import com.opentunes.app.core.models.TrackMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistCatalogLogicTest {

    private fun localTrack(
        title: String,
        artist: String,
        path: String,
        coverUrl: String? = null,
        youtubeId: String? = null
    ) = TrackMetadata(
        title = title,
        artists = listOf(artist),
        coverUrl = coverUrl,
        sourceUrl = path,
        sourceId = path,
        sourceProvider = "local",
        youtubeId = youtubeId
    )

    private fun liveTrack(
        title: String,
        artist: String,
        vid: String,
        coverUrl: String? = "https://i.ytimg.com/vi/$vid/hqdefault.jpg"
    ) = TrackMetadata(
        title = title,
        artists = listOf(artist),
        coverUrl = coverUrl,
        sourceUrl = "https://www.youtube.com/watch?v=$vid",
        sourceId = vid,
        sourceProvider = "youtube",
        youtubeId = vid,
        youtubeUrl = "https://www.youtube.com/watch?v=$vid"
    )

    @Test
    fun `validatePlaylistTitle normalizes whitespace and rejects empty or case-insensitive duplicates`() {
        val existing = listOf("Late Night", "Gym Mix")
        assertNull(PlaylistCatalogLogic.validatePlaylistTitle("   ", existing))
        assertNull(PlaylistCatalogLogic.validatePlaylistTitle("late night", existing))
        assertNull(PlaylistCatalogLogic.validatePlaylistTitle("  GYM   MIX ", existing))
        assertEquals("Road Trip", PlaylistCatalogLogic.validatePlaylistTitle("  Road   Trip  ", existing))
    }

    @Test
    fun `resolveAddAndDownloadPlan falls back to All Downloaded Songs when no playlist is picked`() {
        val fallback = PlaylistCatalogLogic.resolveAddAndDownloadPlan(
            selectedPlaylists = emptyList(),
            folderPlaylistNames = setOf("Workout")
        )
        assertTrue(fallback.customPlaylistTargets.isEmpty())
        assertEquals("", fallback.downloadPlaylistFolder)

        val single = PlaylistCatalogLogic.resolveAddAndDownloadPlan(
            selectedPlaylists = listOf("workout"),
            folderPlaylistNames = setOf("Workout")
        )
        assertEquals(listOf("Workout"), single.customPlaylistTargets)
        assertEquals("Workout", single.downloadPlaylistFolder)

        val multi = PlaylistCatalogLogic.resolveAddAndDownloadPlan(
            selectedPlaylists = listOf("Workout", "Late Night"),
            folderPlaylistNames = setOf("Workout")
        )
        assertEquals(listOf("Workout", "Late Night"), multi.customPlaylistTargets)
        assertEquals("", multi.downloadPlaylistFolder)
    }

    @Test
    fun `findLocalOfflineMatch upgrades live stream track even with Topic suffix or brackets`() {
        val local = localTrack(
            title = "Blinding Lights",
            artist = "The Weeknd",
            path = "/music/The Weeknd - Blinding Lights.mp3",
            coverUrl = "/cache/blinding.jpg"
        )
        val live = liveTrack(
            title = "Blinding Lights (Official Audio)",
            artist = "The Weeknd - Topic",
            vid = "fHI8X4OXluQ"
        )

        val matched = PlaylistCatalogLogic.findLocalOfflineMatch(live, listOf(local))
        assertNotNull(matched)
        assertEquals("/music/The Weeknd - Blinding Lights.mp3", matched?.sourceUrl)
    }

    @Test
    fun `mergePlaylists unites folder playlists, empty custom lists, mixed tracks, and offline upgrades`() {
        val downloaded = listOf(
            localTrack("Song One", "Artist A", "/music/Gym/Song One.mp3", coverUrl = "/c/1.jpg"),
            localTrack("Midnight", "Nova", "/music/Midnight.mp3", coverUrl = "/c/2.jpg")
        )
        val userPlaylists = listOf(
            UserPlaylistRecord(
                name = "Custom Mixed",
                tracks = listOf(
                    liveTrack("Midnight (Official)", "Nova - Topic", vid = "abc12345678"),
                    liveTrack("Online Only", "Echo", vid = "xyz98765432")
                )
            ),
            UserPlaylistRecord(
                name = "Brand New Empty",
                tracks = emptyList()
            )
        )

        val merged = PlaylistCatalogLogic.mergePlaylists(
            downloadedTracks = downloaded,
            baseOutputDir = "/music",
            userPlaylists = userPlaylists,
            applyOrder = { _, tracks -> tracks }
        )

        assertTrue(merged.containsKey("Gym"))
        assertTrue(merged.containsKey("Custom Mixed"))
        assertTrue(merged.containsKey("Brand New Empty"))

        val customMixed = merged.getValue("Custom Mixed")
        assertEquals(2, customMixed.tracks.size)
        // First track automatically upgraded to the downloaded root file!
        assertEquals("/music/Midnight.mp3", customMixed.tracks[0].sourceUrl)
        // Second track stays live streamable YouTube watch URL
        assertEquals("https://www.youtube.com/watch?v=xyz98765432", customMixed.tracks[1].sourceUrl)
        assertTrue(merged.getValue("Brand New Empty").tracks.isEmpty())
    }

    @Test
    fun `multi-artist downloaded file matches multi-artist online track and deduplicates playlists`() {
        val localMulti = TrackMetadata(
            title = "Starboy",
            artists = listOf("The Weeknd, Daft Punk"),
            sourceUrl = "/music/Duo/001 - Starboy - The Weeknd.mp3",
            sourceId = "/music/Duo/001 - Starboy - The Weeknd.mp3",
            sourceProvider = "local"
        )
        val onlineMulti = TrackMetadata(
            title = "Starboy",
            artists = listOf("The Weeknd", "Daft Punk"),
            sourceUrl = "https://www.youtube.com/watch?v=34Na4j8AVgA",
            sourceId = "34Na4j8AVgA",
            sourceProvider = "youtube",
            youtubeId = "34Na4j8AVgA",
            youtubeUrl = "https://www.youtube.com/watch?v=34Na4j8AVgA"
        )

        val idx = PlaylistCatalogLogic.buildLibraryIndex(listOf(localMulti))
        assertTrue(idx.hasSourcePath("/music/Duo/001 - Starboy - The Weeknd.mp3"))
        assertEquals(localMulti, idx.findMatch(onlineMulti))
        assertEquals(localMulti, PlaylistCatalogLogic.findLocalOfflineMatch(onlineMulti, listOf(localMulti)))
        assertTrue(PlaylistCatalogLogic.sameTrackIdentity(onlineMulti, localMulti))

        val merged = PlaylistCatalogLogic.mergePlaylists(
            downloadedTracks = listOf(localMulti),
            baseOutputDir = "/music",
            userPlaylists = listOf(UserPlaylistRecord(name = "Duo", tracks = listOf(onlineMulti))),
            applyOrder = { _, tracks -> tracks }
        )
        assertEquals(1, merged.getValue("Duo").tracks.size)
        assertEquals("/music/Duo/001 - Starboy - The Weeknd.mp3", merged.getValue("Duo").tracks.first().sourceUrl)
    }

    @Test
    fun `sameTrackIdentity cross-matches youtubeId against sourceId and comma artist names safely`() {
        val tylerLocal = localTrack("Earfquake", "Tyler, The Creator", "/music/earfquake.mp3")
        val tylerOnline = liveTrack("Earfquake", "Tyler, The Creator", "HmAsUQEFYGI")
        val idOnlyRemote = TrackMetadata(
            title = "Different Display Title",
            artists = listOf("Other"),
            sourceId = "HmAsUQEFYGI"
        )
        val crossIdLocal = localTrack("Diff Title", "Artist", "/music/x.mp3", youtubeId = "HmAsUQEFYGI")

        assertTrue(PlaylistCatalogLogic.sameTrackIdentity(tylerOnline, tylerLocal))
        assertTrue(PlaylistCatalogLogic.sameTrackIdentity(idOnlyRemote, crossIdLocal))
    }
}
