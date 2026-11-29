package com.opentunes.app.core.library

import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import com.opentunes.app.core.config.AppConfig
import com.opentunes.app.core.models.TrackMetadata
import com.opentunes.app.service.MusicPlayerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class CachedTrack(
    val lastModified: Long,
    val fileSize: Long,
    val metadata: TrackMetadata
)

object LibraryRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutationMutex = Mutex()
    private lateinit var appContext: Context

    private val _tracks = MutableStateFlow<List<TrackMetadata>>(emptyList())
    val tracks = _tracks.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning = _isScanning.asStateFlow()

    private val _trackCount = MutableStateFlow(0)
    val trackCount = _trackCount.asStateFlow()

    private val cache = ConcurrentHashMap<String, CachedTrack>()
    private val audioExtensions = setOf("mp3", "flac", "opus", "wav", "m4a", "ogg")
    private const val INDEX_FILE_NAME = "opentunes_library_index_v1.json"

    fun init(context: Context) {
        appContext = context.applicationContext
        scope.launch {
            loadPersistedIndex()
            // Allow first frames & Splash dissolve to settle unobstructed before disk scan
            delay(420L)
            scanInternal(force = false)
        }
    }

    fun rescan(force: Boolean = false) {
        scope.launch {
            scanInternal(force)
        }
    }

    fun findLocalMatch(track: TrackMetadata): TrackMetadata? {
        return PlaylistCatalogLogic.findLocalOfflineMatch(track, _tracks.value)
    }

    fun notifyFileDownloaded(file: File) {
        scope.launch {
            if (!file.exists() || file.length() < 10_000) return@launch
            val enriched = enrichFile(file)
            mutationMutex.withLock {
                if (!file.exists()) return@withLock
                cache[file.absolutePath] = CachedTrack(file.lastModified(), file.length(), enriched)

                val currentList = _tracks.value.toMutableList()
                val existingIndex = currentList.indexOfFirst { it.sourceUrl == file.absolutePath }
                if (existingIndex >= 0) {
                    currentList[existingIndex] = enriched
                } else {
                    currentList.add(enriched)
                }

                val sorted = sortFiles(currentList)
                _tracks.value = sorted
                _trackCount.value = sorted.size
            }
        }
    }

    suspend fun deleteTrack(track: TrackMetadata): Boolean = withContext(Dispatchers.IO) {
        val path = track.sourceUrl?.takeIf { it.isNotBlank() } ?: return@withContext false
        val baseDir = File(AppConfig.options.value.outputDir).canonicalFile
        val file = File(path).canonicalFile

        if (!PlaylistOrderLogic.isPathInsideDirectory(baseDir, file)) {
            return@withContext false
        }
        if (!file.exists() || !file.isFile) {
            return@withContext false
        }
        if (!file.delete()) {
            return@withContext false
        }

        val lrcFile = File(file.parentFile, "${file.nameWithoutExtension}.lrc")
        if (lrcFile.exists() && PlaylistOrderLogic.isPathInsideDirectory(baseDir, lrcFile)) {
            lrcFile.delete()
        }

        mutationMutex.withLock {
            cache.remove(file.absolutePath)
            cache.remove(path)
            val updated = _tracks.value.filterNot {
                it.sourceUrl == path || it.sourceUrl == file.absolutePath
            }
            _tracks.value = updated
            _trackCount.value = updated.size
        }

        PlaylistOrderStore.removeGlobally(track)
        UserPlaylistStore.removeTrackGlobally(track)
        RecentlyPlayedManager.removeTrack(track)
        MusicPlayerManager.removeTrackFromQueue(track)

        if (::appContext.isInitialized) {
            MediaScannerConnection.scanFile(appContext, arrayOf(file.absolutePath), null, null)
        }
        true
    }

    suspend fun removeTrackFromPlaylist(playlistName: String, track: TrackMetadata): Boolean = withContext(Dispatchers.IO) {
        val removedCustom = UserPlaylistStore.removeTrackFromPlaylist(playlistName, track)
        val path = track.sourceUrl?.takeIf { it.isNotBlank() } ?: return@withContext removedCustom
        val baseDir = File(AppConfig.options.value.outputDir).canonicalFile
        val file = File(path).canonicalFile
        val parent = file.parentFile?.canonicalFile

        if (!PlaylistOrderLogic.isPathInsideDirectory(baseDir, file)) {
            PlaylistOrderStore.removeFromPlaylistOrder(playlistName, PlaylistOrderLogic.trackIdentityKey(track))
            return@withContext removedCustom
        }

        val isDirectPlaylistMember = parent != null &&
            parent.parentFile?.canonicalFile == baseDir &&
            parent.name.equals(playlistName, ignoreCase = true)

        if (isDirectPlaylistMember && file.exists() && file.isFile) {
            val destFile = resolveNonCollidingTarget(baseDir, file.name)
            if (file.renameTo(destFile)) {
                val oldLrc = File(file.parentFile, "${file.nameWithoutExtension}.lrc")
                if (oldLrc.exists()) {
                    oldLrc.renameTo(File(baseDir, "${destFile.nameWithoutExtension}.lrc"))
                }

                val updatedTrack = mutationMutex.withLock {
                    val cached = cache.remove(file.absolutePath) ?: cache.remove(path)
                    val resolved = (cached?.metadata ?: track).copy(
                        sourceUrl = destFile.absolutePath,
                        sourceId = destFile.absolutePath
                    )
                    cache[destFile.absolutePath] = CachedTrack(destFile.lastModified(), destFile.length(), resolved)

                    val updatedList = sortFiles(_tracks.value.map {
                        if (it.sourceUrl == path || it.sourceUrl == file.absolutePath) resolved else it
                    })
                    _tracks.value = updatedList
                    _trackCount.value = updatedList.size
                    resolved
                }

                PlaylistOrderStore.removeFromPlaylistOrder(playlistName, path)
                RecentlyPlayedManager.updateTrackPath(path, updatedTrack)
                MusicPlayerManager.updateTrackPath(path, updatedTrack)

                if (::appContext.isInitialized) {
                    MediaScannerConnection.scanFile(
                        appContext,
                        arrayOf(file.absolutePath, destFile.absolutePath),
                        null,
                        null
                    )
                }
                return@withContext true
            }
        }

        if (removedCustom) {
            PlaylistOrderStore.removeFromPlaylistOrder(playlistName, PlaylistOrderLogic.trackIdentityKey(track))
            return@withContext true
        }

        PlaylistOrderStore.excludeFromPlaylist(playlistName, track)
        true
    }

    private fun resolveNonCollidingTarget(dir: File, fileName: String): File {
        var candidate = File(dir, fileName)
        if (!candidate.exists()) return candidate
        val base = candidate.nameWithoutExtension
        val ext = candidate.extension
        var counter = 1
        while (candidate.exists()) {
            val numbered = if (ext.isNotEmpty()) "$base ($counter).$ext" else "$base ($counter)"
            candidate = File(dir, numbered)
            counter++
        }
        return candidate
    }

    private suspend fun scanInternal(force: Boolean) = withContext(Dispatchers.IO) {
        if (_isScanning.value) return@withContext
        _isScanning.value = true
        try {
            val outputDir = AppConfig.options.value.outputDir
            val baseDir = File(outputDir)

            if (!baseDir.exists() || !baseDir.isDirectory) {
                mutationMutex.withLock {
                    _tracks.value = emptyList()
                    _trackCount.value = 0
                }
                return@withContext
            }

            val files = baseDir.walkTopDown()
                .filter { it.isFile && it.extension.lowercase() in audioExtensions }
                .toList()

            val initialTracks = mutableListOf<TrackMetadata>()
            val filesToEnrich = mutableListOf<File>()

            for (f in files) {
                val cached = cache[f.absolutePath]
                if (!force && cached != null && cached.lastModified == f.lastModified() && cached.fileSize == f.length()) {
                    initialTracks.add(cached.metadata)
                } else {
                    initialTracks.add(fastMetadataFromFile(f))
                    filesToEnrich.add(f)
                }
            }

            val fastSorted = sortFiles(initialTracks)
            val changedFast = _tracks.value != fastSorted
            if (changedFast) {
                mutationMutex.withLock {
                    _tracks.value = fastSorted
                    _trackCount.value = fastSorted.size
                }
            }

            if (filesToEnrich.isEmpty()) {
                if (changedFast) persistIndex()
                return@withContext
            }

            val enrichedMap = mutableMapOf<String, TrackMetadata>()
            for (f in filesToEnrich) {
                if (!f.exists()) continue
                val enriched = enrichFile(f)
                cache[f.absolutePath] = CachedTrack(f.lastModified(), f.length(), enriched)
                enrichedMap[f.absolutePath] = enriched
            }

            mutationMutex.withLock {
                val finalList = _tracks.value.mapNotNull { track ->
                    val path = track.sourceUrl
                    if (path != null && !File(path).exists()) {
                        null
                    } else {
                        enrichedMap[path] ?: track
                    }
                }
                val finalSorted = sortFiles(finalList)
                _tracks.value = finalSorted
                _trackCount.value = finalSorted.size
            }
            persistIndex()
        } finally {
            _isScanning.value = false
        }
    }

    private suspend fun loadPersistedIndex() = withContext(Dispatchers.IO) {
        if (!::appContext.isInitialized) return@withContext
        val indexFile = File(appContext.filesDir, INDEX_FILE_NAME)
        if (!indexFile.isFile || indexFile.length() == 0L) return@withContext
        try {
            val arr = JSONArray(indexFile.readText(Charsets.UTF_8))
            val loaded = ArrayList<TrackMetadata>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val path = obj.optString("path").takeIf { it.isNotBlank() } ?: continue
                val lm = obj.optLong("lastModified", 0L)
                val size = obj.optLong("fileSize", 0L)
                val title = obj.optString("title", "Unknown")
                val artist = obj.optString("artist", "Unknown Artist")
                val album = obj.optString("album", "OpenTunes Library")
                val duration = obj.optDouble("duration", 0.0)
                val coverUrl = obj.optString("coverUrl").takeIf { it.isNotBlank() }
                val meta = TrackMetadata(
                    title = title,
                    artists = listOf(artist),
                    album = album,
                    albumArtist = artist,
                    durationSeconds = duration,
                    sourceUrl = path,
                    sourceId = path,
                    coverUrl = coverUrl,
                    sourceProvider = "local"
                )
                cache[path] = CachedTrack(lm, size, meta)
                loaded.add(meta)
            }
            if (loaded.isNotEmpty() && _tracks.value.isEmpty()) {
                val sorted = sortFiles(loaded)
                mutationMutex.withLock {
                    if (_tracks.value.isEmpty()) {
                        _tracks.value = sorted
                        _trackCount.value = sorted.size
                    }
                }
            }
        } catch (_: Exception) {}
    }

    private fun persistIndex() {
        if (!::appContext.isInitialized) return
        try {
            val arr = JSONArray()
            for ((path, entry) in cache) {
                val t = entry.metadata
                arr.put(
                    JSONObject().apply {
                        put("path", path)
                        put("lastModified", entry.lastModified)
                        put("fileSize", entry.fileSize)
                        put("title", t.title)
                        put("artist", t.primaryArtist)
                        put("album", t.album)
                        put("duration", t.durationSeconds)
                        put("coverUrl", t.coverUrl ?: "")
                    }
                )
            }
            File(appContext.filesDir, INDEX_FILE_NAME).writeText(arr.toString(), Charsets.UTF_8)
        } catch (_: Exception) {}
    }

    private fun fastMetadataFromFile(f: File): TrackMetadata {
        val fileName = f.nameWithoutExtension
        var title = fileName
        var artist = "Unknown Artist"

        if (fileName.contains(" - ")) {
            val parts = fileName.split(" - ")
            if (parts.size >= 3) {
                title = parts[1].trim()
                artist = parts.subList(2, parts.size).joinToString(" - ").trim()
            } else if (parts.size == 2) {
                if (parts[0].trim().matches(Regex("^\\d+$"))) {
                    title = parts[1].trim()
                } else {
                    title = parts[0].trim()
                    artist = parts[1].trim()
                }
            }
        }

        val coversDir = File(appContext.cacheDir, "covers")
        val coverFile = File(coversDir, "${f.nameWithoutExtension}_cover.jpg")
        val coverUrl = if (coverFile.exists() && coverFile.length() > 0L) {
            "file://${coverFile.absolutePath}"
        } else {
            null
        }

        return TrackMetadata(
            title = title,
            artists = listOf(artist),
            album = f.parentFile?.name ?: "OpenTunes Library",
            albumArtist = artist,
            durationSeconds = 0.0,
            sourceUrl = f.absolutePath,
            sourceId = f.absolutePath,
            coverUrl = coverUrl,
            sourceProvider = "local"
        )
    }

    private fun enrichFile(f: File): TrackMetadata {
        val coversDir = File(appContext.cacheDir, "covers")
        if (!coversDir.exists()) coversDir.mkdirs()

        val fileName = f.nameWithoutExtension
        var title = fileName
        var artist = "Unknown Artist"
        var album = f.parentFile?.name ?: "OpenTunes Library"
        var durationSec = 0.0
        var coverPath: String? = null

        val coverFile = File(coversDir, "${f.nameWithoutExtension}_cover.jpg")
        if (coverFile.exists() && coverFile.length() > 0L) {
            coverPath = coverFile.absolutePath
        }

        try {
            val mmr = MediaMetadataRetriever()
            mmr.setDataSource(f.absolutePath)

            val tagTitle = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
            val tagArtist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            val tagAlbum = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
            val durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L

            if (!tagTitle.isNullOrBlank()) title = tagTitle
            if (!tagArtist.isNullOrBlank()) artist = tagArtist
            if (!tagAlbum.isNullOrBlank()) album = tagAlbum
            if (durMs > 0) durationSec = durMs / 1000.0

            if (coverPath == null) {
                val artBytes = mmr.embeddedPicture
                if (artBytes != null && artBytes.isNotEmpty()) {
                    coverFile.writeBytes(artBytes)
                    coverPath = coverFile.absolutePath
                }
            }

            mmr.release()
        } catch (_: Exception) {
            if (title == fileName && fileName.contains(" - ")) {
                val parts = fileName.split(" - ")
                if (parts.size >= 3) {
                    title = parts[1].trim()
                    artist = parts.subList(2, parts.size).joinToString(" - ").trim()
                } else if (parts.size == 2) {
                    title = parts[0].trim()
                    artist = parts[1].trim()
                }
            }
        }

        return TrackMetadata(
            title = title,
            artists = listOf(artist),
            album = album,
            albumArtist = artist,
            durationSeconds = durationSec,
            sourceUrl = f.absolutePath,
            sourceId = f.absolutePath,
            coverUrl = coverPath?.let { "file://$it" },
            sourceProvider = "local"
        )
    }

    private fun extractSequenceNumber(path: String): Int {
        val name = File(path).nameWithoutExtension
        val match = Regex("^(\\d+)").find(name)
        return match?.groupValues?.get(1)?.toIntOrNull() ?: 999999
    }

    private fun sortFiles(tracks: List<TrackMetadata>): List<TrackMetadata> {
        return tracks.sortedWith(
            compareBy<TrackMetadata> { File(it.sourceUrl ?: "").parent ?: "" }
                .thenBy { extractSequenceNumber(it.sourceUrl ?: "") }
                .thenBy { it.title.lowercase() }
        )
    }
}
