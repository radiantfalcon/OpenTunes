package com.opentunes.app.core.library

import com.opentunes.app.core.lyrics.LrcParser
import com.opentunes.app.core.models.TrackMetadata
import java.io.File

data class PlaylistDeletionPlan(
    val playlistName: String,
    val downloadedTracksInPlaylist: List<TrackMetadata>,
    val tracksToDeleteFromDisk: List<TrackMetadata>,
    val sharedDownloadedTracksKept: List<TrackMetadata>,
    val streamOnlyTracksToCheckOrphan: List<TrackMetadata>,
    val orphanTracksToRemoveFromRecentsAndQueue: List<TrackMetadata>
)

object PlaylistDeletionLogic {

    fun buildPlan(
        playlistName: String,
        allPlaylists: Map<String, ResolvedPlaylist>,
        allLibraryTracks: List<TrackMetadata>,
        deleteDownloadedFiles: Boolean
    ): PlaylistDeletionPlan {
        val targetEntry = allPlaylists[playlistName]?.let { playlistName to it }
            ?: allPlaylists.entries
                .firstOrNull { it.key.equals(playlistName, ignoreCase = true) }
                ?.let { it.key to it.value }
        val resolvedName = targetEntry?.second?.name ?: targetEntry?.first ?: playlistName
        val targetTracks = targetEntry?.second?.tracks.orEmpty()

        val otherTracks = allPlaylists.entries
            .filterNot {
                it.key.equals(playlistName, ignoreCase = true) ||
                    it.value.name.equals(playlistName, ignoreCase = true)
            }
            .flatMap { it.value.tracks }

        val libraryIndex = PlaylistCatalogLogic.buildLibraryIndex(allLibraryTracks)
        val libraryPaths = allLibraryTracks
            .mapNotNull { it.sourceUrl?.trim()?.takeIf { url -> url.isNotEmpty() } }
            .toSet()

        val downloadedTracksInPlaylist = mutableListOf<TrackMetadata>()
        val streamOnlyTracksToCheckOrphan = mutableListOf<TrackMetadata>()

        for (track in targetTracks) {
            val localTrack = resolveLocalTrack(track, allLibraryTracks, libraryPaths, libraryIndex)
            if (localTrack != null) {
                downloadedTracksInPlaylist.add(localTrack)
            } else {
                streamOnlyTracksToCheckOrphan.add(track)
            }
        }

        val sharedInOther = mutableListOf<TrackMetadata>()
        val unsharedDownloaded = mutableListOf<TrackMetadata>()
        for (downloaded in downloadedTracksInPlaylist) {
            val isShared = otherTracks.any { other -> PlaylistCatalogLogic.sameTrackIdentity(downloaded, other) }
            if (isShared) {
                sharedInOther.add(downloaded)
            } else {
                unsharedDownloaded.add(downloaded)
            }
        }

        val tracksToDeleteFromDisk = if (deleteDownloadedFiles) unsharedDownloaded else emptyList()
        val sharedDownloadedTracksKept = if (deleteDownloadedFiles) sharedInOther else emptyList()

        val deletedPaths = tracksToDeleteFromDisk
            .mapNotNull { it.sourceUrl?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .toSet()
        val remainingLibraryTracks = allLibraryTracks.filterNot { lib ->
            val src = lib.sourceUrl?.trim()
            (!src.isNullOrEmpty() && src in deletedPaths) ||
                tracksToDeleteFromDisk.any { deleted -> PlaylistCatalogLogic.sameTrackIdentity(deleted, lib) }
        }

        val orphanStreamTracks = streamOnlyTracksToCheckOrphan.filter { streamTrack ->
            otherTracks.none { PlaylistCatalogLogic.sameTrackIdentity(streamTrack, it) } &&
                remainingLibraryTracks.none { PlaylistCatalogLogic.sameTrackIdentity(streamTrack, it) }
        }

        val orphanTracks = (tracksToDeleteFromDisk + orphanStreamTracks).distinctBy { candidate ->
            candidate.sourceUrl?.trim()?.takeIf { it.isNotEmpty() }
                ?: candidate.youtubeId?.trim()?.takeIf { it.isNotEmpty() }
                ?: candidate.sourceId?.trim()?.takeIf { it.isNotEmpty() }
                ?: PlaylistCatalogLogic.trackNormalizedSignature(candidate)
        }

        return PlaylistDeletionPlan(
            playlistName = resolvedName,
            downloadedTracksInPlaylist = downloadedTracksInPlaylist,
            tracksToDeleteFromDisk = tracksToDeleteFromDisk,
            sharedDownloadedTracksKept = sharedDownloadedTracksKept,
            streamOnlyTracksToCheckOrphan = streamOnlyTracksToCheckOrphan,
            orphanTracksToRemoveFromRecentsAndQueue = orphanTracks
        )
    }

    private fun resolveLocalTrack(
        track: TrackMetadata,
        allLibraryTracks: List<TrackMetadata>,
        libraryPaths: Set<String>,
        libraryIndex: PlaylistCatalogLogic.LibraryLookupIndex
    ): TrackMetadata? {
        val src = track.sourceUrl?.trim()
        if (!src.isNullOrEmpty() && (src.startsWith("/") || src in libraryPaths)) {
            return allLibraryTracks.firstOrNull { it.sourceUrl == src } ?: track
        }
        val matched = libraryIndex.findMatch(track) ?: return null
        val matchedSrc = matched.sourceUrl?.trim()
        if (!matchedSrc.isNullOrEmpty() && (matchedSrc.startsWith("/") || matchedSrc in libraryPaths)) {
            return matched
        }
        return null
    }

    fun lrcPathsForAudioFile(audioPath: String): List<String> {
        val clean = audioPath.trim()
        if (clean.isEmpty()) return emptyList()
        val audioFile = File(clean)
        val stem = audioFile.nameWithoutExtension
        if (stem.isBlank()) return emptyList()
        val parent = audioFile.parentFile
        val primary = if (parent != null) {
            File(parent, "$stem.lrc").path
        } else {
            "$stem.lrc"
        }
        val resolved = LrcParser.resolveLocalLrcFile(audioFile)?.path
        return listOfNotNull(primary, resolved).distinct()
    }

    fun countRemovedAudioTracks(
        plannedPaths: Collection<String>,
        currentlyExistingPaths: Set<String>,
        directlyDeletedCount: Int,
        confirmedSystemDeletedPaths: Set<String>
    ): Int {
        if (plannedPaths.isEmpty()) return directlyDeletedCount
        val confirmedRemoved = confirmedSystemDeletedPaths.count { path ->
            path !in currentlyExistingPaths
        }
        return (directlyDeletedCount + confirmedRemoved).coerceAtMost(plannedPaths.size)
    }
}
