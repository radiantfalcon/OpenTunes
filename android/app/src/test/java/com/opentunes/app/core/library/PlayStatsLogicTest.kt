package com.opentunes.app.core.library

import com.opentunes.app.core.models.TrackMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayStatsLogicTest {

    private fun track(id: String) = TrackMetadata(
        title = "Song $id",
        artists = listOf("Artist $id"),
        sourceUrl = "/music/$id.mp3",
        sourceId = "/music/$id.mp3"
    )

    @Test
    fun `mostRepeatedTracks returns only repeated songs sorted by count descending`() {
        val library = listOf(track("A"), track("B"), track("C"), track("D"))
        var counts = emptyMap<String, PlayStatEntry>()

        counts = PlayStatsLogic.recordTrackPlay(counts, track("A"), nowMs = 100L) // count 1
        counts = PlayStatsLogic.recordTrackPlay(counts, track("B"), nowMs = 200L) // count 1
        counts = PlayStatsLogic.recordTrackPlay(counts, track("B"), nowMs = 300L) // count 2
        counts = PlayStatsLogic.recordTrackPlay(counts, track("C"), nowMs = 400L) // count 1
        counts = PlayStatsLogic.recordTrackPlay(counts, track("C"), nowMs = 500L) // count 2
        counts = PlayStatsLogic.recordTrackPlay(counts, track("C"), nowMs = 600L) // count 3

        val repeated = PlayStatsLogic.selectMostRepeated(counts, library, minRepeats = 2)
        assertEquals(listOf("Song C", "Song B"), repeated.map { it.title })
    }

    @Test
    fun `recentPlaylists keeps multiple played playlists ordered most recently played first`() {
        var history = emptyList<PlayedPlaylistEntry>()
        history = PlayStatsLogic.recordPlaylistPlay(history, "Workout", "/c1.jpg", nowMs = 100L)
        history = PlayStatsLogic.recordPlaylistPlay(history, "Late Night", "/c2.jpg", nowMs = 200L)
        history = PlayStatsLogic.recordPlaylistPlay(history, "Focus", "/c3.jpg", nowMs = 300L)
        history = PlayStatsLogic.recordPlaylistPlay(history, "Workout", "/c1.jpg", nowMs = 400L)

        assertEquals(listOf("Workout", "Focus", "Late Night"), history.map { it.name })
    }

    @Test
    fun `mostRepeatedTracks upgrades previously streamed track when downloaded offline copy exists`() {
        val streamed = TrackMetadata(
            title = "Midnight (Official Audio)",
            artists = listOf("Nova - Topic"),
            sourceUrl = "https://www.youtube.com/watch?v=abc12345678",
            sourceId = "abc12345678",
            sourceProvider = "youtube",
            youtubeId = "abc12345678"
        )
        val offline = TrackMetadata(
            title = "Midnight",
            artists = listOf("Nova"),
            sourceUrl = "/music/Midnight.mp3",
            sourceId = "/music/Midnight.mp3",
            sourceProvider = "local"
        )

        var counts = emptyMap<String, PlayStatEntry>()
        counts = PlayStatsLogic.recordTrackPlay(counts, streamed, nowMs = 100L)
        counts = PlayStatsLogic.recordTrackPlay(counts, streamed, nowMs = 200L)

        val repeated = PlayStatsLogic.selectMostRepeated(counts, listOf(offline), minRepeats = 2)
        assertEquals(1, repeated.size)
        assertEquals("/music/Midnight.mp3", repeated.first().sourceUrl)
    }
}
