package com.opentunes.app.core.library

import android.content.Context
import android.content.SharedPreferences
import com.opentunes.app.core.config.AppConfig
import com.opentunes.app.core.models.TrackMetadata
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object RecentlyPlayedManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var prefs: SharedPreferences? = null

    private val _recentTracks = MutableStateFlow<List<TrackMetadata>>(emptyList())
    val recentTracks = _recentTracks.asStateFlow()

    private val _playStats = MutableStateFlow<Map<String, PlayStatEntry>>(emptyMap())
    val playStats = _playStats.asStateFlow()

    private val _recentPlaylists = MutableStateFlow<List<PlayedPlaylistEntry>>(emptyList())
    val recentPlaylists = _recentPlaylists.asStateFlow()

    private const val PREFS_NAME = "opentunes_recent_played"
    private const val KEY_RECENT = "recent_tracks_json"
    private const val KEY_PLAY_STATS = "track_play_stats_json"
    private const val KEY_RECENT_PLAYLISTS = "recent_playlists_json"
    private const val MAX_RECENT = 25

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        scope.launch {
            mutex.withLock {
                loadAll()
            }
        }
    }

    fun recordPlayed(track: TrackMetadata, playlistName: String? = null) {
        scope.launch {
            mutex.withLock {
                var toRecord = track
                if (toRecord.coverUrl.isNullOrBlank()) {
                    val match = LibraryRepository.tracks.value.find {
                        (!it.sourceUrl.isNullOrBlank() && it.sourceUrl == track.sourceUrl) ||
                            it.title.equals(track.title, ignoreCase = true)
                    }
                    if (!match?.coverUrl.isNullOrBlank()) {
                        toRecord = toRecord.copy(coverUrl = match?.coverUrl)
                    }
                }

                val now = System.currentTimeMillis()
                val current = _recentTracks.value.toMutableList()
                current.removeAll { sameTrack(it, toRecord) }
                current.add(0, toRecord)
                val trimmed = current.take(MAX_RECENT)
                _recentTracks.value = trimmed
                saveRecent(trimmed)

                val nextStats = PlayStatsLogic.recordTrackPlay(_playStats.value, toRecord, nowMs = now)
                _playStats.value = nextStats
                savePlayStats(nextStats)

                val resolvedPlaylist = playlistName?.takeIf { it.isNotBlank() } ?: inferPlaylistFromPath(toRecord)
                if (!resolvedPlaylist.isNullOrBlank()) {
                    val nextPlaylists = PlayStatsLogic.recordPlaylistPlay(
                        current = _recentPlaylists.value,
                        playlistName = resolvedPlaylist,
                        coverUrl = toRecord.coverUrl,
                        nowMs = now
                    )
                    _recentPlaylists.value = nextPlaylists
                    saveRecentPlaylists(nextPlaylists)
                }
            }
        }
    }

    fun updateTrackPath(oldPath: String, updatedTrack: TrackMetadata) {
        scope.launch {
            mutex.withLock {
                var changed = false
                val updated = _recentTracks.value.map { entry ->
                    if (entry.sourceUrl == oldPath) {
                        changed = true
                        updatedTrack
                    } else {
                        entry
                    }
                }
                if (changed) {
                    _recentTracks.value = updated
                    saveRecent(updated)
                }

                val existingStat = _playStats.value[oldPath]
                if (existingStat != null) {
                    val nextKey = PlayStatsLogic.trackKey(updatedTrack)
                    val nextMap = _playStats.value.toMutableMap()
                    nextMap.remove(oldPath)
                    nextMap[nextKey] = existingStat.copy(trackKey = nextKey, lastTrack = updatedTrack)
                    _playStats.value = nextMap
                    savePlayStats(nextMap)
                }
            }
        }
    }

    fun removeTrack(track: TrackMetadata) {
        removeTracks(listOf(track))
    }

    fun removeTracks(tracks: Collection<TrackMetadata>) {
        if (tracks.isEmpty()) return
        val targets = tracks.toList()
        scope.launch {
            removeTracksInternal(targets)
        }
    }

    suspend fun removeTracksAndAwait(tracks: Collection<TrackMetadata>) {
        if (tracks.isEmpty()) return
        removeTracksInternal(tracks.toList())
    }

    fun removePlaylist(playlistName: String) {
        val clean = playlistName.trim()
        if (clean.isEmpty()) return
        scope.launch {
            removePlaylistInternal(clean)
        }
    }

    suspend fun removePlaylistAndAwait(playlistName: String) {
        val clean = playlistName.trim()
        if (clean.isEmpty()) return
        removePlaylistInternal(clean)
    }

    private suspend fun removeTracksInternal(targets: List<TrackMetadata>) {
        mutex.withLock {
            val current = _recentTracks.value.toMutableList()
            val removedRecent = current.removeAll { entry ->
                targets.any { target -> sameTrackIdentity(entry, target) }
            }
            if (removedRecent) {
                _recentTracks.value = current
                saveRecent(current)
            }

            val targetStatKeys = targets.map { PlayStatsLogic.trackKey(it) }.toSet()
            val currentStats = _playStats.value
            val filteredStats = currentStats.filterNot { (statKey, entry) ->
                statKey in targetStatKeys ||
                    targets.any { target -> sameTrackIdentity(entry.lastTrack, target) }
            }
            if (filteredStats.size != currentStats.size) {
                _playStats.value = filteredStats
                savePlayStats(filteredStats)
            }
        }
    }

    private suspend fun removePlaylistInternal(clean: String) {
        mutex.withLock {
            val current = _recentPlaylists.value
            val filtered = current.filterNot { it.name.equals(clean, ignoreCase = true) }
            if (filtered.size != current.size) {
                _recentPlaylists.value = filtered
                saveRecentPlaylists(filtered)
            }
        }
    }

    private fun sameTrackIdentity(a: TrackMetadata, b: TrackMetadata): Boolean {
        return sameTrack(a, b) || PlaylistCatalogLogic.sameTrackIdentity(a, b)
    }

    private fun inferPlaylistFromPath(track: TrackMetadata): String? {
        val path = track.sourceUrl ?: return null
        return try {
            val baseDir = File(AppConfig.options.value.outputDir).canonicalFile
            val parent = File(path).canonicalFile.parentFile ?: return null
            if (parent.parentFile?.canonicalFile == baseDir &&
                !parent.absolutePath.equals(baseDir.absolutePath, ignoreCase = true)
            ) {
                parent.name
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun sameTrack(a: TrackMetadata, b: TrackMetadata): Boolean {
        val urlMatch = !a.sourceUrl.isNullOrBlank() && a.sourceUrl == b.sourceUrl
        val idMatch = !a.sourceId.isNullOrBlank() && a.sourceId == b.sourceId
        val titleArtistMatch = a.title.equals(b.title, ignoreCase = true) &&
            a.primaryArtist.equals(b.primaryArtist, ignoreCase = true)
        return urlMatch || idMatch || titleArtistMatch
    }

    private fun loadAll() {
        val p = prefs ?: return
        p.getString(KEY_RECENT, null)?.let { raw ->
            try {
                val arr = JSONArray(raw)
                val list = mutableListOf<TrackMetadata>()
                for (i in 0 until arr.length()) {
                    list.add(trackFromJson(arr.getJSONObject(i)))
                }
                _recentTracks.value = list
            } catch (_: Exception) {}
        }

        p.getString(KEY_PLAY_STATS, null)?.let { raw ->
            try {
                val obj = JSONObject(raw)
                val map = linkedMapOf<String, PlayStatEntry>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val item = obj.optJSONObject(key) ?: continue
                    val count = item.optInt("count", 0)
                    val lastAt = item.optLong("lastPlayedAtMs", 0L)
                    val trackObj = item.optJSONObject("track") ?: continue
                    if (count > 0) {
                        map[key] = PlayStatEntry(key, count, lastAt, trackFromJson(trackObj))
                    }
                }
                _playStats.value = map
            } catch (_: Exception) {}
        }

        p.getString(KEY_RECENT_PLAYLISTS, null)?.let { raw ->
            try {
                val arr = JSONArray(raw)
                val playlists = mutableListOf<PlayedPlaylistEntry>()
                for (i in 0 until arr.length()) {
                    val item = arr.getJSONObject(i)
                    val name = item.optString("name")
                    if (name.isNotBlank()) {
                        playlists.add(
                            PlayedPlaylistEntry(
                                name = name,
                                coverUrl = item.optString("coverUrl").takeIf { it.isNotBlank() },
                                lastPlayedAtMs = item.optLong("lastPlayedAtMs", 0L)
                            )
                        )
                    }
                }
                _recentPlaylists.value = playlists
            } catch (_: Exception) {}
        }
    }

    private fun saveRecent(list: List<TrackMetadata>) {
        val p = prefs ?: return
        try {
            val arr = JSONArray()
            for (t in list) arr.put(trackToJson(t))
            p.edit().putString(KEY_RECENT, arr.toString()).apply()
        } catch (_: Exception) {}
    }

    private fun savePlayStats(stats: Map<String, PlayStatEntry>) {
        val p = prefs ?: return
        try {
            val root = JSONObject()
            for ((key, entry) in stats) {
                root.put(
                    key,
                    JSONObject().apply {
                        put("count", entry.count)
                        put("lastPlayedAtMs", entry.lastPlayedAtMs)
                        put("track", trackToJson(entry.lastTrack))
                    }
                )
            }
            p.edit().putString(KEY_PLAY_STATS, root.toString()).apply()
        } catch (_: Exception) {}
    }

    private fun saveRecentPlaylists(list: List<PlayedPlaylistEntry>) {
        val p = prefs ?: return
        try {
            val arr = JSONArray()
            for (item in list) {
                arr.put(
                    JSONObject().apply {
                        put("name", item.name)
                        put("coverUrl", item.coverUrl ?: "")
                        put("lastPlayedAtMs", item.lastPlayedAtMs)
                    }
                )
            }
            p.edit().putString(KEY_RECENT_PLAYLISTS, arr.toString()).apply()
        } catch (_: Exception) {}
    }

    private fun trackFromJson(obj: JSONObject): TrackMetadata {
        val artistsArr = obj.optJSONArray("artists")
        val artists = mutableListOf<String>()
        if (artistsArr != null) {
            for (j in 0 until artistsArr.length()) {
                artists.add(artistsArr.getString(j))
            }
        }
        return TrackMetadata(
            title = obj.optString("title", "Unknown"),
            artists = if (artists.isNotEmpty()) artists else listOf(obj.optString("artist", "Unknown")),
            album = obj.optString("album", "OpenTunes"),
            albumArtist = obj.optString("albumArtist", "Unknown"),
            durationSeconds = obj.optDouble("duration", 0.0),
            sourceUrl = obj.optString("sourceUrl").takeIf { it.isNotBlank() },
            sourceId = obj.optString("sourceId").takeIf { it.isNotBlank() },
            coverUrl = obj.optString("coverUrl").takeIf { it.isNotBlank() },
            sourceProvider = obj.optString("sourceProvider", "local"),
            youtubeId = obj.optString("youtubeId").takeIf { it.isNotBlank() },
            youtubeUrl = obj.optString("youtubeUrl").takeIf { it.isNotBlank() }
        )
    }

    private fun trackToJson(t: TrackMetadata): JSONObject = JSONObject().apply {
        put("title", t.title)
        val artArr = JSONArray()
        t.artists.forEach { artArr.put(it) }
        put("artists", artArr)
        put("album", t.album)
        put("albumArtist", t.albumArtist)
        put("duration", t.durationSeconds)
        put("sourceUrl", t.sourceUrl ?: "")
        put("sourceId", t.sourceId ?: "")
        put("coverUrl", t.coverUrl ?: "")
        put("sourceProvider", t.sourceProvider)
        put("youtubeId", t.youtubeId ?: "")
        put("youtubeUrl", t.youtubeUrl ?: "")
    }
}
