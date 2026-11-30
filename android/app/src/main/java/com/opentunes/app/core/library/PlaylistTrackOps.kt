package com.opentunes.app.core.library

import com.opentunes.app.core.download.DownloadManager
import com.opentunes.app.core.models.DownloadTask
import com.opentunes.app.core.models.TrackMetadata
import com.opentunes.app.core.models.TrackStatus
import com.opentunes.app.service.MusicPlayerManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Bridges playlist 3-dot track actions (download and non-downloaded deletion) to stores
 * without altering [LibraryRepository] or [DownloadManager].
 */
object PlaylistTrackOps {

    /**
     * Returns true if [status] represents an active or queued download lifecycle stage.
     */
    fun isActiveDownloadStatus(status: TrackStatus): Boolean {
        return status == TrackStatus.QUEUED ||
            status == TrackStatus.MATCHING ||
            status == TrackStatus.DOWNLOADING ||
            status == TrackStatus.CONVERTING ||
            status == TrackStatus.TAGGING
    }

    /**
     * Returns true if [track] exists on disk or matches an already-downloaded library entry.
     */
    fun isTrackDownloaded(track: TrackMetadata): Boolean {
        val src = track.sourceUrl?.trim()
        val isLocalFile = !src.isNullOrBlank() &&
            !src.startsWith("http://", ignoreCase = true) &&
            !src.startsWith("https://", ignoreCase = true) &&
            File(src).let { it.exists() && it.isFile }
        return isLocalFile || LibraryRepository.findLocalMatch(track) != null
    }

    /**
     * Returns true if any task in [tasks] matching [track] is currently queued or downloading.
     */
    fun isTrackDownloading(track: TrackMetadata, tasks: List<DownloadTask>): Boolean {
        return tasks.any { task ->
            isActiveDownloadStatus(task.status.value) &&
                PlaylistCatalogLogic.sameTrackIdentity(task.track, track)
        }
    }

    /**
     * Enqueues [track] for offline download (into [playlistName] subfolder when provided)
     * if it is not already downloaded or actively downloading.
     */
    fun downloadPlaylistTrack(track: TrackMetadata, playlistName: String?): Boolean {
        if (isTrackDownloaded(track)) return false
        if (isTrackDownloading(track, DownloadManager.tasks.value)) return false

        val cleanPlaylist = playlistName?.trim()?.takeIf { it.isNotEmpty() }
        var nextIndex = 1
        var totalForNaming = 1
        if (cleanPlaylist != null) {
            val existingCustom = UserPlaylistStore.playlists.value
                .firstOrNull { it.name.equals(cleanPlaylist, ignoreCase = true) }
            if (existingCustom != null) {
                UserPlaylistStore.addTrackToPlaylists(track, listOf(cleanPlaylist))
            }
            val highestSeq = LibraryRepository.tracks.value
                .asSequence()
                .mapNotNull { it.sourceUrl }
                .filter { path -> File(path).parentFile?.name?.equals(cleanPlaylist, ignoreCase = true) == true }
                .mapNotNull { path ->
                    Regex("^(\\d+)").find(File(path).nameWithoutExtension)?.groupValues?.get(1)?.toIntOrNull()
                }
                .maxOrNull() ?: 0
            val folderCount = LibraryRepository.tracks.value.count {
                it.sourceUrl?.let { path -> File(path).parentFile?.name?.equals(cleanPlaylist, ignoreCase = true) } == true
            }
            nextIndex = maxOf(highestSeq + 1, folderCount + 1)
            totalForNaming = maxOf(nextIndex, existingCustom?.tracks?.size ?: 0)
        }
        DownloadManager.enqueue(
            track = track,
            playlistTitle = cleanPlaylist.orEmpty(),
            index = nextIndex,
            total = totalForNaming
        )
        return true
    }

    /**
     * Removes a non-downloaded [track] from [playlistName], cleans its ordering key, cancels
     * matching active or paused playlist downloads, and prunes global recents/queue if orphaned.
     */
    suspend fun deleteNonDownloadedTrackFromPlaylist(
        playlistName: String,
        track: TrackMetadata
    ): Boolean = withContext(Dispatchers.IO) {
        val cleanPlaylist = playlistName.trim()
        if (cleanPlaylist.isEmpty()) return@withContext false

        val removed = UserPlaylistStore.removeTrackFromPlaylist(cleanPlaylist, track)
        if (!removed) return@withContext false

        val identityKey = PlaylistOrderLogic.trackIdentityKey(track)
        PlaylistOrderStore.removeFromPlaylistOrder(cleanPlaylist, identityKey)
        track.sourceId?.trim()?.takeIf { it.isNotEmpty() && it != identityKey }?.let { sid ->
            PlaylistOrderStore.removeFromPlaylistOrder(cleanPlaylist, sid)
        }

        val remainingPlaylistsTracks = UserPlaylistStore.playlists.value
            .filterNot { it.name.equals(cleanPlaylist, ignoreCase = true) }
            .flatMap { it.tracks }
        val isOrphaned = PlaylistTrackMenuLogic.shouldRemoveFromGlobalRecentsAndQueue(
            deletedTrack = track,
            remainingPlaylistsTracks = remainingPlaylistsTracks,
            libraryTracks = LibraryRepository.tracks.value
        )

        DownloadManager.tasks.value
            .filter { task ->
                val status = task.status.value
                (isActiveDownloadStatus(status) || status == TrackStatus.PAUSED) &&
                    PlaylistCatalogLogic.sameTrackIdentity(task.track, track) &&
                    (task.playlistTitle.equals(cleanPlaylist, ignoreCase = true) ||
                        (isOrphaned && task.playlistTitle.isBlank()))
            }
            .forEach { DownloadManager.cancelTask(it.id) }

        if (isOrphaned) {
            RecentlyPlayedManager.removeTracksAndAwait(listOf(track))
            MusicPlayerManager.removeTracksFromQueue(listOf(track))
        }

        true
    }
}
