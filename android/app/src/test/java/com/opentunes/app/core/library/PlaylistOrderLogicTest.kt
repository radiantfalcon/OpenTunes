package com.opentunes.app.core.library

import com.opentunes.app.core.models.TrackMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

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
    fun `applyOrderAndExclusions filters excluded tracks across path prefix shifts`() {
        val tracks = listOf(track("001_Alpha"), track("002_Beta"), track("003_Gamma"))
        val excluded = setOf("/old/storage/Chill/002_Beta.mp3")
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

    @Test
    fun `applyOrderAndExclusions matches by filename fallback when base path shifts`() {
        val tracks = listOf(track("001_Alpha"), track("002_Beta"))
        val savedOrderWithOldPrefix = listOf("/old/storage/Chill/002_Beta.mp3")
        val ordered = PlaylistOrderLogic.applyOrderAndExclusions(tracks, savedOrderWithOldPrefix, emptySet())
        assertEquals(listOf("002_Beta", "001_Alpha"), ordered.map { it.title })
    }

    @Test
    fun `isPathInsideDirectory enforces strict confinement within base output directory`() {
        val base = File("/tmp/opentunes_test_base")
        val child = File("/tmp/opentunes_test_base/Chill/song.mp3")
        val traversal = File("/tmp/opentunes_test_base/../etc/passwd")
        val siblingPrefix = File("/tmp/opentunes_test_base_other/song.mp3")

        assertTrue(PlaylistOrderLogic.isPathInsideDirectory(base, child))
        assertFalse(PlaylistOrderLogic.isPathInsideDirectory(base, base))
        assertFalse(PlaylistOrderLogic.isPathInsideDirectory(base, traversal))
        assertFalse(PlaylistOrderLogic.isPathInsideDirectory(base, siblingPrefix))
    }
}
