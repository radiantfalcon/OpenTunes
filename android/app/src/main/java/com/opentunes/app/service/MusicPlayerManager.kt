package com.opentunes.app.service

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import com.opentunes.app.core.library.LibraryRepository
import com.opentunes.app.core.library.PlaylistCatalogLogic
import com.opentunes.app.core.library.RecentlyPlayedManager
import com.opentunes.app.core.models.TrackMetadata
import com.opentunes.app.core.youtube.InnerTubeStreamResolver
import com.opentunes.app.ui.components.FeedbackTone
import com.opentunes.app.ui.components.LiquidFeedbackManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

enum class RepeatMode {
    OFF, ALL, ONE
}

data class PlaybackClockAnchor(
    val positionMs: Long = 0L,
    val elapsedRealtimeNanos: Long = 0L,
    val isPlaying: Boolean = false,
    val playbackSpeed: Float = 1.0f,
    val durationMs: Long = 0L
)

@UnstableApi
private class DeterministicShuffleOrder(private val order: IntArray) : ShuffleOrder {
    private val indexInOrder = IntArray(order.size) { 0 }.also { map ->
        for (i in order.indices) {
            val idx = order[i]
            if (idx in map.indices) map[idx] = i
        }
    }

    override fun getLength(): Int = order.size

    override fun getNextIndex(index: Int): Int {
        if (order.isEmpty() || index !in indexInOrder.indices) return -1
        val pos = indexInOrder[index] + 1
        return if (pos < order.size) order[pos] else -1
    }

    override fun getPreviousIndex(index: Int): Int {
        if (order.isEmpty() || index !in indexInOrder.indices) return -1
        val pos = indexInOrder[index] - 1
        return if (pos >= 0) order[pos] else -1
    }

    override fun getLastIndex(): Int = if (order.isEmpty()) -1 else order.last()
    override fun getFirstIndex(): Int = if (order.isEmpty()) -1 else order.first()

    override fun cloneAndInsert(insertionIndex: Int, insertionCount: Int): ShuffleOrder {
        val next = IntArray(order.size + insertionCount)
        var k = 0
        for (v in order) {
            next[k++] = if (v >= insertionIndex) v + insertionCount else v
        }
        for (i in 0 until insertionCount) {
            next[k++] = insertionIndex + i
        }
        return DeterministicShuffleOrder(next)
    }

    override fun cloneAndRemove(indexFrom: Int, indexToExclusive: Int): ShuffleOrder {
        val count = indexToExclusive - indexFrom
        val filtered = order.filter { it < indexFrom || it >= indexToExclusive }
            .map { if (it >= indexToExclusive) it - count else it }
            .toIntArray()
        return DeterministicShuffleOrder(filtered)
    }

    override fun cloneAndClear(): ShuffleOrder = DeterministicShuffleOrder(IntArray(0))
}

object MusicPlayerManager {
    private const val STREAM_SCHEME = "opentunes"
    private const val STREAM_HOST = "stream"

    private var player: ExoPlayer? = null
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private var progressJob: Job? = null
    private var preWarmJob: Job? = null
    private val streamTrackRegistry = ConcurrentHashMap<String, TrackMetadata>()
    private val forceRefreshNextKeys = ConcurrentHashMap<String, Boolean>()
    private var lastRetriedStreamKey: String? = null

    private val _currentTrack = MutableStateFlow<TrackMetadata?>(null)
    val currentTrack = _currentTrack.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying = _isPlaying.asStateFlow()

    private val _currentPosition = MutableStateFlow(0L)
    val currentPosition = _currentPosition.asStateFlow()

    private val _duration = MutableStateFlow(0L)
    val duration = _duration.asStateFlow()

    private val _clockAnchor = MutableStateFlow(PlaybackClockAnchor())
    val clockAnchor = _clockAnchor.asStateFlow()

    private val _isShuffle = MutableStateFlow(false)
    val isShuffle = _isShuffle.asStateFlow()

    private val _repeatMode = MutableStateFlow(RepeatMode.OFF)
    val repeatMode = _repeatMode.asStateFlow()

    private val _isFullScreenPlayerVisible = MutableStateFlow(false)
    val isFullScreenPlayerVisible = _isFullScreenPlayerVisible.asStateFlow()

    private val _queue = MutableStateFlow<List<TrackMetadata>>(emptyList())
    val queue = _queue.asStateFlow()

    private val _currentQueueIndex = MutableStateFlow(-1)
    val currentQueueIndex = _currentQueueIndex.asStateFlow()

    private val _activePlaylistKey = MutableStateFlow<String?>(null)
    val activePlaylistKey = _activePlaylistKey.asStateFlow()

    private var shuffleSession: ShuffleSession? = null
    private var suppressAutoTransitionSync = false
    private var pendingPlaylist: List<TrackMetadata>? = null
    private var pendingIndex = -1

    fun setFullScreenPlayerVisible(visible: Boolean) {
        _isFullScreenPlayerVisible.value = visible
    }

    @OptIn(UnstableApi::class)
    fun attachPlayer(exoPlayer: ExoPlayer) {
        player = exoPlayer
        exoPlayer.shuffleModeEnabled = _isShuffle.value
        exoPlayer.repeatMode = toExoRepeatMode(_repeatMode.value)

        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                _isPlaying.value = playing
                emitClockAnchor(exoPlayer, overridePlaying = playing)
                if (playing) startProgressTracking() else stopProgressTracking()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    _duration.value = exoPlayer.duration.coerceAtLeast(0L)
                    emitClockAnchor(exoPlayer)
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                _currentPosition.value = newPosition.positionMs.coerceAtLeast(0L)
                emitClockAnchor(exoPlayer, overridePosMs = newPosition.positionMs.coerceAtLeast(0L))
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                _isShuffle.value = shuffleModeEnabled
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                _repeatMode.value = when (repeatMode) {
                    Player.REPEAT_MODE_ONE -> RepeatMode.ONE
                    Player.REPEAT_MODE_ALL -> RepeatMode.ALL
                    else -> RepeatMode.OFF
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val currentList = _queue.value
                val currentIdx = exoPlayer.currentMediaItemIndex
                if (currentIdx in currentList.indices) {
                    _currentQueueIndex.value = currentIdx
                    val t = currentList[currentIdx]
                    _currentTrack.value = t
                    _duration.value = exoPlayer.duration.coerceAtLeast(0L)
                    _currentPosition.value = 0L
                    emitClockAnchor(exoPlayer, overridePosMs = 0L)

                    if (_isShuffle.value && !suppressAutoTransitionSync) {
                        shuffleSession = shuffleSession?.onSelectQueueIndexManually(currentIdx)
                            ?: ShuffleSession.create(currentList.size, currentIdx)
                    }
                    suppressAutoTransitionSync = false
                    lastRetriedStreamKey = null
                    RecentlyPlayedManager.recordPlayed(t, playlistName = _activePlaylistKey.value)
                    schedulePreWarmNextTrack()
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                android.util.Log.e("MusicPlayerManager", "Player error: ${error.errorCodeName} (${error.message})", error)
                val p = player ?: return
                val failedTrack = _currentTrack.value
                val streamKey = failedTrack?.let { InnerTubeStreamResolver.canonicalKeyForTrack(it) }
                if (failedTrack != null && streamKey != null && lastRetriedStreamKey != streamKey) {
                    lastRetriedStreamKey = streamKey
                    InnerTubeStreamResolver.invalidateTrack(failedTrack)
                    forceRefreshNextKeys[streamKey] = true
                    try {
                        val pos = p.currentPosition.coerceAtLeast(0L)
                        val idx = p.currentMediaItemIndex
                        p.stop()
                        if (idx in _queue.value.indices && idx < p.mediaItemCount) {
                            p.seekTo(idx, pos)
                        }
                        p.prepare()
                        p.play()
                    } catch (e: Exception) {
                        android.util.Log.e("MusicPlayerManager", "Stream auto-recovery failed: ${e.message}", e)
                    }
                } else {
                    LiquidFeedbackManager.show("Playback error — tap to retry", FeedbackTone.DESTRUCTIVE)
                }
            }
        })

        pendingPlaylist?.let { pl ->
            if (pl.isNotEmpty()) {
                val idx = pendingIndex.coerceIn(0, pl.lastIndex)
                applyPlaylistToPlayer(exoPlayer, pl, idx)
            }
            pendingPlaylist = null
            pendingIndex = -1
        }
    }

    @OptIn(UnstableApi::class)
    fun resolveDataSpec(uri: Uri, currentSpec: DataSpec): DataSpec {
        if (uri.scheme != STREAM_SCHEME) return currentSpec
        val streamKey = uri.getQueryParameter("key")?.takeIf { it.isNotBlank() } ?: return currentSpec
        val track = streamTrackRegistry[streamKey]
            ?: _queue.value.firstOrNull { InnerTubeStreamResolver.canonicalKeyForTrack(it) == streamKey }
            ?: _currentTrack.value
            ?: throw IOException("Missing stream metadata for $streamKey")

        // Unified offline-first parity: prefer downloaded file whenever available
        val offlinePath = LibraryRepository.findLocalMatch(track)?.sourceUrl
        if (!offlinePath.isNullOrBlank()) {
            val offlineFile = File(offlinePath)
            if (offlineFile.exists()) {
                return currentSpec.withUri(Uri.fromFile(offlineFile))
            }
        }

        val force = forceRefreshNextKeys.remove(streamKey) == true
        val resolved = runBlocking(Dispatchers.IO) {
            InnerTubeStreamResolver.resolveAudioEntry(track, forceRefresh = force)
        } ?: throw IOException("Unable to resolve live audio stream for ${track.title}")

        com.opentunes.app.core.youtube.StreamLatencyTracer.markT2StreamResolved(
            trackTitle = track.title,
            detail = "client=${resolved.clientName} mime=${resolved.mimeType} bps=${resolved.bitrateBps}",
            streamUrl = resolved.streamUrl
        )
        val headers = resolved.mediaHeaders.ifEmpty {
            InnerTubeStreamResolver.resolveMediaHeadersForUrl(resolved.streamUrl)
        }
        return currentSpec.withUri(Uri.parse(resolved.streamUrl))
            .withAdditionalHeaders(headers)
    }

    private fun toMediaItem(
        t: TrackMetadata,
        libraryIndex: PlaylistCatalogLogic.LibraryLookupIndex = LibraryRepository.getLookupIndex()
    ): MediaItem {
        val rawSrc = t.sourceUrl?.trim()
        val isLocalPath = !rawSrc.isNullOrBlank() &&
            !rawSrc.startsWith("http://", ignoreCase = true) &&
            !rawSrc.startsWith("https://", ignoreCase = true)
        val directLocal = if (isLocalPath && rawSrc != null) {
            if (libraryIndex.hasSourcePath(rawSrc) || File(rawSrc).exists()) {
                File(rawSrc)
            } else {
                null
            }
        } else {
            null
        }
        val offlineMatch = directLocal ?: libraryIndex.findMatch(t)?.sourceUrl
            ?.takeIf { it.isNotBlank() }
            ?.let(::File)

        val canonicalKey = InnerTubeStreamResolver.canonicalKeyForTrack(t)
        val mediaUri = if (offlineMatch != null) {
            Uri.fromFile(offlineMatch)
        } else {
            if (streamTrackRegistry.size > 512) {
                val activeQueueKeys = _queue.value
                    .mapTo(HashSet()) { InnerTubeStreamResolver.canonicalKeyForTrack(it) }
                streamTrackRegistry.keys.removeAll { it !in activeQueueKeys }
                if (streamTrackRegistry.size > 512) {
                    val toRemove = streamTrackRegistry.keys.take(streamTrackRegistry.size - 256)
                    toRemove.forEach { streamTrackRegistry.remove(it) }
                }
            }
            streamTrackRegistry[canonicalKey] = t
            Uri.Builder()
                .scheme(STREAM_SCHEME)
                .authority(STREAM_HOST)
                .appendQueryParameter("key", canonicalKey)
                .build()
        }

        return MediaItem.Builder()
            .setMediaId(canonicalKey)
            .setUri(mediaUri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(t.title)
                    .setArtist(t.artistStr)
                    .setAlbumTitle(t.album)
                    .setArtworkUri(t.coverUrl?.let { Uri.parse(it) })
                    .build()
            )
            .build()
    }

    @OptIn(UnstableApi::class)
    private fun applyShuffleOrderToPlayer(exo: ExoPlayer) {
        val session = shuffleSession
        if (_isShuffle.value && session != null && session.shuffledOrder.size == exo.mediaItemCount) {
            exo.setShuffleOrder(DeterministicShuffleOrder(session.shuffledOrder.toIntArray()))
        }
    }

    @OptIn(UnstableApi::class)
    private fun applyPlaylistToPlayer(exo: ExoPlayer, pl: List<TrackMetadata>, idx: Int) {
        val libraryIndex = LibraryRepository.getLookupIndex()
        val mediaItems = pl.map { toMediaItem(it, libraryIndex) }
        try {
            exo.stop()
            exo.clearMediaItems()
            exo.shuffleModeEnabled = _isShuffle.value
            exo.repeatMode = toExoRepeatMode(_repeatMode.value)
            exo.setMediaItems(mediaItems, idx, 0L)
            applyShuffleOrderToPlayer(exo)
            exo.prepare()
            exo.play()
            com.opentunes.app.core.youtube.StreamLatencyTracer.markT1EngineDispatch(pl.getOrNull(idx)?.title ?: "")
        } catch (e: Exception) {
            android.util.Log.e("MusicPlayerManager", "Error applying playlist: ${e.message}", e)
        }
    }

    @OptIn(UnstableApi::class)
    fun warmUpService(context: Context) {
        if (player != null) return
        val appCtx = context.applicationContext
        val serviceIntent = Intent(appCtx, MusicPlaybackService::class.java)
        runCatching {
            appCtx.startService(serviceIntent)
        }
    }

    @OptIn(UnstableApi::class)
    private fun startPlaybackService(context: Context) {
        if (player != null) return
        val appCtx = context.applicationContext
        val serviceIntent = Intent(appCtx, MusicPlaybackService::class.java)
        try {
            appCtx.startService(serviceIntent)
        } catch (_: Exception) {
            ContextCompat.startForegroundService(appCtx, serviceIntent)
        }
    }

    private fun tracksMatch(a: TrackMetadata, b: TrackMetadata): Boolean {
        return PlaylistCatalogLogic.sameTrackIdentity(a, b)
    }

    fun playTrack(
        context: Context,
        track: TrackMetadata,
        fullPlaylist: List<TrackMetadata> = listOf(track),
        playlistKey: String? = null
    ) {
        lastRetriedStreamKey = null
        val nextList = if (fullPlaylist.isNotEmpty()) fullPlaylist.toList() else listOf(track)
        val index = nextList.indexOfFirst { tracksMatch(it, track) }.coerceAtLeast(0)

        _queue.value = nextList
        _currentQueueIndex.value = index
        _activePlaylistKey.value = playlistKey
        _currentTrack.value = nextList[index]

        shuffleSession = if (_isShuffle.value) {
            ShuffleSession.create(nextList.size, index)
        } else {
            null
        }

        startPlaybackService(context)

        val p = player
        if (p != null) {
            applyPlaylistToPlayer(p, nextList, index)
            schedulePreWarmNextTrack()
        } else {
            pendingPlaylist = nextList
            pendingIndex = index
            RecentlyPlayedManager.recordPlayed(nextList[index], playlistName = playlistKey)
            schedulePreWarmNextTrack()
        }
    }

    fun resolveAndPlayNext(context: Context, track: TrackMetadata) {
        val appCtx = context.applicationContext
        playNext(appCtx, track)
        LiquidFeedbackManager.show("Playing next", FeedbackTone.INFO)
        scope.launch(Dispatchers.IO) {
            if (LibraryRepository.findLocalMatch(track) == null) {
                InnerTubeStreamResolver.preWarmTrack(track)
            }
        }
    }

    fun resolveAndAddToQueue(context: Context, track: TrackMetadata) {
        val appCtx = context.applicationContext
        addToQueue(appCtx, track)
        LiquidFeedbackManager.show("Added to queue", FeedbackTone.INFO)
        scope.launch(Dispatchers.IO) {
            if (LibraryRepository.findLocalMatch(track) == null) {
                InnerTubeStreamResolver.resolveAudioEntry(track)
            }
        }
    }

    fun playNext(context: Context, track: TrackMetadata) {
        scope.launch {
            val state = QueueState(_queue.value, _currentQueueIndex.value)
            val result = PlaybackQueueReducer.playNext(state, track)
            if (result.shouldStartPlaying) {
                playTrack(context, track)
                return@launch
            }
            _queue.value = result.newState.tracks
            _currentQueueIndex.value = result.newState.currentIndex
            shuffleSession = shuffleSession?.onInsertPlayNext(
                insertedQueueIndex = result.insertedAtIndex,
                newQueueSize = result.newState.tracks.size
            )
            player?.let { p ->
                val safeIdx = result.insertedAtIndex.coerceIn(0, p.mediaItemCount)
                p.addMediaItem(safeIdx, toMediaItem(track))
                applyShuffleOrderToPlayer(p)
                schedulePreWarmNextTrack()
            } ?: run {
                pendingPlaylist = result.newState.tracks
                pendingIndex = result.newState.currentIndex
            }
        }
    }

    fun addToQueue(context: Context, track: TrackMetadata) {
        scope.launch {
            val state = QueueState(_queue.value, _currentQueueIndex.value)
            val result = PlaybackQueueReducer.addToQueue(state, track)
            if (result.shouldStartPlaying) {
                playTrack(context, track)
                return@launch
            }
            _queue.value = result.newState.tracks
            _currentQueueIndex.value = result.newState.currentIndex
            shuffleSession = shuffleSession?.onAddToQueueEnd(
                insertedQueueIndex = result.insertedAtIndex,
                newQueueSize = result.newState.tracks.size
            )
            player?.let { p ->
                p.addMediaItem(toMediaItem(track))
                applyShuffleOrderToPlayer(p)
                schedulePreWarmNextTrack()
            } ?: run {
                pendingPlaylist = result.newState.tracks
                pendingIndex = result.newState.currentIndex
            }
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        scope.launch {
            val state = QueueState(_queue.value, _currentQueueIndex.value)
            val moved = PlaybackQueueReducer.moveItem(state, fromIndex, toIndex)
            if (moved == state) return@launch
            _queue.value = moved.tracks
            _currentQueueIndex.value = moved.currentIndex
            shuffleSession = shuffleSession?.onMoveQueueItem(fromIndex, toIndex)
            player?.let { p ->
                if (fromIndex in 0 until p.mediaItemCount && toIndex in 0 until p.mediaItemCount) {
                    p.moveMediaItem(fromIndex, toIndex)
                    applyShuffleOrderToPlayer(p)
                }
            } ?: run {
                pendingPlaylist = moved.tracks
                pendingIndex = moved.currentIndex
            }
        }
    }

    fun playQueueIndex(index: Int) {
        scope.launch {
            val list = _queue.value
            if (index !in list.indices) return@launch
            _currentQueueIndex.value = index
            _currentTrack.value = list[index]
            _currentPosition.value = 0L
            shuffleSession = shuffleSession?.onSelectQueueIndexManually(index)
            player?.let { p ->
                if (index < p.mediaItemCount) {
                    suppressAutoTransitionSync = true
                    p.seekTo(index, 0L)
                    p.play()
                }
            } ?: run {
                pendingIndex = index
                RecentlyPlayedManager.recordPlayed(list[index], playlistName = _activePlaylistKey.value)
            }
        }
    }

    fun syncPlaylistOrder(playlistKey: String, orderedTracks: List<TrackMetadata>) {
        if (_activePlaylistKey.value != playlistKey || orderedTracks.isEmpty()) return
        scope.launch {
            val current = _currentTrack.value ?: return@launch
            val newIdx = orderedTracks.indexOfFirst { tracksMatch(it, current) }
            if (newIdx < 0) return@launch

            val p = player
            if (p != null && p.mediaItemCount == _queue.value.size) {
                val working = _queue.value.toMutableList()
                for (targetIdx in orderedTracks.indices) {
                    val desired = orderedTracks[targetIdx]
                    val currentPosIdx = working.indexOfFirst { tracksMatch(it, desired) }
                    if (currentPosIdx >= 0 && currentPosIdx != targetIdx) {
                        val item = working.removeAt(currentPosIdx)
                        working.add(targetIdx, item)
                        shuffleSession = shuffleSession?.onMoveQueueItem(currentPosIdx, targetIdx)
                        if (currentPosIdx < p.mediaItemCount && targetIdx < p.mediaItemCount) {
                            p.moveMediaItem(currentPosIdx, targetIdx)
                        }
                    }
                }
                _queue.value = working
                _currentQueueIndex.value = p.currentMediaItemIndex.coerceIn(0, working.lastIndex)
                applyShuffleOrderToPlayer(p)
            } else {
                _queue.value = orderedTracks
                _currentQueueIndex.value = newIdx
                pendingPlaylist = orderedTracks
                pendingIndex = newIdx
                if (_isShuffle.value) {
                    shuffleSession = ShuffleSession.create(orderedTracks.size, newIdx)
                }
            }
        }
    }

    fun updateTrackPath(oldPath: String, updatedTrack: TrackMetadata) {
        scope.launch {
            val oldList = _queue.value
            if (oldList.none { it.sourceUrl == oldPath }) return@launch
            val updatedList = oldList.map { if (it.sourceUrl == oldPath) updatedTrack else it }
            _queue.value = updatedList
            if (_currentTrack.value?.sourceUrl == oldPath) {
                _currentTrack.value = updatedTrack
            }
            if (pendingPlaylist != null) {
                pendingPlaylist = updatedList
            }
            player?.let { p ->
                val currentIdx = p.currentMediaItemIndex
                val currentPos = p.currentPosition.coerceAtLeast(0L)
                updatedList.forEachIndexed { idx, t ->
                    if (t.sourceUrl == updatedTrack.sourceUrl && idx < p.mediaItemCount) {
                        p.replaceMediaItem(idx, toMediaItem(t))
                        if (idx == currentIdx && currentPos > 0L) {
                            suppressAutoTransitionSync = true
                            p.seekTo(idx, currentPos)
                        }
                    }
                }
            }
        }
    }

    fun removeTrackFromQueue(track: TrackMetadata) {
        scope.launch {
            removeTracksFromQueueInternal(listOf(track))
        }
    }

    suspend fun removeTracksFromQueue(tracks: Collection<TrackMetadata>) {
        if (tracks.isEmpty()) return
        removeTracksFromQueueInternal(tracks.toList())
    }

    private suspend fun removeTracksFromQueueInternal(targets: List<TrackMetadata>) {
        if (targets.isEmpty()) return
        withContext(Dispatchers.Main.immediate) {
            val state = QueueState(_queue.value, _currentQueueIndex.value)
            val result = PlaybackQueueReducer.removeTrack(state) { candidate ->
                targets.any { target -> tracksMatch(candidate, target) }
            }
            if (result.removedIndices.isEmpty()) return@withContext

            _queue.value = result.newState.tracks
            _currentQueueIndex.value = result.newState.currentIndex
            shuffleSession = shuffleSession?.onRemoveQueueIndices(
                removedIndices = result.removedIndices,
                newQueueSize = result.newState.tracks.size
            )

            val p = player
            if (result.newState.tracks.isEmpty()) {
                _currentTrack.value = null
                _activePlaylistKey.value = null
                _isPlaying.value = false
                _currentPosition.value = 0L
                _duration.value = 0L
                _isFullScreenPlayerVisible.value = false
                shuffleSession = null
                pendingPlaylist = null
                pendingIndex = -1
                p?.stop()
                p?.clearMediaItems()
                return@withContext
            }

            if (p != null) {
                result.removedIndices.sortedDescending().forEach { idx ->
                    if (idx in 0 until p.mediaItemCount) {
                        p.removeMediaItem(idx)
                    }
                }
                applyShuffleOrderToPlayer(p)
                if (result.currentTrackChanged && result.newState.currentIndex in result.newState.tracks.indices) {
                    val nextTrack = result.newState.tracks[result.newState.currentIndex]
                    _currentTrack.value = nextTrack
                    _currentPosition.value = 0L
                    if (result.newState.currentIndex < p.mediaItemCount) {
                        suppressAutoTransitionSync = true
                        p.seekTo(result.newState.currentIndex, 0L)
                    }
                }
            } else {
                pendingPlaylist = result.newState.tracks
                pendingIndex = result.newState.currentIndex
                if (result.currentTrackChanged && result.newState.currentIndex in result.newState.tracks.indices) {
                    _currentTrack.value = result.newState.tracks[result.newState.currentIndex]
                }
            }
        }
    }

    fun togglePlayPause() {
        player?.let {
            if (it.isPlaying) it.pause() else it.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val dur = _duration.value
        val clamped = if (dur > 0L) positionMs.coerceIn(0L, dur) else positionMs.coerceAtLeast(0L)
        player?.seekTo(clamped)
        _currentPosition.value = clamped
        _clockAnchor.value = PlaybackClockAnchor(
            positionMs = clamped,
            elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos(),
            isPlaying = _isPlaying.value,
            playbackSpeed = player?.playbackParameters?.speed ?: 1.0f,
            durationMs = dur
        )
    }

    fun seekBy(deltaMs: Long) {
        val current = player?.currentPosition ?: _currentPosition.value
        seekTo(current + deltaMs)
    }

    fun skipNext() {
        val list = _queue.value
        if (list.isEmpty()) return
        val p = player ?: return

        if (_isShuffle.value) {
            val session = shuffleSession ?: ShuffleSession.create(list.size, _currentQueueIndex.value.coerceAtLeast(0))
            val res = session.stepNext(repeatAll = _repeatMode.value == RepeatMode.ALL)
            shuffleSession = res.updatedSession
            val targetIdx = res.nextIndex
            if (targetIdx != null && targetIdx in 0 until p.mediaItemCount) {
                suppressAutoTransitionSync = true
                p.seekTo(targetIdx, 0L)
                p.play()
                applyShuffleOrderToPlayer(p)
            }
            return
        }

        val currentIdx = p.currentMediaItemIndex
        val nextIdx = when {
            currentIdx + 1 < list.size -> currentIdx + 1
            _repeatMode.value == RepeatMode.ALL -> 0
            else -> null
        }
        if (nextIdx != null && nextIdx < p.mediaItemCount) {
            suppressAutoTransitionSync = true
            p.seekTo(nextIdx, 0L)
            p.play()
        }
    }

    fun skipPrevious() {
        val list = _queue.value
        if (list.isEmpty()) return
        val p = player ?: return

        if (_isShuffle.value) {
            val session = shuffleSession ?: ShuffleSession.create(list.size, _currentQueueIndex.value.coerceAtLeast(0))
            val res = session.stepPrevious(repeatAll = _repeatMode.value == RepeatMode.ALL)
            shuffleSession = res.updatedSession
            val targetIdx = res.targetIndex
            if (targetIdx != null && targetIdx in 0 until p.mediaItemCount) {
                suppressAutoTransitionSync = true
                p.seekTo(targetIdx, 0L)
                p.play()
                applyShuffleOrderToPlayer(p)
            } else {
                p.seekTo(0L)
                _currentPosition.value = 0L
            }
            return
        }

        val currentIdx = p.currentMediaItemIndex
        val prevIdx = when {
            currentIdx > 0 -> currentIdx - 1
            _repeatMode.value == RepeatMode.ALL -> list.lastIndex
            else -> null
        }
        if (prevIdx != null && prevIdx in 0 until p.mediaItemCount) {
            suppressAutoTransitionSync = true
            p.seekTo(prevIdx, 0L)
            p.play()
        } else {
            p.seekTo(0L)
            _currentPosition.value = 0L
        }
    }

    @OptIn(UnstableApi::class)
    fun toggleShuffle(context: Context? = null, availableTracks: List<TrackMetadata>? = null) {
        val nextShuffle = !_isShuffle.value
        _isShuffle.value = nextShuffle

        val list = _queue.value
        shuffleSession = if (nextShuffle && list.isNotEmpty()) {
            ShuffleSession.create(list.size, _currentQueueIndex.value.coerceAtLeast(0))
        } else {
            null
        }

        player?.let { p ->
            p.shuffleModeEnabled = nextShuffle
            applyShuffleOrderToPlayer(p)
            schedulePreWarmNextTrack()
        }

        if (nextShuffle && _currentTrack.value == null && !availableTracks.isNullOrEmpty() && context != null) {
            val randomTrack = availableTracks.random()
            playTrack(context, randomTrack, availableTracks)
        }
    }

    fun toggleRepeat() {
        val nextMode = when (_repeatMode.value) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        _repeatMode.value = nextMode
        player?.repeatMode = toExoRepeatMode(nextMode)
        schedulePreWarmNextTrack()
    }

    private fun schedulePreWarmNextTrack() {
        preWarmJob?.cancel()
        val list = _queue.value
        val currentIdx = _currentQueueIndex.value
        if (list.isEmpty() || currentIdx !in list.indices) return

        val nextIdx = if (_isShuffle.value) {
            shuffleSession?.peekNextIndex(repeatAll = _repeatMode.value == RepeatMode.ALL)
        } else {
            when {
                currentIdx + 1 < list.size -> currentIdx + 1
                _repeatMode.value == RepeatMode.ALL -> 0
                else -> null
            }
        } ?: return

        val nextTrack = list.getOrNull(nextIdx) ?: return
        val currentTrack = list.getOrNull(currentIdx)
        val src = nextTrack.sourceUrl?.trim()
        if (!src.isNullOrBlank() &&
            !src.startsWith("http://", ignoreCase = true) &&
            !src.startsWith("https://", ignoreCase = true) &&
            File(src).exists()
        ) return
        if (LibraryRepository.findLocalMatch(nextTrack) != null) return

        preWarmJob = scope.launch(Dispatchers.IO) {
            delay(280L)
            while (currentTrack != null && InnerTubeStreamResolver.isResolving(currentTrack)) {
                delay(60L)
            }
            InnerTubeStreamResolver.preWarmTrack(nextTrack)
        }
    }

    private fun toExoRepeatMode(mode: RepeatMode): Int {
        return when (mode) {
            RepeatMode.OFF -> Player.REPEAT_MODE_OFF
            RepeatMode.ALL -> Player.REPEAT_MODE_ALL
            RepeatMode.ONE -> Player.REPEAT_MODE_ONE
        }
    }

    private fun emitClockAnchor(
        exo: ExoPlayer,
        overridePosMs: Long? = null,
        overridePlaying: Boolean? = null
    ) {
        val pos = overridePosMs ?: exo.currentPosition.coerceAtLeast(0L)
        val dur = exo.duration.coerceAtLeast(0L)
        val playing = overridePlaying ?: exo.isPlaying
        val speed = exo.playbackParameters.speed.coerceIn(0.25f, 3.0f)
        _clockAnchor.value = PlaybackClockAnchor(
            positionMs = pos,
            elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos(),
            isPlaying = playing,
            playbackSpeed = speed,
            durationMs = dur
        )
    }

    private fun startProgressTracking() {
        stopProgressTracking()
        progressJob = scope.launch {
            while (isActive) {
                player?.let {
                    val pos = it.currentPosition.coerceAtLeast(0L)
                    val dur = it.duration.coerceAtLeast(0L)
                    _currentPosition.value = pos
                    _duration.value = dur
                    emitClockAnchor(it, overridePosMs = pos)
                }
                delay(250)
            }
        }
    }

    private fun stopProgressTracking() {
        progressJob?.cancel()
        progressJob = null
    }
}
