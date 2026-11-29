package com.opentunes.app.ui.download

sealed interface SpeedDialSlot {
    data class Playlist(val name: String) : SpeedDialSlot
    data class Track(val key: String) : SpeedDialSlot
    data object RandomDice : SpeedDialSlot
}

object SpeedDialPlanner {

    /**
     * Builds up to [maxPages] pages of [pageSize] Speed Dial slots (strictly <= 27 tiles total),
     * placing previously played playlists in the top-left slots and Random Dice in the
     * bottom-right position (slot 8) of Page 1 (or trailing slot if fewer than 8 items exist).
     */
    fun buildPagedTiles(
        playlistNames: List<String>,
        trackKeys: List<String>,
        maxPages: Int = 3,
        pageSize: Int = 9
    ): List<List<SpeedDialSlot>> {
        if (maxPages <= 0 || pageSize <= 0) return emptyList()
        val baseItems = buildList {
            playlistNames.forEach { add(SpeedDialSlot.Playlist(it)) }
            trackKeys.forEach { add(SpeedDialSlot.Track(it)) }
        }
        if (baseItems.isEmpty()) return emptyList()

        val maxContentSlots = (maxPages * pageSize - 1).coerceAtLeast(0)
        val boundedContent = baseItems.take(maxContentSlots)

        val pageOneContentCount = minOf(pageSize - 1, boundedContent.size)
        val orderedWithDice = buildList {
            addAll(boundedContent.take(pageOneContentCount))
            add(SpeedDialSlot.RandomDice)
            addAll(boundedContent.drop(pageOneContentCount))
        }

        return orderedWithDice.chunked(pageSize).take(maxPages)
    }
}
