package com.opentunes.app.core.library

import android.content.Context
import android.content.IntentSender
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.provider.MediaStore
import com.opentunes.app.core.config.AppConfig
import com.opentunes.app.core.download.DownloadManager
import com.opentunes.app.core.lyrics.LrcParser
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
import java.util.concurrent.atomic.AtomicBoolean

data class CachedTrack(
    val lastModified: Long,
    val fileSize: Long,
    val metadata: TrackMetadata
)

data class PlaylistDeletionResult(
    val playlistDeleted: Boolean,
    val deletedAudioCount: Int,
    val deletedLrcCount: Int,
    val pendingDeleteIntentSender: IntentSender? = null,
    val pendingDeletePaths: Set<String> = emptySet(),
    val pendingDeleteCount: Int = 0
)

data class TrackDeletionResult(
    val deleted: Boolean,
    val pendingDeleteIntentSender: IntentSender? = null,
    val pendingDeletePaths: Set<String> = emptySet()
)

object LibraryRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutationMutex = Mutex()
    private val scanMutex = Mutex()
    private val pendingRescan = AtomicBoolean(false)
    private val pendingForceRescan = AtomicBoolean(false)
    private lateinit var appContext: Context

    private val _tracks = MutableStateFlow<List<TrackMetadata>>(emptyList())
    val tracks = _tracks.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning = _isScanning.asStateFlow()

    private val _trackCount = MutableStateFlow(0)
    val trackCount = _trackCount.asStateFlow()

    private val cache = ConcurrentHashMap<String, CachedTrack>()
    private val audioExtensions = LibraryScanLogic.AUDIO_EXTENSIONS
    private const val INDEX_FILE_NAME = "opentunes_library_index_v1.json"

    private class IndexedTracksSnapshot(
        val tracksRef: List<TrackMetadata>,
        val index: PlaylistCatalogLogic.LibraryLookupIndex
    )

    @Volatile
    private var indexedSnapshot: IndexedTracksSnapshot? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        scope.launch {
            loadPersistedIndex()
            // Allow initial UI frames and startup warm-up to settle unobstructed before disk scan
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
        return getLookupIndex().findMatch(track)
    }

    fun getLookupIndex(): PlaylistCatalogLogic.LibraryLookupIndex {
        val currentTracks = _tracks.value
        val snap = indexedSnapshot
        if (snap != null && snap.tracksRef === currentTracks) {
            return snap.index
        }
        val rebuilt = PlaylistCatalogLogic.buildLibraryIndex(currentTracks)
        indexedSnapshot = IndexedTracksSnapshot(currentTracks, rebuilt)
        return rebuilt
    }

    fun notifyFileDownloaded(file: File, sourceTrack: TrackMetadata? = null) {
        scope.launch {
            if (!file.exists() || file.length() < 10_000) return@launch
            val enrichedRaw = enrichFile(file)
            val enriched = if (sourceTrack != null) {
                enrichedRaw.copy(
                    artists = if (sourceTrack.artists.isNotEmpty()) sourceTrack.artists else enrichedRaw.artists,
                    youtubeId = sourceTrack.youtubeId ?: enrichedRaw.youtubeId,
                    youtubeUrl = sourceTrack.youtubeUrl ?: enrichedRaw.youtubeUrl,
                    coverUrl = enrichedRaw.coverUrl ?: sourceTrack.coverUrl
                )
            } else {
                enrichedRaw
            }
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
            persistIndex()
        }
    }

    suspend fun deleteTrack(
        track: TrackMetadata,
        confirmedSystemDeletedPaths: Set<String> = emptySet()
    ): TrackDeletionResult = withContext(Dispatchers.IO) {
        val path = track.sourceUrl?.takeIf { it.isNotBlank() }
            ?: return@withContext TrackDeletionResult(deleted = false)
        val baseDir = File(AppConfig.options.value.outputDir).canonicalFile
        val file = File(path).canonicalFile

        if (!PlaylistOrderLogic.isPathInsideDirectory(baseDir, file)) {
            return@withContext TrackDeletionResult(deleted = false)
        }

        val normalizedConfirmed = confirmedSystemDeletedPaths
            .map { LibraryScanLogic.normalizeAndroidStoragePath(it).lowercase() }
            .toSet()
        val isConfirmedGone = !file.exists() &&
            (LibraryScanLogic.normalizeAndroidStoragePath(path).lowercase() in normalizedConfirmed ||
                LibraryScanLogic.normalizeAndroidStoragePath(file.absolutePath).lowercase() in normalizedConfirmed)

        if (!isConfirmedGone && (!file.exists() || !file.isFile)) {
            return@withContext TrackDeletionResult(deleted = false)
        }

        if (!isConfirmedGone) {
            val batch = ScopedMediaStoreHelper.deleteAudioFilesOrRequestPermission(
                context = if (::appContext.isInitialized) appContext else null,
                files = listOf(file)
            )
            if (batch.pendingIntentSender != null) {
                return@withContext TrackDeletionResult(
                    deleted = false,
                    pendingDeleteIntentSender = batch.pendingIntentSender,
                    pendingDeletePaths = batch.pendingPaths + path
                )
            }
            if (file.exists()) {
                return@withContext TrackDeletionResult(deleted = false)
            }
        }

        val lrcFile = File(file.parentFile, "${file.nameWithoutExtension}.lrc")
        if (lrcFile.exists() && PlaylistOrderLogic.isPathInsideDirectory(baseDir, lrcFile)) {
            ScopedMediaStoreHelper.tryDeleteSidecarFile(
                context = if (::appContext.isInitialized) appContext else null,
                file = lrcFile
            )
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
        persistIndex()

        PlaylistOrderStore.removeGlobally(track)
        UserPlaylistStore.removeTrackGlobally(track)
        RecentlyPlayedManager.removeTrack(track)
        MusicPlayerManager.removeTrackFromQueue(track)

        if (::appContext.isInitialized) {
            MediaScannerConnection.scanFile(appContext, arrayOf(file.absolutePath), null, null)
        }
        TrackDeletionResult(deleted = true)
    }

    suspend fun removeTrackFromPlaylist(playlistName: String, track: TrackMetadata): Boolean = withContext(Dispatchers.IO) {
        DownloadManager.cancelTrackDownloadInPlaylist(playlistName, track)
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

    suspend fun deletePlaylist(
        playlistName: String,
        deleteDownloadedFiles: Boolean,
        allPlaylists: Map<String, ResolvedPlaylist>,
        confirmedSystemDeletedPaths: Set<String> = emptySet()
    ): PlaylistDeletionResult = withContext(Dispatchers.IO) {
        val cleanName = playlistName.trim()
        if (cleanName.isEmpty()) {
            return@withContext PlaylistDeletionResult(
                playlistDeleted = false,
                deletedAudioCount = 0,
                deletedLrcCount = 0
            )
        }

        DownloadManager.cancelPlaylistTasksAndAwait(cleanName)

        val plan = PlaylistDeletionLogic.buildPlan(
            playlistName = cleanName,
            allPlaylists = allPlaylists,
            allLibraryTracks = _tracks.value,
            deleteDownloadedFiles = deleteDownloadedFiles
        )

        val baseDir = File(AppConfig.options.value.outputDir).canonicalFile
        val playlistDir = resolvePlaylistFolder(baseDir, cleanName)
        val coversDir = if (::appContext.isInitialized) {
            File(appContext.cacheDir, "covers").canonicalFile
        } else {
            null
        }
        val ctx = if (::appContext.isInitialized) appContext else null

        var deletedAudioCount = 0
        var deletedLrcCount = 0
        val deletedPaths = mutableSetOf<String>()
        val candidateCoverPaths = mutableSetOf<String>()
        val scannedPaths = mutableListOf<String>()
        val tracksDeletedFromDisk = mutableListOf<TrackMetadata>()

        val plannedDeleteCanonicalPaths = plan.tracksToDeleteFromDisk
            .mapNotNull { track ->
                track.sourceUrl?.takeIf { it.isNotBlank() }?.let { path ->
                    runCatching { File(path).canonicalPath }.getOrNull()
                }
            }
            .toSet()

        if (deleteDownloadedFiles && plan.tracksToDeleteFromDisk.isNotEmpty()) {
            val candidateEntries = plan.tracksToDeleteFromDisk.mapNotNull { track ->
                val rawPath = track.sourceUrl?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val file = runCatching { File(rawPath).canonicalFile }.getOrNull() ?: return@mapNotNull null
                if (!PlaylistOrderLogic.isPathInsideDirectory(baseDir, file)) return@mapNotNull null
                Triple(track, rawPath, file)
            }

            val existingFiles = candidateEntries.map { it.third }.filter { it.exists() && it.isFile }
            val batch = if (existingFiles.isNotEmpty() && confirmedSystemDeletedPaths.isEmpty()) {
                ScopedMediaStoreHelper.deleteAudioFilesOrRequestPermission(ctx, existingFiles)
            } else if (existingFiles.isNotEmpty()) {
                val directCount = existingFiles.count { runCatching { it.delete() }.getOrDefault(false) || !it.exists() }
                ScopedDeleteBatchResult(directCount, emptySet(), null, emptySet())
            } else {
                ScopedDeleteBatchResult(0, emptySet(), null, emptySet())
            }

            if (batch.pendingIntentSender != null) {
                val pendingCandidates = batch.pendingPaths + candidateEntries
                    .flatMap { listOf(it.second, it.third.absolutePath) }
                return@withContext PlaylistDeletionResult(
                    playlistDeleted = false,
                    deletedAudioCount = batch.deletedCount,
                    deletedLrcCount = 0,
                    pendingDeleteIntentSender = batch.pendingIntentSender,
                    pendingDeletePaths = pendingCandidates,
                    pendingDeleteCount = batch.pendingPaths.size
                )
            }

            val currentlyExisting = candidateEntries
                .filter { it.third.exists() }
                .flatMap { listOf(it.second, it.third.absolutePath) }
                .toSet()
            deletedAudioCount = PlaylistDeletionLogic.countRemovedAudioTracks(
                plannedPaths = candidateEntries.map { it.third.absolutePath },
                currentlyExistingPaths = currentlyExisting,
                directlyDeletedCount = batch.deletedCount,
                confirmedSystemDeletedPaths = confirmedSystemDeletedPaths
            )

            for ((track, rawPath, file) in candidateEntries) {
                if (!file.exists()) {
                    val lrcCandidates = collectSafeLrcFilesToDelete(
                        audioFile = file,
                        rawPath = rawPath,
                        track = track,
                        baseDir = baseDir,
                        plannedDeleteCanonicalPaths = plannedDeleteCanonicalPaths
                    )
                    deletedPaths.add(rawPath)
                    deletedPaths.add(file.absolutePath)
                    scannedPaths.add(file.absolutePath)
                    tracksDeletedFromDisk.add(track)
                    track.coverUrl?.takeIf { it.isNotBlank() }?.let { candidateCoverPaths.add(it) }

                    for (lrcFile in lrcCandidates) {
                        if (ScopedMediaStoreHelper.tryDeleteSidecarFile(ctx, lrcFile)) {
                            deletedLrcCount++
                            scannedPaths.add(lrcFile.absolutePath)
                        }
                    }
                }
            }
        }

        val movedTrackUpdates = mutableMapOf<String, TrackMetadata>()
        val unmovedPlaylistTracks = mutableListOf<TrackMetadata>()
        if (playlistDir != null && playlistDir.exists() && playlistDir.isDirectory) {
            if (!deleteDownloadedFiles) {
                val remainingAudio = playlistDir.walkTopDown()
                    .filter { it.isFile && it.extension.lowercase() in audioExtensions }
                    .toList()

                for (remFile in remainingAudio) {
                    val oldCanonical = runCatching { remFile.canonicalFile }.getOrNull() ?: continue
                    if (!PlaylistOrderLogic.isPathInsideDirectory(baseDir, oldCanonical)) continue
                    val oldPath = oldCanonical.absolutePath
                    val lrcToMove = LrcParser.resolveLocalLrcFile(oldCanonical)
                        ?: File(oldCanonical.parentFile, "${oldCanonical.nameWithoutExtension}.lrc")
                            .takeIf { it.isFile }

                    val destFile = resolveNonCollidingTarget(baseDir, oldCanonical.name)
                    if (oldCanonical.renameTo(destFile)) {
                        if (lrcToMove != null && lrcToMove.exists() && lrcToMove.isFile &&
                            PlaylistOrderLogic.isPathInsideDirectory(baseDir, lrcToMove.canonicalFile)
                        ) {
                            val destLrc = File(baseDir, "${destFile.nameWithoutExtension}.lrc")
                            if (!destLrc.exists()) {
                                lrcToMove.renameTo(destLrc)
                            }
                        }

                        val cached = cache.remove(oldPath) ?: cache.entries.firstOrNull {
                            runCatching { File(it.key).canonicalPath == oldPath }.getOrDefault(false)
                        }?.let { cache.remove(it.key) }

                        val baseMeta = resolveTrackMetaForMove(cached, oldPath, destFile)
                        val updatedTrack = baseMeta.copy(
                            sourceUrl = destFile.absolutePath,
                            sourceId = destFile.absolutePath
                        )
                        cache[destFile.absolutePath] = CachedTrack(destFile.lastModified(), destFile.length(), updatedTrack)
                        movedTrackUpdates[oldPath] = updatedTrack
                        scannedPaths.add(oldPath)
                        scannedPaths.add(destFile.absolutePath)
                        RecentlyPlayedManager.updateTrackPath(oldPath, updatedTrack)
                        MusicPlayerManager.updateTrackPath(oldPath, updatedTrack)
                    } else {
                        val existingMeta = resolveTrackMetaForMove(cache[oldPath], oldPath, oldCanonical)
                        unmovedPlaylistTracks.add(existingMeta)
                    }
                }
            }
            cleanupLeftoverPlaylistSidecars(
                playlistDir = playlistDir,
                baseDir = baseDir,
                removeOrphanLrc = deleteDownloadedFiles,
                context = ctx
            )
            deleteEmptyDirectoriesRecursively(playlistDir, baseDir)
        }

        val remainingTracksSnapshot = mutationMutex.withLock {
            val canonicalDeleted = deletedPaths
                .mapNotNull { runCatching { File(it).canonicalPath }.getOrNull() }
                .toSet()
            val cacheKeysToRemove = cache.keys.filter { k ->
                k in deletedPaths || runCatching { File(k).canonicalPath in canonicalDeleted }.getOrDefault(false)
            }
            cacheKeysToRemove.forEach { cache.remove(it) }

            val updatedList = _tracks.value.mapNotNull { track ->
                val src = track.sourceUrl
                val canon = src?.let { runCatching { File(it).canonicalPath }.getOrNull() }
                when {
                    src != null && (src in deletedPaths || (canon != null && canon in canonicalDeleted)) -> null
                    canon != null && movedTrackUpdates.containsKey(canon) -> movedTrackUpdates[canon]
                    src != null && movedTrackUpdates.containsKey(src) -> movedTrackUpdates[src]
                    else -> track
                }
            }
            val sorted = sortFiles(updatedList)
            _tracks.value = sorted
            _trackCount.value = sorted.size
            sorted
        }

        val removedUserRecord = UserPlaylistStore.deletePlaylist(cleanName)
        if (deleteDownloadedFiles || unmovedPlaylistTracks.isEmpty()) {
            PlaylistOrderStore.removePlaylist(cleanName)
        } else {
            PlaylistOrderStore.replaceWithExclusions(cleanName, unmovedPlaylistTracks)
        }
        RecentlyPlayedManager.removePlaylistAndAwait(cleanName)

        for (deletedTrack in tracksDeletedFromDisk) {
            PlaylistOrderStore.removeGlobally(deletedTrack)
            UserPlaylistStore.removeTrackGlobally(deletedTrack)
        }

        RecentlyPlayedManager.removeTracksAndAwait(plan.orphanTracksToRemoveFromRecentsAndQueue)
        MusicPlayerManager.removeTracksFromQueue(plan.orphanTracksToRemoveFromRecentsAndQueue)

        if (coversDir != null && candidateCoverPaths.isNotEmpty()) {
            val stillReferencedCovers = buildSet {
                remainingTracksSnapshot.mapNotNull { it.coverUrl }.forEach { add(it) }
                UserPlaylistStore.playlists.value.flatMap { it.tracks }.mapNotNull { it.coverUrl }.forEach { add(it) }
            }
            for (coverUrl in candidateCoverPaths) {
                if (coverUrl in stillReferencedCovers) continue
                val rawCoverPath = coverUrl.removePrefix("file://")
                if (rawCoverPath.isBlank()) continue
                val coverFile = runCatching { File(rawCoverPath).canonicalFile }.getOrNull() ?: continue
                if (PlaylistOrderLogic.isPathInsideDirectory(coversDir, coverFile) && coverFile.isFile) {
                    coverFile.delete()
                }
            }
        }

        persistIndex()

        if (::appContext.isInitialized && scannedPaths.isNotEmpty()) {
            MediaScannerConnection.scanFile(
                appContext,
                scannedPaths.distinct().toTypedArray(),
                null,
                null
            )
        }

        val existedInPlaylists = allPlaylists.keys.any { it.equals(cleanName, ignoreCase = true) } ||
            allPlaylists.values.any { it.name.equals(cleanName, ignoreCase = true) }
        val unremovedFromDisk = if (deleteDownloadedFiles) {
            plan.tracksToDeleteFromDisk.any { t ->
                val src = t.sourceUrl
                !src.isNullOrBlank() && File(src).exists()
            }
        } else {
            false
        }
        PlaylistDeletionResult(
            playlistDeleted = !unremovedFromDisk && (existedInPlaylists || removedUserRecord != null || playlistDir != null),
            deletedAudioCount = deletedAudioCount,
            deletedLrcCount = deletedLrcCount
        )
    }

    private fun resolveTrackMetaForMove(
        cached: CachedTrack?,
        oldPath: String,
        targetFile: File
    ): TrackMetadata {
        return cached?.metadata
            ?: _tracks.value.firstOrNull {
                it.sourceUrl == oldPath ||
                    runCatching { it.sourceUrl?.let { s -> File(s).canonicalPath } == oldPath }
                        .getOrDefault(false)
            }
            ?: if (::appContext.isInitialized) {
                fastMetadataFromFile(targetFile)
            } else {
                TrackMetadata(
                    title = targetFile.nameWithoutExtension,
                    artists = listOf("Unknown Artist"),
                    sourceUrl = targetFile.absolutePath,
                    sourceId = targetFile.absolutePath,
                    sourceProvider = "local"
                )
            }
    }

    private fun resolvePlaylistFolder(baseDir: File, playlistName: String): File? {
        if (!baseDir.exists() || !baseDir.isDirectory) return null
        val direct = File(baseDir, playlistName)
        if (direct.isDirectory && PlaylistOrderLogic.isPathInsideDirectory(baseDir, direct)) {
            return direct.canonicalFile
        }
        return baseDir.listFiles()
            ?.firstOrNull {
                it.isDirectory &&
                    it.name.equals(playlistName, ignoreCase = true) &&
                    PlaylistOrderLogic.isPathInsideDirectory(baseDir, it)
            }
            ?.canonicalFile
    }

    private fun collectSafeLrcFilesToDelete(
        audioFile: File,
        rawPath: String,
        track: TrackMetadata,
        baseDir: File,
        plannedDeleteCanonicalPaths: Set<String>
    ): List<File> {
        val exactStemPaths = (
            PlaylistDeletionLogic.lrcPathsForAudioFile(audioFile.absolutePath) +
                PlaylistDeletionLogic.lrcPathsForAudioFile(rawPath)
            ).distinct()
        val resolvedLrc = LrcParser.resolveLocalLrcFile(audioFile, track.title, track.primaryArtist)
        val candidates = (exactStemPaths.map { File(it) } + listOfNotNull(resolvedLrc))
            .mapNotNull { runCatching { it.canonicalFile }.getOrNull() }
            .distinctBy { it.absolutePath }

        return candidates.filter { lrc ->
            if (!lrc.exists() || !lrc.isFile) return@filter false
            if (!PlaylistOrderLogic.isPathInsideDirectory(baseDir, lrc)) return@filter false
            val parent = lrc.parentFile ?: return@filter false
            val ownedBySurvivingAudio = parent.listFiles()?.any { sibling ->
                sibling.isFile &&
                    sibling.extension.lowercase() in audioExtensions &&
                    sibling.canonicalPath != audioFile.canonicalPath &&
                    sibling.canonicalPath !in plannedDeleteCanonicalPaths &&
                    sibling.nameWithoutExtension.equals(lrc.nameWithoutExtension, ignoreCase = true)
            } == true
            !ownedBySurvivingAudio
        }
    }

    private fun cleanupLeftoverPlaylistSidecars(
        playlistDir: File,
        baseDir: File,
        removeOrphanLrc: Boolean,
        context: Context?
    ) {
        if (!playlistDir.exists() || !playlistDir.isDirectory) return
        if (!PlaylistOrderLogic.isPathInsideDirectory(baseDir, playlistDir)) return
        playlistDir.walkTopDown()
            .filter { it.isFile }
            .forEach { file ->
                val ext = file.extension.lowercase()
                val shouldDelete = ext == "tmp" || (removeOrphanLrc && ext == "lrc")
                if (shouldDelete && PlaylistOrderLogic.isPathInsideDirectory(baseDir, file)) {
                    val hasSiblingAudio = file.parentFile?.listFiles()?.any { sibling ->
                        sibling.isFile &&
                            sibling.extension.lowercase() in audioExtensions &&
                            sibling.nameWithoutExtension.equals(file.nameWithoutExtension, ignoreCase = true)
                    } == true
                    if (!hasSiblingAudio) {
                        ScopedMediaStoreHelper.tryDeleteSidecarFile(context, file)
                    }
                }
            }
    }

    private fun deleteEmptyDirectoriesRecursively(dir: File, baseDir: File) {
        if (!dir.exists() || !dir.isDirectory) return
        if (!PlaylistOrderLogic.isPathInsideDirectory(baseDir, dir)) return
        dir.listFiles()?.forEach { child ->
            if (child.isDirectory) {
                deleteEmptyDirectoriesRecursively(child, baseDir)
            }
        }
        if (dir.listFiles()?.isEmpty() == true) {
            dir.delete()
        }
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
        pendingRescan.set(true)
        if (force) {
            pendingForceRescan.set(true)
        }
        if (!scanMutex.tryLock()) {
            return@withContext
        }
        _isScanning.value = true
        try {
            while (pendingRescan.getAndSet(false)) {
                val passForce = pendingForceRescan.getAndSet(false)
                performScanPass(passForce)
            }
        } finally {
            _isScanning.value = false
            scanMutex.unlock()
        }
    }

    private suspend fun performScanPass(force: Boolean) {
        val outputDir = AppConfig.options.value.outputDir
        val normalizedOutputDir = LibraryScanLogic.normalizeAndroidStoragePath(outputDir)
        val candidateDirs = listOf(File(outputDir), File(normalizedOutputDir))
            .distinctBy { it.absolutePath }

        val walkedPaths = candidateDirs
            .filter { it.exists() && it.isDirectory }
            .flatMap { dir ->
                runCatching {
                    dir.walkTopDown()
                        .filter { LibraryScanLogic.isAudioFile(it) }
                        .map { it.absolutePath }
                        .toList()
                }.getOrDefault(emptyList())
            }

        val mediaStorePaths = queryMediaStoreAudioInDirectory(normalizedOutputDir)
        val mergedPaths = LibraryScanLogic.mergeDiscoveredAudioPaths(
            baseOutputDir = outputDir,
            walkedPaths = walkedPaths,
            mediaStorePaths = mediaStorePaths
        )

        val files = mergedPaths
            .map(::File)
            .filter { it.exists() && it.isFile }

        if (files.isEmpty()) {
            mutationMutex.withLock {
                _tracks.value = emptyList()
                _trackCount.value = 0
            }
            persistIndex()
            return
        }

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
            return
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
    }

    private fun queryMediaStoreAudioInDirectory(normalizedBaseDir: String): List<String> {
        if (!::appContext.isInitialized || normalizedBaseDir.isBlank()) return emptyList()
        val results = mutableListOf<String>()
        val projection = arrayOf(MediaStore.Audio.Media.DATA)
        val sdcardAlias = if (normalizedBaseDir.startsWith("/storage/emulated/0")) {
            "/sdcard" + normalizedBaseDir.removePrefix("/storage/emulated/0")
        } else {
            normalizedBaseDir
        }
        val selection = "(${MediaStore.Audio.Media.DATA} LIKE ? OR ${MediaStore.Audio.Media.DATA} LIKE ?)"
        val selectionArgs = arrayOf("$normalizedBaseDir/%", "$sdcardAlias/%")
        runCatching {
            appContext.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                if (dataCol < 0) return@use
                while (cursor.moveToNext()) {
                    cursor.getString(dataCol)
                        ?.takeIf { it.isNotBlank() }
                        ?.let(results::add)
                }
            }
        }
        return results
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
                val artistsArr = obj.optJSONArray("artists")
                val parsedArtists = if (artistsArr != null && artistsArr.length() > 0) {
                    buildList {
                        for (j in 0 until artistsArr.length()) {
                            artistsArr.optString(j).trim().takeIf { it.isNotEmpty() }?.let(::add)
                        }
                    }.ifEmpty { listOf(artist) }
                } else {
                    listOf(artist)
                }
                val youtubeId = obj.optString("youtubeId").takeIf { it.isNotBlank() }
                val meta = TrackMetadata(
                    title = title,
                    artists = parsedArtists,
                    album = album,
                    albumArtist = artist,
                    durationSeconds = duration,
                    sourceUrl = path,
                    sourceId = path,
                    coverUrl = coverUrl,
                    sourceProvider = "local",
                    youtubeId = youtubeId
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
                        put("artist", t.artistStr)
                        put("artists", JSONArray(t.artists))
                        put("album", t.album)
                        put("duration", t.durationSeconds)
                        put("coverUrl", t.coverUrl ?: "")
                        put("youtubeId", t.youtubeId ?: "")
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
