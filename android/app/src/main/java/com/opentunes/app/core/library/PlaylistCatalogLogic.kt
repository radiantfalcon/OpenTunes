package com.opentunes.app.core.library

import androidx.compose.runtime.Immutable
import com.opentunes.app.core.models.TrackMetadata
import java.io.File

@Immutable
data class UserPlaylistRecord(
    val name: String,
    val tracks: List<TrackMetadata> = emptyList(),
    val createdAtMs: Long = 0L
)

@Immutable
data class ResolvedPlaylist(
    val name: String,
    val tracks: List<TrackMetadata>,
    val coverUrls: List<String>,
    val isCustomPlaylist: Boolean,
    val hasFolderTracks: Boolean
)

data class AddAndDownloadPlan(
    val customPlaylistTargets: List<String>,
    val downloadPlaylistFolder: String
)

object PlaylistCatalogLogic {

    private val TOPIC_SUFFIX_REGEX = Regex("\\s*-\\s*topic$", RegexOption.IGNORE_CASE)
    private val BRACKET_NOISE_REGEX = Regex(
        "\\s*[(\\[](?:official|lyrics|audio|video|hd|4k|feat\\.?|ft\\.?).*?[)\\]]",
        RegexOption.IGNORE_CASE
    )
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    class LibraryLookupIndex internal constructor(
        private val bySourceUrl: Map<String, TrackMetadata>,
        private val byYoutubeId: Map<String, TrackMetadata>,
        private val bySignature: Map<String, TrackMetadata>
    ) {
        fun hasSourcePath(path: String): Boolean = bySourceUrl.containsKey(path.trim())

        fun findMatch(track: TrackMetadata): TrackMetadata? {
            val src = track.sourceUrl?.trim()
            if (!src.isNullOrBlank()) {
                bySourceUrl[src]?.let { return it }
            }
            val yt = track.youtubeId?.trim()
            if (!yt.isNullOrBlank()) {
                byYoutubeId[yt]?.let { return it }
            }
            val sid = track.sourceId?.trim()
            if (!sid.isNullOrBlank()) {
                byYoutubeId[sid]?.let { return it }
            }
            for (sig in trackNormalizedSignatures(track)) {
                bySignature[sig]?.let { return it }
            }
            return null
        }
    }

    fun buildLibraryIndex(libraryTracks: List<TrackMetadata>): LibraryLookupIndex {
        if (libraryTracks.isEmpty()) {
            return LibraryLookupIndex(emptyMap(), emptyMap(), emptyMap())
        }
        val bySrc = HashMap<String, TrackMetadata>(libraryTracks.size * 2)
        val byYt = HashMap<String, TrackMetadata>(libraryTracks.size * 2)
        val bySig = HashMap<String, TrackMetadata>(libraryTracks.size * 3)
        for (t in libraryTracks) {
            val src = t.sourceUrl?.trim()
            if (!src.isNullOrBlank()) bySrc.putIfAbsent(src, t)
            val yt = t.youtubeId?.trim()
            if (!yt.isNullOrBlank()) byYt.putIfAbsent(yt, t)
            val sid = t.sourceId?.trim()
            if (!sid.isNullOrBlank()) byYt.putIfAbsent(sid, t)
            for (sig in trackNormalizedSignatures(t)) {
                bySig.putIfAbsent(sig, t)
            }
        }
        return LibraryLookupIndex(bySrc, byYt, bySig)
    }

    fun normalizeMatchToken(raw: String): String {
        return raw.lowercase()
            .replace(TOPIC_SUFFIX_REGEX, "")
            .replace(BRACKET_NOISE_REGEX, "")
            .replace(NON_ALNUM_REGEX, " ")
            .trim()
    }

    fun trackNormalizedSignature(track: TrackMetadata): String {
        return "${normalizeMatchToken(track.title)}::${normalizeMatchToken(track.primaryArtist)}"
    }

    fun trackNormalizedSignatures(track: TrackMetadata): List<String> {
        val normTitle = normalizeMatchToken(track.title)
        if (normTitle.isBlank()) return emptyList()
        val artistTokens = LinkedHashSet<String>(3)
        normalizeMatchToken(track.primaryArtist).takeIf { it.isNotBlank() }?.let { artistTokens.add(it) }
        normalizeMatchToken(track.artistStr).takeIf { it.isNotBlank() }?.let { artistTokens.add(it) }
        val firstSegment = track.primaryArtist.substringBefore(',').substringBefore(';').trim()
        normalizeMatchToken(firstSegment).takeIf { it.isNotBlank() }?.let { artistTokens.add(it) }
        if (artistTokens.isEmpty()) return emptyList()
        return artistTokens.map { "$normTitle::$it" }
    }

    fun sameTrackIdentity(a: TrackMetadata, b: TrackMetadata): Boolean {
        val aSrc = a.sourceUrl?.trim()?.takeIf { it.isNotEmpty() }
        val bSrc = b.sourceUrl?.trim()?.takeIf { it.isNotEmpty() }
        if (aSrc != null && bSrc != null && aSrc == bSrc) return true

        val aYt = a.youtubeId?.trim()?.takeIf { it.isNotEmpty() }
        val bYt = b.youtubeId?.trim()?.takeIf { it.isNotEmpty() }
        if (aYt != null && bYt != null && aYt == bYt) return true

        val aId = a.sourceId?.trim()?.takeIf { it.isNotEmpty() }
        val bId = b.sourceId?.trim()?.takeIf { it.isNotEmpty() }
        if (aId != null && bId != null && aId == bId) return true
        if (aYt != null && bId != null && aYt == bId) return true
        if (bYt != null && aId != null && bYt == aId) return true

        val aSigs = trackNormalizedSignatures(a)
        if (aSigs.isEmpty()) return false
        val bSigs = trackNormalizedSignatures(b)
        return aSigs.any { it in bSigs }
    }

    fun findLocalOfflineMatch(
        track: TrackMetadata,
        libraryTracks: List<TrackMetadata>
    ): TrackMetadata? {
        if (libraryTracks.isEmpty()) return null
        val src = track.sourceUrl?.trim()
        if (!src.isNullOrBlank()) {
            libraryTracks.firstOrNull { it.sourceUrl == src }?.let { return it }
        }
        val yt = track.youtubeId?.trim()
        if (!yt.isNullOrBlank()) {
            libraryTracks.firstOrNull { it.youtubeId == yt || it.sourceId == yt }?.let { return it }
        }
        val sigs = trackNormalizedSignatures(track)
        if (sigs.isNotEmpty()) {
            libraryTracks.firstOrNull { candidate ->
                val candidateSigs = trackNormalizedSignatures(candidate)
                sigs.any { it in candidateSigs }
            }?.let { return it }
        }
        return null
    }

    fun validatePlaylistTitle(raw: String, existingNames: Collection<String>): String? {
        val trimmed = raw.trim().replace(MULTI_SPACE_REGEX, " ")
        if (trimmed.isEmpty()) return null
        val duplicate = existingNames.any { it.equals(trimmed, ignoreCase = true) }
        return if (duplicate) null else trimmed
    }

    fun resolveAddAndDownloadPlan(
        selectedPlaylists: List<String>,
        folderPlaylistNames: Set<String>
    ): AddAndDownloadPlan {
        val clean = selectedPlaylists
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }

        if (clean.isEmpty()) {
            // Required fallback: download directly into All Downloaded Songs root directory
            return AddAndDownloadPlan(
                customPlaylistTargets = emptyList(),
                downloadPlaylistFolder = ""
            )
        }

        if (clean.size == 1) {
            val only = clean.first()
            val matchedFolder = folderPlaylistNames.firstOrNull { it.equals(only, ignoreCase = true) }
            return AddAndDownloadPlan(
                customPlaylistTargets = listOf(matchedFolder ?: only),
                downloadPlaylistFolder = matchedFolder ?: only
            )
        }

        // Multiple playlists selected: link via UserPlaylistStore in all of them and download once to root
        return AddAndDownloadPlan(
            customPlaylistTargets = clean,
            downloadPlaylistFolder = ""
        )
    }

    fun mergePlaylists(
        downloadedTracks: List<TrackMetadata>,
        baseOutputDir: String,
        userPlaylists: List<UserPlaylistRecord>,
        applyOrder: (playlistName: String, tracks: List<TrackMetadata>) -> List<TrackMetadata>
    ): Map<String, ResolvedPlaylist> {
        val normalizedBase = baseOutputDir.trimEnd('/', '\\')
        val folderGroups = linkedMapOf<String, MutableList<TrackMetadata>>()

        for (t in downloadedTracks) {
            val path = t.sourceUrl ?: continue
            val f = File(path)
            val parent = f.parentFile ?: continue
            val parentPath = parent.absolutePath.trimEnd('/', '\\')
            if (!parentPath.equals(normalizedBase, ignoreCase = true) && parent.name.isNotBlank()) {
                folderGroups.getOrPut(parent.name) { mutableListOf() }.add(t)
            }
        }

        val libraryIndex = if (userPlaylists.isNotEmpty() && downloadedTracks.isNotEmpty()) {
            buildLibraryIndex(downloadedTracks)
        } else {
            null
        }

        val combinedKeys = linkedMapOf<String, String>() // lower -> displayName
        userPlaylists.forEach { combinedKeys.putIfAbsent(it.name.lowercase(), it.name) }
        folderGroups.keys.forEach { combinedKeys.putIfAbsent(it.lowercase(), it) }

        val result = linkedMapOf<String, ResolvedPlaylist>()
        for ((lowerKey, displayName) in combinedKeys) {
            val folderTracks = folderGroups.entries
                .firstOrNull { it.key.equals(lowerKey, ignoreCase = true) }
                ?.value
                .orEmpty()
            val customRecord = userPlaylists.firstOrNull { it.name.equals(lowerKey, ignoreCase = true) }

            val seenSrc = HashSet<String>(folderTracks.size + (customRecord?.tracks?.size ?: 0))
            val seenYt = HashSet<String>(folderTracks.size)
            val seenSid = HashSet<String>(folderTracks.size)
            val seenSig = HashSet<String>(folderTracks.size + (customRecord?.tracks?.size ?: 0))
            val mergedTracks = ArrayList<TrackMetadata>(folderTracks.size + (customRecord?.tracks?.size ?: 0))

            fun tryAddTrack(candidate: TrackMetadata) {
                val src = candidate.sourceUrl?.trim()?.takeIf { it.isNotEmpty() }
                val yt = candidate.youtubeId?.trim()?.takeIf { it.isNotEmpty() }
                val sid = candidate.sourceId?.trim()?.takeIf { it.isNotEmpty() }
                val sigs = trackNormalizedSignatures(candidate)

                if (src != null && src in seenSrc) return
                if (yt != null && (yt in seenYt || yt in seenSid)) return
                if (sid != null && (sid in seenSid || sid in seenYt)) return
                if (sigs.any { it in seenSig }) return

                if (src != null) seenSrc.add(src)
                if (yt != null) seenYt.add(yt)
                if (sid != null) seenSid.add(sid)
                sigs.forEach { seenSig.add(it) }
                mergedTracks.add(candidate)
            }

            for (ft in folderTracks) {
                tryAddTrack(ft)
            }
            if (customRecord != null) {
                for (ct in customRecord.tracks) {
                    val upgraded = libraryIndex?.findMatch(ct)?.let { local ->
                        local.copy(
                            coverUrl = local.coverUrl ?: ct.coverUrl,
                            youtubeId = local.youtubeId ?: ct.youtubeId,
                            youtubeUrl = local.youtubeUrl ?: ct.youtubeUrl
                        )
                    } ?: ct
                    tryAddTrack(upgraded)
                }
            }

            val orderedTracks = if (mergedTracks.isEmpty()) {
                emptyList()
            } else {
                applyOrder(displayName, mergedTracks)
            }

            val isCustom = customRecord != null
            val hasFolder = folderTracks.isNotEmpty()
            // Skip pure folder playlists whose tracks were all removed/excluded
            if (orderedTracks.isEmpty() && !isCustom) continue

            val covers = orderedTracks.mapNotNull { it.coverUrl }
                .filter { it.isNotBlank() }
                .distinct()
                .take(4)

            result[displayName] = ResolvedPlaylist(
                name = displayName,
                tracks = orderedTracks,
                coverUrls = covers,
                isCustomPlaylist = isCustom,
                hasFolderTracks = hasFolder
            )
        }
        return result
    }
}
