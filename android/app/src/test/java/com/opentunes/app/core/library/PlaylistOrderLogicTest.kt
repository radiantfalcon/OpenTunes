package com.opentunes.app.core.library

import com.opentunes.app.core.models.TrackMetadata
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistOrderLogicTest {

    private fun track(name: String) = TrackMetadata(
        title = name,
        artists = listOf("Artist"),
        sourceUrl = "/storage/emulated/0/Music/OpenTunes/Chill/$name.mp3",
        sourceId = "/storage/emulated/0/Music/OpenTunes/Chill/$name.mp3"
    )

    @Test
    fun `applyOrderAndExclusions sorts saved tracks first and appends new tracks`() {
        val tracks = listOf(track("001_Alpha"), track("002_Beta"), track("003_Gamma"), track("004_Delta"))
        val savedOrder = listOf(
            "/storage/emulated/0/Music/OpenTunes/Chill/003_Gamma.mp3",
            "/storage/emulated/0/Music/OpenTunes/Chill/001_Alpha.mp3"
        )
        val ordered = PlaylistOrderLogic.applyOrderAndExclusions(tracks, savedOrder, emptySet())
        assertEquals(
            listOf("003_Gamma", "001_Alpha", "002_Beta", "004_Delta"),
            ordered.map { it.title }
        )
    }

    @Test
    fun `applyOrderAndExclusions filters excluded tracks cleanly`() {
        val tracks = listOf(track("001_Alpha"), track("002_Beta"), track("003_Gamma"))
        val excluded = setOf("/storage/emulated/0/Music/OpenTunes/Chill/002_Beta.mp3")
        val filtered = PlaylistOrderLogic.applyOrderAndExclusions(tracks, emptyList(), excluded)
        assertEquals(listOf("001_Alpha", "003_Gamma"), filtered.map { it.title })
    }

    @Test
    fun `moveTrack swaps positions accurately within bounds`() {
        val tracks = listOf(track("A"), track("B"), track("C"))
        val moved = PlaylistOrderLogic.moveTrack(tracks, 0, 2)
        assertEquals(listOf("B", "C", "A"), moved.map { it.title })

        val outOfBounds = PlaylistOrderLogic.moveTrack(tracks, -1, 5)
        assertEquals(listOf("A", "B", "C"), outOfBounds.map { it.title })
    }
}
