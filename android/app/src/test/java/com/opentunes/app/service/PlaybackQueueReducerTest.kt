package com.opentunes.app.service

import com.opentunes.app.core.models.TrackMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackQueueReducerTest {

    private fun track(id: String) = TrackMetadata(
        title = "Title $id",
        artists = listOf("Artist $id"),
        sourceUrl = "/music/$id.mp3",
        sourceId = id
    )

    @Test
    fun `playNext on empty queue starts playback at index 0`() {
        val result = PlaybackQueueReducer.playNext(QueueState(), track("A"))
        assertTrue(result.shouldStartPlaying)
        assertEquals(0, result.insertedAtIndex)
        assertEquals(listOf(track("A")), result.newState.tracks)
        assertEquals(0, result.newState.currentIndex)
    }

    @Test
    fun `playNext inserts immediately after currentIndex without changing currentIndex`() {
        val initial = QueueState(tracks = listOf(track("A"), track("B"), track("C")), currentIndex = 0)
        val result = PlaybackQueueReducer.playNext(initial, track("X"))
        assertFalse(result.shouldStartPlaying)
        assertEquals(1, result.insertedAtIndex)
        assertEquals(0, result.newState.currentIndex)
        assertEquals(listOf("A", "X", "B", "C"), result.newState.tracks.map { it.sourceId })
    }

    @Test
    fun `addToQueue appends to end of queue`() {
        val initial = QueueState(tracks = listOf(track("A"), track("B")), currentIndex = 0)
        val result = PlaybackQueueReducer.addToQueue(initial, track("Z"))
        assertFalse(result.shouldStartPlaying)
        assertEquals(2, result.insertedAtIndex)
        assertEquals(0, result.newState.currentIndex)
        assertEquals(listOf("A", "B", "Z"), result.newState.tracks.map { it.sourceId })
    }

    @Test
    fun `moveItem preserves playing track index when moving across currentIndex`() {
        val initial = QueueState(tracks = listOf(track("A"), track("B"), track("C"), track("D")), currentIndex = 1)
        // Move "D" (index 3) before "B" (index 1) -> ["A", "D", "B", "C"], playing "B" moves from 1 to 2
        val moved = PlaybackQueueReducer.moveItem(initial, fromIndex = 3, toIndex = 1)
        assertEquals(listOf("A", "D", "B", "C"), moved.tracks.map { it.sourceId })
        assertEquals(2, moved.currentIndex)

        // Move currently playing "B" (index 2) to index 0 -> ["B", "A", "D", "C"], currentIndex becomes 0
        val movedCurrent = PlaybackQueueReducer.moveItem(moved, fromIndex = 2, toIndex = 0)
        assertEquals(listOf("B", "A", "D", "C"), movedCurrent.tracks.map { it.sourceId })
        assertEquals(0, movedCurrent.currentIndex)
    }

    @Test
    fun `removeTrack adjusts currentIndex and detects current track removal`() {
        val initial = QueueState(tracks = listOf(track("A"), track("B"), track("C")), currentIndex = 1)
        val removedBefore = PlaybackQueueReducer.removeTrack(initial) { it.sourceId == "A" }
        assertFalse(removedBefore.currentTrackChanged)
        assertEquals(0, removedBefore.newState.currentIndex)
        assertEquals(listOf("B", "C"), removedBefore.newState.tracks.map { it.sourceId })

        val removedCurrent = PlaybackQueueReducer.removeTrack(removedBefore.newState) { it.sourceId == "B" }
        assertTrue(removedCurrent.currentTrackChanged)
        assertEquals(0, removedCurrent.newState.currentIndex)
        assertEquals(listOf("C"), removedCurrent.newState.tracks.map { it.sourceId })

        val removedLast = PlaybackQueueReducer.removeTrack(removedCurrent.newState) { it.sourceId == "C" }
        assertTrue(removedLast.currentTrackChanged)
        assertEquals(-1, removedLast.newState.currentIndex)
        assertTrue(removedLast.newState.tracks.isEmpty())
    }

    @Test
    fun `removeTrack removes duplicate occurrences cleanly and updates currentIndex`() {
        val initial = QueueState(
            tracks = listOf(track("A"), track("B"), track("A"), track("C")),
            currentIndex = 2
        )
        val removedDup = PlaybackQueueReducer.removeTrack(initial) { it.sourceId == "A" }
        assertTrue(removedDup.currentTrackChanged)
        assertEquals(listOf("B", "C"), removedDup.newState.tracks.map { it.sourceId })
        assertEquals(1, removedDup.newState.currentIndex)
    }
}
