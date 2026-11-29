package com.opentunes.app.ui.download

import com.opentunes.app.core.download.DownloadTaskSnapshot
import com.opentunes.app.core.models.TrackStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchQueryClassifierTest {

    @Test
    fun `pasted Spotify or YouTube playlist link never shows empty text search message`() {
        val spotifyPlaylist = "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"
        val ytPlaylist = "https://music.youtube.com/playlist?list=PL123456"

        assertTrue(SearchQueryClassifier.isDirectMediaLink(spotifyPlaylist))
        assertTrue(SearchQueryClassifier.isDirectMediaLink(ytPlaylist))

        assertFalse(
            SearchQueryClassifier.shouldShowNoSearchResults(
                query = spotifyPlaylist,
                isDirectLink = true,
                isSearching = false,
                isResolvingUrl = false,
                hasResolvedPlaylist = true,
                hasError = false,
                searchResultsEmpty = true
            )
        )
        assertFalse(
            SearchQueryClassifier.shouldShowNoSearchResults(
                query = ytPlaylist,
                isDirectLink = true,
                isSearching = false,
                isResolvingUrl = false,
                hasResolvedPlaylist = false,
                hasError = true,
                searchResultsEmpty = true
            )
        )
    }

    @Test
    fun `manual text query with empty search results shows empty state`() {
        val textQuery = "daft punk instant crush"
        assertFalse(SearchQueryClassifier.isDirectMediaLink(textQuery))
        assertTrue(
            SearchQueryClassifier.shouldShowNoSearchResults(
                query = textQuery,
                isDirectLink = false,
                isSearching = false,
                isResolvingUrl = false,
                hasResolvedPlaylist = false,
                hasError = false,
                searchResultsEmpty = true
            )
        )
    }

    @Test
    fun `isPlaylistDownloading detects active batch for matching playlist title`() {
        val tasks = listOf(
            DownloadTaskSnapshot("1", "Song 1", TrackStatus.COMPLETED, 100f, "", playlistTitle = "Synthwave"),
            DownloadTaskSnapshot("2", "Song 2", TrackStatus.DOWNLOADING, 45f, "2.1 MB/s", playlistTitle = "Synthwave")
        )
        assertTrue(SearchQueryClassifier.isPlaylistDownloading("Synthwave", tasks))
        assertFalse(SearchQueryClassifier.isPlaylistDownloading("Other Playlist", tasks))
    }
}
