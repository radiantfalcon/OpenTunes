package com.opentunes.app.ui.download

import com.opentunes.app.core.download.DownloadTaskSnapshot
import com.opentunes.app.core.models.TrackStatus

object SearchQueryClassifier {
    private val ACTIVE_STATUSES = setOf(
        TrackStatus.QUEUED,
        TrackStatus.MATCHING,
        TrackStatus.DOWNLOADING,
        TrackStatus.CONVERTING,
        TrackStatus.TAGGING,
        TrackStatus.PAUSED
    )

    fun isDirectMediaLink(query: String): Boolean {
        val clean = query.trim().lowercase()
        if (clean.isEmpty()) return false
        return clean.contains("spotify.com") ||
            clean.startsWith("spotify:") ||
            clean.contains("youtube.com") ||
            clean.contains("youtu.be") ||
            clean.contains("music.youtube.com")
    }

    fun shouldShowNoSearchResults(
        query: String,
        isDirectLink: Boolean,
        isSearching: Boolean,
        isResolvingUrl: Boolean,
        hasResolvedPlaylist: Boolean,
        hasError: Boolean,
        searchResultsEmpty: Boolean
    ): Boolean {
        if (query.isBlank() || isDirectLink || hasResolvedPlaylist) return false
        return !isSearching && !isResolvingUrl && !hasError && searchResultsEmpty
    }

    fun isPlaylistDownloading(
        playlistTitle: String,
        tasks: List<DownloadTaskSnapshot>
    ): Boolean {
        if (playlistTitle.isBlank()) return false
        return tasks.any {
            it.playlistTitle == playlistTitle && it.status in ACTIVE_STATUSES
        }
    }
}
