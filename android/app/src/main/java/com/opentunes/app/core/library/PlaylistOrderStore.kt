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

object PlaylistOrderStore {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private const val PREFS_NAME = "opentunes_playlist_orders"
    private const val KEY_ORDERS = "playlist_orders_json"
    private const val KEY_EXCLUDED = "playlist_excluded_json"

    private var prefs: SharedPreferences? = null
    private val orderMap = mutableMapOf<String, List<String>>()
    private val excludedMap = mutableMapOf<String, MutableSet<String>>()
    @Volatile
    private var loaded = false

    private val _revision = MutableStateFlow(0)
    val revision = _revision.asStateFlow()

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        scope.launch {
            load()
        }
    }

    @Synchronized
    fun applyOrder(playlistKey: String, tracks: List<TrackMetadata>): List<TrackMetadata> {
        val saved = orderMap[playlistKey]
            ?: orderMap.entries.firstOrNull { it.key.equals(playlistKey, ignoreCase = true) }?.value
            ?: emptyList()
        val excluded = excludedMap[playlistKey]
            ?: excludedMap.entries.firstOrNull { it.key.equals(playlistKey, ignoreCase = true) }?.value
            ?: emptySet()
        return PlaylistOrderLogic.applyOrderAndExclusions(tracks, saved, excluded)
    }

    @Synchronized
    fun saveOrder(playlistKey: String, orderedTracks: List<TrackMetadata>) {
        if (!loaded) load()
        orderMap[playlistKey] = orderedTracks.map { PlaylistOrderLogic.trackIdentityKey(it) }
        persistOrders()
        _revision.value += 1
    }

    @Synchronized
    fun excludeFromPlaylist(playlistKey: String, track: TrackMetadata) {
        if (!loaded) load()
        val key = PlaylistOrderLogic.trackIdentityKey(track)
        excludedMap.getOrPut(playlistKey) { mutableSetOf() }.add(key)
        orderMap[playlistKey]?.let { currentOrder ->
            orderMap[playlistKey] = currentOrder.filterNot { it == key }
            persistOrders()
        }
        persistExclusions()
        _revision.value += 1
    }

    @Synchronized
    fun removeFromPlaylistOrder(playlistKey: String, oldPath: String) {
        if (!loaded) load()
        val current = orderMap[playlistKey] ?: return
        val updated = current.filterNot { it == oldPath }
        if (updated.size != current.size) {
            orderMap[playlistKey] = updated
            persistOrders()
            _revision.value += 1
        }
    }

    @Synchronized
    fun removePlaylist(playlistKey: String) {
        if (!loaded) load()
        val clean = playlistKey.trim()
        if (clean.isEmpty()) return
        var orderChanged = false
        orderMap.keys
            .filter { it.equals(clean, ignoreCase = true) }
            .forEach { key ->
                if (orderMap.remove(key) != null) orderChanged = true
            }
        var excludedChanged = false
        excludedMap.keys
            .filter { it.equals(clean, ignoreCase = true) }
            .forEach { key ->
                if (excludedMap.remove(key) != null) excludedChanged = true
            }
        if (orderChanged) persistOrders()
        if (excludedChanged) persistExclusions()
        if (orderChanged || excludedChanged) {
            _revision.value += 1
        }
    }

    @Synchronized
    fun replaceWithExclusions(playlistKey: String, tracksToExclude: List<TrackMetadata>) {
        if (!loaded) load()
        val clean = playlistKey.trim()
        if (clean.isEmpty()) return
        var orderChanged = false
        orderMap.keys
            .filter { it.equals(clean, ignoreCase = true) }
            .forEach { key ->
                if (orderMap.remove(key) != null) orderChanged = true
            }
        excludedMap.keys
            .filter { it.equals(clean, ignoreCase = true) && it != clean }
            .forEach { excludedMap.remove(it) }
        val keys = tracksToExclude
            .map { PlaylistOrderLogic.trackIdentityKey(it) }
            .filter { it.isNotBlank() }
            .toMutableSet()
        if (keys.isEmpty()) {
            val removedExclusions = excludedMap.remove(clean) != null
            if (orderChanged) persistOrders()
            if (removedExclusions) persistExclusions()
            if (orderChanged || removedExclusions) _revision.value += 1
            return
        }
        excludedMap[clean] = keys
        if (orderChanged) persistOrders()
        persistExclusions()
        _revision.value += 1
    }

    @Synchronized
    fun removeGlobally(track: TrackMetadata) {
        if (!loaded) load()
        val key = PlaylistOrderLogic.trackIdentityKey(track)
        var changed = false
        orderMap.keys.toList().forEach { playlist ->
            val current = orderMap[playlist].orEmpty()
            val updated = current.filterNot { it == key }
            if (updated.size != current.size) {
                orderMap[playlist] = updated
                changed = true
            }
        }
        excludedMap.values.forEach { set ->
            if (set.remove(key)) changed = true
        }
        if (changed) {
            persistOrders()
            persistExclusions()
            _revision.value += 1
        }
    }

    @Synchronized
    private fun load() {
        if (loaded) return
        loaded = true
        val p = prefs ?: return
        orderMap.clear()
        excludedMap.clear()

        p.getString(KEY_ORDERS, null)?.let { raw ->
            try {
                val root = JSONObject(raw)
                val keys = root.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val arr = root.optJSONArray(k) ?: continue
                    val list = mutableListOf<String>()
                    for (i in 0 until arr.length()) {
                        list.add(arr.getString(i))
                    }
                    orderMap[k] = list
                }
            } catch (_: Exception) {}
        }

        p.getString(KEY_EXCLUDED, null)?.let { raw ->
            try {
                val root = JSONObject(raw)
                val keys = root.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val arr = root.optJSONArray(k) ?: continue
                    val set = mutableSetOf<String>()
                    for (i in 0 until arr.length()) {
                        set.add(arr.getString(i))
                    }
                    excludedMap[k] = set
                }
            } catch (_: Exception) {}
        }
        _revision.value += 1
    }

    private fun persistOrders() {
        val p = prefs ?: return
        val root = JSONObject()
        for ((playlist, keys) in orderMap) {
            val arr = JSONArray()
            keys.forEach { arr.put(it) }
            root.put(playlist, arr)
        }
        p.edit().putString(KEY_ORDERS, root.toString()).apply()
    }

    private fun persistExclusions() {
        val p = prefs ?: return
        val root = JSONObject()
        for ((playlist, keys) in excludedMap) {
            val arr = JSONArray()
            keys.forEach { arr.put(it) }
            root.put(playlist, arr)
        }
        p.edit().putString(KEY_EXCLUDED, root.toString()).apply()
    }
}
