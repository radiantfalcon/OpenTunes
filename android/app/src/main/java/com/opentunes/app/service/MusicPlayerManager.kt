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
import androidx.media3.exoplayer.ExoPlayer
import com.opentunes.app.core.library.RecentlyPlayedManager
import com.opentunes.app.core.models.TrackMetadata
import com.opentunes.app.core.youtube.YouTubeMusicExtractor
import com.opentunes.app.ui.components.FeedbackTone
import com.opentunes.app.ui.components.LiquidFeedbackManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class RepeatMode {
    OFF, ALL, ONE
}

object MusicPlayerManager {
    private var player: ExoPlayer? = null
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private var progressJob: Job? = null

    private val _currentTrack = MutableStateFlow<TrackMetadata?>(null)
    val currentTrack = _currentTrack.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying = _isPlaying.asStateFlow()

    private val _currentPosition = MutableStateFlow(0L)
    val currentPosition = _currentPosition.asStateFlow()

    private val _duration = MutableStateFlow(0L)
    val duration = _duration.asStateFlow()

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

    private var pendingPlaylist: List<TrackMetadata>? = null
    private var pendingIndex = -1

    fun setFullScreenPlayerVisible(visible: Boolean) {
        _isFullScreenPlayerVisible.value = visible
    }

    fun attachPlayer(exoPlayer: ExoPlayer) {
        player = exoPlayer
        exoPlayer.shuffleModeEnabled = _isShuffle.value
        exoPlayer.repeatMode = toExoRepeatMode(_repeatMode.value)

        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                _isPlaying.value = playing
                if (playing) startProgressTracking() else stopProgressTracking()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    _duration.value = exoPlayer.duration.coerceAtLeast(0L)
                }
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
                    RecentlyPlayedManager.recordPlayed(t)
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                android.util.Log.e("MusicPlayerManager", "Player error: ${error.errorCodeName} (${error.message})", error)
                player?.let { p ->
                    try {
                        val pos = p.currentPosition
                        val idx = p.currentMediaItemIndex
                        p.stop()
                        p.prepare()
                        if (idx in _queue.value.indices) {
                            p.seekTo(idx, pos)
                        }
                        p.play()
                    } catch (e: Exception) {
                        android.util.Log.e("MusicPlayerManager", "Auto-recovery failed: ${e.message}", e)
                    }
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

    private fun toMediaItem(t: TrackMetadata): MediaItem {
        val localFile = File(t.sourceUrl ?: "")
        val mediaUri = if (localFile.exists()) Uri.fromFile(localFile) else Uri.parse(t.sourceUrl ?: "")
        return MediaItem.Builder()
            .setMediaId(t.sourceUrl ?: t.title)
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

    private fun applyPlaylistToPlayer(exo: ExoPlayer, pl: List<TrackMetadata>, idx: Int) {
        val mediaItems = pl.map { toMediaItem(it) }
        try {
            exo.stop()
            exo.clearMediaItems()
            exo.shuffleModeEnabled = _isShuffle.value
            exo.repeatMode = toExoRepeatMode(_repeatMode.value)
            exo.setMediaItems(mediaItems, idx, 0L)
            exo.prepare()
            exo.play()
        } catch (e: Exception) {
            android.util.Log.e("MusicPlayerManager", "Error applying playlist: ${e.message}", e)
        }
    }

    @OptIn(UnstableApi::class)
    private fun startPlaybackService(context: Context) {
        val appCtx = context.applicationContext
        val serviceIntent = Intent(appCtx, MusicPlaybackService::class.java)
        try {
            appCtx.startService(serviceIntent)
        } catch (_: Exception) {
            ContextCompat.startForegroundService(appCtx, serviceIntent)
        }
    }

    private fun tracksMatch(a: TrackMetadata, b: TrackMetadata): Boolean {
        val urlMatch = !a.sourceUrl.isNullOrBlank() && a.sourceUrl == b.sourceUrl
        val idMatch = !a.sourceId.isNullOrBlank() && a.sourceId == b.sourceId
        return urlMatch || idMatch
    }

    fun playTrack(
        context: Context,
        track: TrackMetadata,
        fullPlaylist: List<TrackMetadata> = listOf(track),
        playlistKey: String? = null
    ) {
        val nextList = if (fullPlaylist.isNotEmpty()) fullPlaylist.toList() else listOf(track)
        val index = nextList.indexOfFirst { tracksMatch(it, track) }.coerceAtLeast(0)

        _queue.value = nextList
        _currentQueueIndex.value = index
        _activePlaylistKey.value = playlistKey
        _currentTrack.value = nextList[index]

        startPlaybackService(context)

        val p = player
        if (p != null) {
            applyPlaylistToPlayer(p, nextList, index)
        } else {
            pendingPlaylist = nextList
            pendingIndex = index
            RecentlyPlayedManager.recordPlayed(nextList[index])
        }
    }

    fun resolveAndPlayNext(context: Context, track: TrackMetadata) {
        val appCtx = context.applicationContext
        scope.launch {
            val playable = resolvePlayableTrack(track)
            if (playable != null) {
                playNext(appCtx, playable)
                LiquidFeedbackManager.show("Playing next", FeedbackTone.INFO)
            } else {
                LiquidFeedbackManager.show("Could not resolve audio stream", FeedbackTone.DESTRUCTIVE)
            }
        }
    }

    fun resolveAndAddToQueue(context: Context, track: TrackMetadata) {
        val appCtx = context.applicationContext
        scope.launch {
            val playable = resolvePlayableTrack(track)
            if (playable != null) {
                addToQueue(appCtx, playable)
                LiquidFeedbackManager.show("Added to queue", FeedbackTone.INFO)
            } else {
                LiquidFeedbackManager.show("Could not resolve audio stream", FeedbackTone.DESTRUCTIVE)
            }
        }
    }

    private suspend fun resolvePlayableTrack(track: TrackMetadata): TrackMetadata? = withContext(Dispatchers.IO) {
        val src = track.sourceUrl
        if (!src.isNullOrBlank() && File(src).exists()) {
            return@withContext track
        }
        val ytUrl = track.youtubeUrl ?: src ?: track.youtubeId?.let { "https://www.youtube.com/watch?v=$it" }
        if (ytUrl.isNullOrBlank()) return@withContext null
        try {
            val streamUrl = YouTubeMusicExtractor.getStreamUrl(ytUrl)
            track.copy(sourceUrl = streamUrl, youtubeUrl = ytUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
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
            player?.let { p ->
                val safeIdx = result.insertedAtIndex.coerceIn(0, p.mediaItemCount)
                p.addMediaItem(safeIdx, toMediaItem(track))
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
            player?.addMediaItem(toMediaItem(track)) ?: run {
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
            player?.let { p ->
                if (fromIndex in 0 until p.mediaItemCount && toIndex in 0 until p.mediaItemCount) {
                    p.moveMediaItem(fromIndex, toIndex)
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
            player?.let { p ->
                if (index < p.mediaItemCount) {
                    p.seekTo(index, 0L)
                    p.play()
                }
            } ?: run {
                pendingIndex = index
                RecentlyPlayedManager.recordPlayed(list[index])
            }
        }
    }

    fun syncPlaylistOrder(playlistKey: String, orderedTracks: List<TrackMetadata>) {
        if (_activePlaylistKey.value != playlistKey || orderedTracks.isEmpty()) return
        scope.launch {
            val currentPath = _currentTrack.value?.sourceUrl ?: return@launch
            val newIdx = orderedTracks.indexOfFirst { it.sourceUrl == currentPath }
            if (newIdx < 0) return@launch

            val p = player
            if (p != null && p.mediaItemCount == _queue.value.size) {
                val working = _queue.value.toMutableList()
                for (targetIdx in orderedTracks.indices) {
                    val desiredKey = orderedTracks[targetIdx].sourceUrl
                    val currentPosIdx = working.indexOfFirst { it.sourceUrl == desiredKey }
                    if (currentPosIdx >= 0 && currentPosIdx != targetIdx) {
                        val item = working.removeAt(currentPosIdx)
                        working.add(targetIdx, item)
                        if (currentPosIdx < p.mediaItemCount && targetIdx < p.mediaItemCount) {
                            p.moveMediaItem(currentPosIdx, targetIdx)
                        }
                    }
                }
                _queue.value = working
                _currentQueueIndex.value = p.currentMediaItemIndex.coerceIn(0, working.lastIndex)
            } else {
                _queue.value = orderedTracks
                _currentQueueIndex.value = newIdx
                pendingPlaylist = orderedTracks
                pendingIndex = newIdx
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
                updatedList.forEachIndexed { idx, t ->
                    if (t.sourceUrl == updatedTrack.sourceUrl && idx < p.mediaItemCount) {
                        p.replaceMediaItem(idx, toMediaItem(t))
                    }
                }
            }
        }
    }

    fun removeTrackFromQueue(track: TrackMetadata) {
        scope.launch {
            val state = QueueState(_queue.value, _currentQueueIndex.value)
            val result = PlaybackQueueReducer.removeTrack(state) { candidate ->
                tracksMatch(candidate, track)
            }
            if (result.removedIndices.isEmpty()) return@launch

            _queue.value = result.newState.tracks
            _currentQueueIndex.value = result.newState.currentIndex

            val p = player
            if (result.newState.tracks.isEmpty()) {
                _currentTrack.value = null
                _activePlaylistKey.value = null
                _isPlaying.value = false
                _currentPosition.value = 0L
                _duration.value = 0L
                _isFullScreenPlayerVisible.value = false
                pendingPlaylist = null
                pendingIndex = -1
                p?.stop()
                p?.clearMediaItems()
                return@launch
            }

            if (p != null) {
                result.removedIndices.sortedDescending().forEach { idx ->
                    if (idx in 0 until p.mediaItemCount) {
                        p.removeMediaItem(idx)
                    }
                }
                if (result.currentTrackChanged && result.newState.currentIndex in result.newState.tracks.indices) {
                    val nextTrack = result.newState.tracks[result.newState.currentIndex]
                    _currentTrack.value = nextTrack
                    _currentPosition.value = 0L
                    if (result.newState.currentIndex < p.mediaItemCount) {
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
        player?.seekTo(positionMs)
        _currentPosition.value = positionMs
    }

    fun skipNext() {
        val list = _queue.value
        player?.let {
            if (it.hasNextMediaItem()) {
                it.seekToNextMediaItem()
            } else if (list.isNotEmpty()) {
                it.seekTo(0, 0L)
            }
        }
    }

    fun skipPrevious() {
        val list = _queue.value
        player?.let {
            if (it.hasPreviousMediaItem()) {
                it.seekToPreviousMediaItem()
            } else if (list.isNotEmpty()) {
                it.seekTo(0, 0L)
            }
        }
    }

    fun toggleShuffle(context: Context? = null, availableTracks: List<TrackMetadata>? = null) {
        val nextShuffle = !_isShuffle.value
        _isShuffle.value = nextShuffle
        player?.shuffleModeEnabled = nextShuffle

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
    }

    private fun toExoRepeatMode(mode: RepeatMode): Int {
        return when (mode) {
            RepeatMode.OFF -> Player.REPEAT_MODE_OFF
            RepeatMode.ALL -> Player.REPEAT_MODE_ALL
            RepeatMode.ONE -> Player.REPEAT_MODE_ONE
        }
    }

    private fun startProgressTracking() {
        stopProgressTracking()
        progressJob = scope.launch {
            while (isActive) {
                player?.let {
                    _currentPosition.value = it.currentPosition.coerceAtLeast(0L)
                    _duration.value = it.duration.coerceAtLeast(0L)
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
