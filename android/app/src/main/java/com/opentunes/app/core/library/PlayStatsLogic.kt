package com.opentunes.app.core.library

import com.opentunes.app.core.models.TrackMetadata

data class PlayStatEntry(
    val trackKey: String,
    val count: Int,
    val lastPlayedAtMs: Long,
    val lastTrack: TrackMetadata
)

data class PlayedPlaylistEntry(
    val name: String,
    val coverUrl: String?,
    val lastPlayedAtMs: Long
)

object PlayStatsLogic {

    fun trackKey(track: TrackMetadata): String {
        val src = track.sourceUrl?.trim()?.takeIf { it.isNotEmpty() }
        if (src != null) return src
        val sid = track.sourceId?.trim()?.takeIf { it.isNotEmpty() }
        if (sid != null) return sid
        return "${track.title.lowercase().trim()}::${track.primaryArtist.lowercase().trim()}"
    }

    fun recordTrackPlay(
        current: Map<String, PlayStatEntry>,
        track: TrackMetadata,
        nowMs: Long = System.currentTimeMillis()
    ): Map<String, PlayStatEntry> {
        val key = trackKey(track)
        val existing = current[key]
        val nextCount = (existing?.count ?: 0) + 1
        val nextTrack = if (track.coverUrl.isNullOrBlank() && !existing?.lastTrack?.coverUrl.isNullOrBlank()) {
            track.copy(coverUrl = existing?.lastTrack?.coverUrl)
        } else {
            track
        }
        return current + (key to PlayStatEntry(
            trackKey = key,
            count = nextCount,
            lastPlayedAtMs = nowMs,
            lastTrack = nextTrack
        ))
    }

    fun recordPlaylistPlay(
        current: List<PlayedPlaylistEntry>,
        playlistName: String?,
        coverUrl: String?,
        nowMs: Long = System.currentTimeMillis(),
        maxPlaylists: Int = 12
    ): List<PlayedPlaylistEntry> {
        val cleanName = playlistName?.trim()?.takeIf { it.isNotEmpty() } ?: return current
        val existingCover = current.firstOrNull { it.name.equals(cleanName, ignoreCase = true) }?.coverUrl
        val resolvedCover = coverUrl?.takeIf { it.isNotBlank() } ?: existingCover
        val filtered = current.filterNot { it.name.equals(cleanName, ignoreCase = true) }
        return (listOf(PlayedPlaylistEntry(cleanName, resolvedCover, nowMs)) + filtered).take(maxPlaylists)
    }

    fun selectMostRepeated(
        stats: Map<String, PlayStatEntry>,
        libraryTracks: List<TrackMetadata>,
        minRepeats: Int = 2,
        limit: Int = 15
    ): List<TrackMetadata> {
        if (stats.isEmpty()) return emptyList()
        val libraryByKey = libraryTracks.associateBy { trackKey(it) }
        val libraryIndex = PlaylistCatalogLogic.buildLibraryIndex(libraryTracks)
        return stats.values
            .asSequence()
            .filter { it.count >= minRepeats }
            .sortedWith(
                compareByDescending<PlayStatEntry> { it.count }
                    .thenByDescending { it.lastPlayedAtMs }
            )
            .mapNotNull { entry ->
                libraryByKey[entry.trackKey]
                    ?: libraryIndex.findMatch(entry.lastTrack)
                    ?: entry.lastTrack.takeIf { it.sourceUrl == null || !it.sourceUrl.startsWith("/") || libraryByKey.isEmpty() }
            }
            .distinctBy { trackKey(it) }
            .take(limit)
            .toList()
    }
}
