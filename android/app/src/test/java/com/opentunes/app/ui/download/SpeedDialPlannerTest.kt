package com.opentunes.app.ui.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedDialPlannerTest {

    @Test
    fun `enforces strict max 3 pages (27 tiles) while keeping played playlists first and Random dice bottom-right on page 1`() {
        val playlists = listOf("Gym Mix", "Late Night")
        val tracks = (1..35).map { "Track $it" }

        val pages = SpeedDialPlanner.buildPagedTiles(
            playlistNames = playlists,
            trackKeys = tracks,
            maxPages = 3,
            pageSize = 9
        )

        assertEquals(3, pages.size)
        val flattened = pages.flatten()
        assertEquals(27, flattened.size)

        // First two tiles on Page 1 must be played playlists
        assertEquals(SpeedDialSlot.Playlist("Gym Mix"), pages[0][0])
        assertEquals(SpeedDialSlot.Playlist("Late Night"), pages[0][1])

        // Bottom-right (index 8 of Page 1) must be Random Dice
        assertEquals(SpeedDialSlot.RandomDice, pages[0][8])

        // First track right after playlists, continuing onto page 2 and 3 capped cleanly at 27 total slots
        assertEquals(SpeedDialSlot.Track("Track 1"), pages[0][2])
        assertEquals(SpeedDialSlot.Track("Track 24"), pages[2].last())
    }

    @Test
    fun `short library places Random dice after items on single page without blank pages`() {
        val pages = SpeedDialPlanner.buildPagedTiles(
            playlistNames = emptyList(),
            trackKeys = listOf("A", "B", "C", "D"),
            maxPages = 3,
            pageSize = 9
        )

        assertEquals(1, pages.size)
        assertEquals(5, pages[0].size)
        assertTrue(pages[0].last() == SpeedDialSlot.RandomDice)
    }

    @Test
    fun `empty playlists and tracks yields zero pages`() {
        val pages = SpeedDialPlanner.buildPagedTiles(
            playlistNames = emptyList(),
            trackKeys = emptyList(),
            maxPages = 3,
            pageSize = 9
        )
        assertTrue(pages.isEmpty())
    }
}
