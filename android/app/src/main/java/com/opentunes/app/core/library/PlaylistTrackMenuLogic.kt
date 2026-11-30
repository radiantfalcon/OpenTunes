package com.opentunes.app.core.library

import com.opentunes.app.core.models.TrackMetadata

/**
 * Menu actions supported by [TrackActionSheet].
 */
enum class PlaylistSongMenuAction {
    PLAY_NEXT,
    ADD_TO_QUEUE,
    DOWNLOAD,
    REMOVE_FROM_PLAYLIST,
    DELETE
}

/**
 * Inputs evaluated by [PlaylistTrackMenuLogic] to resolve visible track menu items.
 */
data class PlaylistTrackMenuInput(
    val inPlaylistContext: Boolean,
    val isDownloaded: Boolean,
    val isDownloadActive: Boolean,
    val allowDeleteOutsidePlaylist: Boolean = true
)

/**
 * Resolved menu row state including whether the action is interactive or actively running.
 */
data class PlaylistTrackMenuItem(
    val action: PlaylistSongMenuAction,
    val enabled: Boolean = true,
    val isInProgress: Boolean = false
)

/**
 * Pure Kotlin state-to-action resolver for the playlist and track 3-dot menu.
 */
object PlaylistTrackMenuLogic {

    /**
     * Resolves ordered [PlaylistTrackMenuItem] entries for the given track context.
     *
     * Inside a playlist context, [PlaylistSongMenuAction.DELETE] is always exposed (even for
     * non-downloaded tracks when [PlaylistTrackMenuInput.allowDeleteOutsidePlaylist] was computed
     * from local file existence) while non-playlist feeds continue respecting [allowDeleteOutsidePlaylist].
     */
    fun resolveMenuItems(input: PlaylistTrackMenuInput): List<PlaylistTrackMenuItem> {
        val items = ArrayList<PlaylistTrackMenuItem>(5)
        items += PlaylistTrackMenuItem(PlaylistSongMenuAction.PLAY_NEXT)
        items += PlaylistTrackMenuItem(PlaylistSongMenuAction.ADD_TO_QUEUE)

        if (!input.isDownloaded) {
            items += PlaylistTrackMenuItem(
                action = PlaylistSongMenuAction.DOWNLOAD,
                enabled = !input.isDownloadActive,
                isInProgress = input.isDownloadActive
            )
        }

        if (input.inPlaylistContext) {
            items += PlaylistTrackMenuItem(PlaylistSongMenuAction.REMOVE_FROM_PLAYLIST)
        }

        if (input.inPlaylistContext || (input.isDownloaded && input.allowDeleteOutsidePlaylist)) {
            items += PlaylistTrackMenuItem(PlaylistSongMenuAction.DELETE)
        }

        return items
    }

    /**
     * Convenience wrapper returning just the ordered [PlaylistSongMenuAction] list.
     */
    fun resolveMenuActions(input: PlaylistTrackMenuInput): List<PlaylistSongMenuAction> {
        return resolveMenuItems(input).map { it.action }
    }

    /**
     * Returns true when deleting a non-downloaded track leaves it absent from all other custom
     * playlists and absent from the downloaded offline library.
     */
    fun shouldRemoveFromGlobalRecentsAndQueue(
        deletedTrack: TrackMetadata,
        remainingPlaylistsTracks: Collection<TrackMetadata>,
        libraryTracks: Collection<TrackMetadata>
    ): Boolean {
        if (remainingPlaylistsTracks.any { PlaylistCatalogLogic.sameTrackIdentity(it, deletedTrack) }) {
            return false
        }
        val libraryList = libraryTracks as? List<TrackMetadata> ?: libraryTracks.toList()
        if (PlaylistCatalogLogic.findLocalOfflineMatch(deletedTrack, libraryList) != null) {
            return false
        }
        return libraryList.none { PlaylistCatalogLogic.sameTrackIdentity(it, deletedTrack) }
    }
}
