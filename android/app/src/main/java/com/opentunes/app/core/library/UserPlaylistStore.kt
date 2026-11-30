package com.opentunes.app.core.library

import android.content.Context
import android.content.SharedPreferences
import com.opentunes.app.core.models.TrackMetadata
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

object UserPlaylistStore {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private const val PREFS_NAME = "opentunes_user_playlists_v1"
    private const val KEY_PLAYLISTS = "playlists_json"

    private var prefs: SharedPreferences? = null
    private val records = mutableListOf<UserPlaylistRecord>()
    @Volatile
    private var loaded = false

    private val _playlists = MutableStateFlow<List<UserPlaylistRecord>>(emptyList())
    val playlists = _playlists.asStateFlow()

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        scope.launch {
            loadInternal()
        }
    }

    @Synchronized
    fun createPlaylist(rawName: String, existingFolderNames: Collection<String> = emptyList()): UserPlaylistRecord? {
        ensureLoaded()
        val allNames = records.map { it.name } + existingFolderNames
        val valid = PlaylistCatalogLogic.validatePlaylistTitle(rawName, allNames) ?: return null
        val entry = UserPlaylistRecord(
            name = valid,
            tracks = emptyList(),
            createdAtMs = System.currentTimeMillis()
        )
        records.add(0, entry)
        publishAndPersist()
        return entry
    }

    @Synchronized
    fun addTrackToPlaylists(track: TrackMetadata, playlistNames: List<String>) {
        ensureLoaded()
        if (playlistNames.isEmpty()) return
        var changed = false
        for (rawName in playlistNames) {
            val clean = rawName.trim()
            if (clean.isEmpty()) continue
            val idx = records.indexOfFirst { it.name.equals(clean, ignoreCase = true) }
            if (idx >= 0) {
                val existing = records[idx]
                if (existing.tracks.none { PlaylistCatalogLogic.sameTrackIdentity(it, track) }) {
                    records[idx] = existing.copy(tracks = existing.tracks + track)
                    changed = true
                }
            } else {
                records.add(
                    0,
                    UserPlaylistRecord(
                        name = clean,
                        tracks = listOf(track),
                        createdAtMs = System.currentTimeMillis()
                    )
                )
                changed = true
            }
        }
        if (changed) {
            publishAndPersist()
        }
    }

    @Synchronized
    fun removeTrackFromPlaylist(playlistName: String, track: TrackMetadata): Boolean {
        ensureLoaded()
        val idx = records.indexOfFirst { it.name.equals(playlistName, ignoreCase = true) }
        if (idx < 0) return false
        val current = records[idx]
        val filtered = current.tracks.filterNot { PlaylistCatalogLogic.sameTrackIdentity(it, track) }
        if (filtered.size == current.tracks.size) return false
        records[idx] = current.copy(tracks = filtered)
        publishAndPersist()
        return true
    }

    @Synchronized
    fun saveOrderIfCustomPlaylist(playlistName: String, orderedTracks: List<TrackMetadata>) {
        ensureLoaded()
        val idx = records.indexOfFirst { it.name.equals(playlistName, ignoreCase = true) }
        if (idx < 0) return
        val current = records[idx]
        val customOnlyReordered = orderedTracks.filter { candidate ->
            current.tracks.any { PlaylistCatalogLogic.sameTrackIdentity(it, candidate) }
        }
        if (customOnlyReordered.isNotEmpty() || current.tracks.isEmpty()) {
            records[idx] = current.copy(tracks = customOnlyReordered)
            publishAndPersist()
        }
    }

    @Synchronized
    fun deletePlaylist(playlistName: String): UserPlaylistRecord? {
        ensureLoaded()
        val clean = playlistName.trim()
        if (clean.isEmpty()) return null
        val idx = records.indexOfFirst { it.name.equals(clean, ignoreCase = true) }
        if (idx < 0) return null
        val removed = records.removeAt(idx)
        publishAndPersist()
        return removed
    }

    @Synchronized
    fun removeTrackGlobally(track: TrackMetadata) {
        ensureLoaded()
        var changed = false
        for (i in records.indices) {
            val rec = records[i]
            val filtered = rec.tracks.filterNot { PlaylistCatalogLogic.sameTrackIdentity(it, track) }
            if (filtered.size != rec.tracks.size) {
                records[i] = rec.copy(tracks = filtered)
                changed = true
            }
        }
        if (changed) publishAndPersist()
    }

    @Synchronized
    private fun ensureLoaded() {
        if (!loaded) loadInternal()
    }

    @Synchronized
    private fun loadInternal() {
        if (loaded) return
        loaded = true
        val p = prefs ?: return
        records.clear()
        val raw = p.getString(KEY_PLAYLISTS, null) ?: return
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim()
                if (name.isEmpty()) continue
                val created = obj.optLong("createdAtMs", 0L)
                val tracksArr = obj.optJSONArray("tracks")
                val trackList = mutableListOf<TrackMetadata>()
                if (tracksArr != null) {
                    for (j in 0 until tracksArr.length()) {
                        tracksArr.optJSONObject(j)?.let { trackList.add(trackFromJson(it)) }
                    }
                }
                records.add(UserPlaylistRecord(name = name, tracks = trackList, createdAtMs = created))
            }
            _playlists.value = records.toList()
        } catch (_: Exception) {}
    }

    private fun publishAndPersist() {
        val snapshot = records.toList()
        _playlists.value = snapshot
        val p = prefs ?: return
        try {
            val arr = JSONArray()
            for (rec in snapshot) {
                arr.put(
                    JSONObject().apply {
                        put("name", rec.name)
                        put("createdAtMs", rec.createdAtMs)
                        val tracksArr = JSONArray()
                        for (t in rec.tracks) {
                            tracksArr.put(trackToJson(t))
                        }
                        put("tracks", tracksArr)
                    }
                )
            }
            p.edit().putString(KEY_PLAYLISTS, arr.toString()).apply()
        } catch (_: Exception) {}
    }

    private fun trackFromJson(obj: JSONObject): TrackMetadata {
        val artistsArr = obj.optJSONArray("artists")
        val artists = mutableListOf<String>()
        if (artistsArr != null) {
            for (i in 0 until artistsArr.length()) {
                artistsArr.optString(i).takeIf { it.isNotBlank() }?.let { artists.add(it) }
            }
        }
        return TrackMetadata(
            title = obj.optString("title", "Unknown"),
            artists = if (artists.isNotEmpty()) artists else listOf(obj.optString("artist", "Unknown Artist")),
            album = obj.optString("album", "OpenTunes"),
            albumArtist = obj.optString("albumArtist", ""),
            durationSeconds = obj.optDouble("duration", 0.0),
            coverUrl = obj.optString("coverUrl").takeIf { it.isNotBlank() },
            sourceUrl = obj.optString("sourceUrl").takeIf { it.isNotBlank() },
            sourceId = obj.optString("sourceId").takeIf { it.isNotBlank() },
            sourceProvider = obj.optString("sourceProvider", "youtube"),
            youtubeId = obj.optString("youtubeId").takeIf { it.isNotBlank() },
            youtubeUrl = obj.optString("youtubeUrl").takeIf { it.isNotBlank() }
        )
    }

    private fun trackToJson(t: TrackMetadata): JSONObject = JSONObject().apply {
        put("title", t.title)
        put("artists", JSONArray().apply { t.artists.forEach { put(it) } })
        put("album", t.album)
        put("albumArtist", t.albumArtist)
        put("duration", t.durationSeconds)
        put("coverUrl", t.coverUrl ?: "")
        put("sourceUrl", t.sourceUrl ?: "")
        put("sourceId", t.sourceId ?: "")
        put("sourceProvider", t.sourceProvider)
        put("youtubeId", t.youtubeId ?: "")
        put("youtubeUrl", t.youtubeUrl ?: "")
    }
}
