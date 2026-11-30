package com.opentunes.app.core.library

import com.opentunes.app.core.models.TrackMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PlaylistDeletionLogicTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun localTrack(
        title: String,
        artist: String,
        path: String,
        youtubeId: String? = null
    ) = TrackMetadata(
        title = title,
        artists = listOf(artist),
        sourceUrl = path,
        sourceId = path,
        sourceProvider = "local",
        youtubeId = youtubeId
    )

    private fun streamTrack(
        title: String,
        artist: String,
        vid: String
    ) = TrackMetadata(
        title = title,
        artists = listOf(artist),
        sourceUrl = "https://www.youtube.com/watch?v=$vid",
        sourceId = vid,
        sourceProvider = "youtube",
        youtubeId = vid,
        youtubeUrl = "https://www.youtube.com/watch?v=$vid"
    )

    private fun resolvedPlaylist(
        name: String,
        tracks: List<TrackMetadata>,
        isCustom: Boolean = true,
        hasFolder: Boolean = false
    ) = ResolvedPlaylist(
        name = name,
        tracks = tracks,
        coverUrls = emptyList(),
        isCustomPlaylist = isCustom,
        hasFolderTracks = hasFolder
    )

    @Test
    fun `empty playlist deletion plan produces no deletions and no orphans`() {
        val playlists = mapOf(
            "Empty List" to resolvedPlaylist("Empty List", emptyList()),
            "Other" to resolvedPlaylist("Other", listOf(localTrack("A", "Artist", "/music/A.mp3")))
        )

        val plan = PlaylistDeletionLogic.buildPlan(
            playlistName = "Empty List",
            allPlaylists = playlists,
            allLibraryTracks = listOf(localTrack("A", "Artist", "/music/A.mp3")),
            deleteDownloadedFiles = true
        )

        assertEquals("Empty List", plan.playlistName)
        assertTrue(plan.downloadedTracksInPlaylist.isEmpty())
        assertTrue(plan.tracksToDeleteFromDisk.isEmpty())
        assertTrue(plan.sharedDownloadedTracksKept.isEmpty())
        assertTrue(plan.streamOnlyTracksToCheckOrphan.isEmpty())
        assertTrue(plan.orphanTracksToRemoveFromRecentsAndQueue.isEmpty())
    }

    @Test
    fun `custom playlist with non-downloaded songs only schedules no disk deletions and removes exclusive orphans`() {
        val exclusiveStream = streamTrack("Midnight", "Nova", "vidExclusive1")
        val sharedStream = streamTrack("Horizon", "Echo", "vidShared2")
        val playlists = mapOf(
            "Late Night" to resolvedPlaylist("Late Night", listOf(exclusiveStream, sharedStream)),
            "Focus" to resolvedPlaylist("Focus", listOf(sharedStream))
        )

        val plan = PlaylistDeletionLogic.buildPlan(
            playlistName = "Late Night",
            allPlaylists = playlists,
            allLibraryTracks = emptyList(),
            deleteDownloadedFiles = true
        )

        assertTrue(plan.downloadedTracksInPlaylist.isEmpty())
        assertTrue(plan.tracksToDeleteFromDisk.isEmpty())
        assertTrue(plan.sharedDownloadedTracksKept.isEmpty())
        assertEquals(2, plan.streamOnlyTracksToCheckOrphan.size)
        assertEquals(listOf("Midnight"), plan.orphanTracksToRemoveFromRecentsAndQueue.map { it.title })
    }

    @Test
    fun `playlist with downloaded songs distinguishes deleteDownloadedFiles true vs false`() {
        val dl1 = localTrack("Song One", "Artist A", "/music/Workout/Song One.mp3")
        val dl2 = localTrack("Song Two", "Artist B", "/music/Workout/Song Two.mp3")
        val streamOnly = streamTrack("Stream Only", "Artist C", "vidStream3")
        val playlists = mapOf(
            "Workout" to resolvedPlaylist("Workout", listOf(dl1, dl2, streamOnly), isCustom = true, hasFolder = true)
        )
        val library = listOf(dl1, dl2)

        val deleteWithFiles = PlaylistDeletionLogic.buildPlan(
            playlistName = "Workout",
            allPlaylists = playlists,
            allLibraryTracks = library,
            deleteDownloadedFiles = true
        )
        assertEquals(listOf(dl1, dl2), deleteWithFiles.downloadedTracksInPlaylist)
        assertEquals(listOf(dl1, dl2), deleteWithFiles.tracksToDeleteFromDisk)
        assertTrue(deleteWithFiles.sharedDownloadedTracksKept.isEmpty())
        assertEquals(listOf(streamOnly), deleteWithFiles.streamOnlyTracksToCheckOrphan)
        assertEquals(
            setOf("Song One", "Song Two", "Stream Only"),
            deleteWithFiles.orphanTracksToRemoveFromRecentsAndQueue.map { it.title }.toSet()
        )

        val deletePlaylistOnly = PlaylistDeletionLogic.buildPlan(
            playlistName = "Workout",
            allPlaylists = playlists,
            allLibraryTracks = library,
            deleteDownloadedFiles = false
        )
        assertEquals(listOf(dl1, dl2), deletePlaylistOnly.downloadedTracksInPlaylist)
        assertTrue(deletePlaylistOnly.tracksToDeleteFromDisk.isEmpty())
        assertEquals(listOf(streamOnly), deletePlaylistOnly.streamOnlyTracksToCheckOrphan)
        assertEquals(
            listOf("Stream Only"),
            deletePlaylistOnly.orphanTracksToRemoveFromRecentsAndQueue.map { it.title }
        )
    }

    @Test
    fun `shared downloaded song referenced by sibling playlist is kept while non-shared file is deleted`() {
        val sharedLocal = localTrack("Blinding Lights", "The Weeknd", "/music/Workout/Blinding Lights.mp3", youtubeId = "fHI8X4OXluQ")
        val uniqueLocal = localTrack("Power", "Kanye", "/music/Workout/Power.mp3")
        val siblingRefViaStream = streamTrack("Blinding Lights (Official Audio)", "The Weeknd - Topic", "fHI8X4OXluQ")

        val playlists = mapOf(
            "Workout" to resolvedPlaylist("Workout", listOf(sharedLocal, uniqueLocal), isCustom = true, hasFolder = true),
            "Favorites" to resolvedPlaylist("Favorites", listOf(siblingRefViaStream), isCustom = true, hasFolder = false)
        )

        val plan = PlaylistDeletionLogic.buildPlan(
            playlistName = "workout",
            allPlaylists = playlists,
            allLibraryTracks = listOf(sharedLocal, uniqueLocal),
            deleteDownloadedFiles = true
        )

        assertEquals("Workout", plan.playlistName)
        assertEquals(2, plan.downloadedTracksInPlaylist.size)
        assertEquals(listOf("/music/Workout/Power.mp3"), plan.tracksToDeleteFromDisk.map { it.sourceUrl })
        assertEquals(listOf("/music/Workout/Blinding Lights.mp3"), plan.sharedDownloadedTracksKept.map { it.sourceUrl })
        assertEquals(listOf("/music/Workout/Power.mp3"), plan.orphanTracksToRemoveFromRecentsAndQueue.map { it.sourceUrl })
    }

    @Test
    fun `unupgraded custom track matching library track resolves to local file for deletion`() {
        val local = localTrack("Midnight", "Nova", "/music/Midnight.mp3", youtubeId = "abc12345678")
        val customEntry = streamTrack("Midnight (Official)", "Nova - Topic", "abc12345678")
        val playlists = mapOf(
            "Road Trip" to resolvedPlaylist("Road Trip", listOf(customEntry))
        )

        val plan = PlaylistDeletionLogic.buildPlan(
            playlistName = "Road Trip",
            allPlaylists = playlists,
            allLibraryTracks = listOf(local),
            deleteDownloadedFiles = true
        )

        assertEquals(listOf("/music/Midnight.mp3"), plan.downloadedTracksInPlaylist.map { it.sourceUrl })
        assertEquals(listOf("/music/Midnight.mp3"), plan.tracksToDeleteFromDisk.map { it.sourceUrl })
        assertTrue(plan.streamOnlyTracksToCheckOrphan.isEmpty())
    }

    @Test
    fun `lrcPathsForAudioFile returns primary sidecar path and existing resolved lrc`() {
        val dir = tempFolder.newFolder("Chill")
        val audio = File(dir, "001 - Song - Artist.mp3").apply { writeText("audio") }
        val primaryLrc = File(dir, "001 - Song - Artist.lrc").apply { writeText("[00:01.00] hi") }

        val paths = PlaylistDeletionLogic.lrcPathsForAudioFile(audio.absolutePath)
        assertTrue(paths.contains(primaryLrc.absolutePath))
        assertTrue(PlaylistDeletionLogic.lrcPathsForAudioFile("").isEmpty())
    }
}
