package com.opentunes.app.core.download

import android.content.Context
import android.media.MediaScannerConnection
import com.opentunes.app.core.config.AppConfig
import com.opentunes.app.core.library.LibraryRepository
import com.opentunes.app.core.library.PlaylistCatalogLogic
import com.opentunes.app.core.lyrics.LrcParser
import com.opentunes.app.core.lyrics.LyricsFetcher
import com.opentunes.app.core.matcher.AudioMatcher
import com.opentunes.app.core.models.DownloadTask
import com.opentunes.app.core.models.PlaylistInfo
import com.opentunes.app.core.models.TrackMetadata
import com.opentunes.app.core.models.TrackStatus
import com.opentunes.app.core.transcoder.AudioTranscoder
import com.opentunes.app.core.youtube.InnerTubeStreamResolver
import com.opentunes.app.core.youtube.YouTubeMusicExtractor
import com.opentunes.app.service.DownloadForegroundService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.max

object DownloadManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var appContext: Context

    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks = _tasks.asStateFlow()

    private val jobMap = ConcurrentHashMap<String, Job>()
    private val pausedMap = ConcurrentHashMap<String, Boolean>()
    private val cancelledMap = ConcurrentHashMap<String, Boolean>()
    private val tempFileMap = ConcurrentHashMap<String, File>()

    // Dynamic concurrency gate respecting AppConfig.options.value.concurrentDownloads (1..5)
    private val slotMutex = Mutex()
    private val slotVersionFlow = MutableStateFlow(0L)
    private var activeSlotCount = 0

    private val httpClient = OkHttpClient.Builder()
        .connectionPool(okhttp3.ConnectionPool(16, 5, TimeUnit.MINUTES))
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun enqueue(track: TrackMetadata, playlistTitle: String = "", index: Int = 1, total: Int = 1) {
        val options = AppConfig.options.value.copy()
        val taskId = UUID.randomUUID().toString()
        val task = DownloadTask(
            id = taskId,
            track = track,
            options = options,
            index = index,
            totalTracks = total,
            playlistTitle = playlistTitle
        )

        _tasks.value = _tasks.value + task
        DownloadForegroundService.startService(appContext)

        val job = scope.launch(start = CoroutineStart.LAZY) {
            processTask(task)
        }
        jobMap[taskId] = job
        job.start()
    }

    fun enqueuePlaylist(playlist: PlaylistInfo) {
        val total = playlist.tracks.size
        for (i in 0 until total) {
            enqueue(
                track = playlist.tracks[i],
                playlistTitle = playlist.title,
                index = i + 1,
                total = total
            )
        }
    }

    fun pauseTask(taskId: String) {
        val task = _tasks.value.find { it.id == taskId } ?: return
        if (isActiveStatus(task.status.value)) {
            pausedMap[taskId] = true
            task.status.value = TrackStatus.PAUSED
            task.speedStr.value = ""
            jobMap.remove(taskId)?.cancel()
            AudioTranscoder.cancel(taskId)
            checkAllFinished()
        }
    }

    fun resumeTask(taskId: String) {
        val task = _tasks.value.find { it.id == taskId } ?: return
        if (task.status.value == TrackStatus.PAUSED) {
            pausedMap[taskId] = false
            cancelledMap[taskId] = false
            task.status.value = TrackStatus.QUEUED
            DownloadForegroundService.startService(appContext)
            val job = scope.launch(start = CoroutineStart.LAZY) {
                processTask(task)
            }
            jobMap[taskId] = job
            job.start()
        }
    }

    fun pauseAll() {
        var pausedAny = false
        for (task in _tasks.value) {
            if (isActiveStatus(task.status.value)) {
                pausedMap[task.id] = true
                task.status.value = TrackStatus.PAUSED
                task.speedStr.value = ""
                jobMap.remove(task.id)?.cancel()
                AudioTranscoder.cancel(task.id)
                pausedAny = true
            }
        }
        if (pausedAny) {
            checkAllFinished()
        }
    }

    fun resumeAll() {
        var resumedAny = false
        for (task in _tasks.value) {
            if (task.status.value == TrackStatus.PAUSED) {
                pausedMap[task.id] = false
                cancelledMap[task.id] = false
                task.status.value = TrackStatus.QUEUED
                val job = scope.launch(start = CoroutineStart.LAZY) {
                    processTask(task)
                }
                jobMap[task.id] = job
                job.start()
                resumedAny = true
            }
        }
        if (resumedAny && ::appContext.isInitialized) {
            DownloadForegroundService.startService(appContext)
        }
    }

    fun cancelAll() {
        val toKeep = mutableListOf<DownloadTask>()
        for (task in _tasks.value) {
            val status = task.status.value
            if (isActiveStatus(status) || status == TrackStatus.PAUSED) {
                cancelledMap[task.id] = true
                pausedMap.remove(task.id)
                task.status.value = TrackStatus.CANCELLED
                task.speedStr.value = ""
                jobMap.remove(task.id)?.cancel()
                AudioTranscoder.cancel(task.id)
                tempFileMap.remove(task.id)?.delete()
            } else if (status == TrackStatus.COMPLETED || status == TrackStatus.SKIPPED) {
                toKeep.add(task)
            }
        }
        _tasks.value = toKeep
        checkAllFinished()
    }

    fun cancelTask(taskId: String) {
        cancelledMap[taskId] = true
        pausedMap.remove(taskId)
        jobMap.remove(taskId)?.cancel()
        AudioTranscoder.cancel(taskId)
        tempFileMap.remove(taskId)?.delete()

        val task = _tasks.value.find { it.id == taskId }
        task?.status?.value = TrackStatus.CANCELLED
        checkAllFinished()
    }

    fun cancelPlaylistTasks(playlistName: String): List<Job> {
        val clean = playlistName.trim()
        if (clean.isEmpty()) return emptyList()
        val cancelledJobs = mutableListOf<Job>()
        for (task in _tasks.value) {
            if (!task.playlistTitle.equals(clean, ignoreCase = true)) continue
            val status = task.status.value
            if (isActiveStatus(status) || status == TrackStatus.PAUSED) {
                cancelledMap[task.id] = true
                pausedMap.remove(task.id)
                task.status.value = TrackStatus.CANCELLED
                task.speedStr.value = ""
                task.etaStr.value = ""
                jobMap.remove(task.id)?.let { job ->
                    job.cancel()
                    cancelledJobs.add(job)
                }
                AudioTranscoder.cancel(task.id)
                tempFileMap.remove(task.id)?.delete()
            }
        }
        if (cancelledJobs.isNotEmpty() || _tasks.value.any { it.playlistTitle.equals(clean, ignoreCase = true) }) {
            checkAllFinished()
        }
        return cancelledJobs
    }

    suspend fun cancelPlaylistTasksAndAwait(playlistName: String) {
        val jobs = cancelPlaylistTasks(playlistName)
        if (jobs.isEmpty()) return
        withTimeoutOrNull(4_000L) {
            for (job in jobs) {
                job.join()
            }
        }
    }

    fun cancelTrackDownloadInPlaylist(playlistName: String, track: TrackMetadata) {
        val clean = playlistName.trim()
        if (clean.isEmpty()) return
        _tasks.value
            .filter { task ->
                val status = task.status.value
                (isActiveStatus(status) || status == TrackStatus.PAUSED) &&
                    task.playlistTitle.equals(clean, ignoreCase = true) &&
                    PlaylistCatalogLogic.sameTrackIdentity(task.track, track)
            }
            .forEach { cancelTask(it.id) }
    }

    fun clearCompleted() {
        _tasks.value = _tasks.value.filter {
            isActiveStatus(it.status.value) || it.status.value == TrackStatus.PAUSED
        }
    }

    private fun isActiveStatus(status: TrackStatus): Boolean {
        return status == TrackStatus.QUEUED ||
            status == TrackStatus.MATCHING ||
            status == TrackStatus.DOWNLOADING ||
            status == TrackStatus.CONVERTING ||
            status == TrackStatus.TAGGING
    }

    private suspend fun acquireSlot(task: DownloadTask): Boolean {
        while (true) {
            currentCoroutineContext().ensureActive()
            if (pausedMap[task.id] == true || cancelledMap[task.id] == true) return false
            val limit = AppConfig.options.value.concurrentDownloads.coerceIn(1, 5)
            var observedVersion = 0L
            val acquired = slotMutex.withLock {
                if (activeSlotCount < limit) {
                    activeSlotCount++
                    true
                } else {
                    observedVersion = slotVersionFlow.value
                    false
                }
            }
            if (acquired) return true
            slotVersionFlow.first { it != observedVersion }
        }
    }

    private suspend fun releaseSlot() {
        slotMutex.withLock {
            if (activeSlotCount > 0) activeSlotCount--
            slotVersionFlow.value = slotVersionFlow.value + 1
        }
    }

    private suspend fun processTask(task: DownloadTask) {
        if (pausedMap[task.id] == true) {
            task.status.value = TrackStatus.PAUSED
            return
        }
        if (cancelledMap[task.id] == true) {
            task.status.value = TrackStatus.CANCELLED
            return
        }

        val destFile = getDestinationFile(task)

        // Skip if already exists and not overwrite; backfill missing .lrc sidecar if requested
        if (destFile.exists() && destFile.length() > 50_000 && !task.options.overwrite) {
            if (task.options.fetchLyrics && task.options.saveLrc &&
                LrcParser.resolveLocalLrcFile(destFile, task.track.title, task.track.primaryArtist) == null
            ) {
                try {
                    val lyr = LyricsFetcher.fetchLyrics(task.track)
                    if (!lyr.syncedLyrics.isNullOrBlank()) {
                        LyricsFetcher.saveLrcFile(lyr.syncedLyrics, destFile)
                    }
                } catch (_: Exception) {}
            }
            registerSkippedExistingFile(destFile, task)
            return
        }

        var tempRawAudio: File? = null
        var slotAcquired = false

        try {
            slotAcquired = acquireSlot(task)
            if (!slotAcquired) {
                task.status.value = if (pausedMap[task.id] == true) TrackStatus.PAUSED else TrackStatus.CANCELLED
                return
            }

            // 1. MATCHING: Get up to 6 ranked candidates
            task.status.value = TrackStatus.MATCHING
            val candidates = AudioMatcher.getRankedCandidates(task.track, limit = 6).toMutableList()
            if (candidates.isEmpty()) {
                val broad = AudioMatcher.getBroadFallbackCandidates(task.track, limit = 4)
                candidates.addAll(broad)
            }

            if (candidates.isEmpty()) {
                task.status.value = TrackStatus.FAILED
                task.errorMessage.value = "No audio candidates found on YouTube"
                return
            }

            var downloadSucceeded = false
            var lastErrorMsg = "Download failed"

            for ((candIdx, candUrl) in candidates.withIndex()) {
                if (isHalted(task)) break

                for (attempt in 1..3) {
                    if (isHalted(task)) break

                    var rawAudio: File? = null
                    try {
                        // Keep status MATCHING while resolving URL so UI does not show false 0.0 MB/s
                        task.status.value = TrackStatus.MATCHING
                        val streamUrl = YouTubeMusicExtractor.getStreamUrl(candUrl)

                        rawAudio = File.createTempFile("raw_audio_", ".tmp")
                        tempRawAudio = rawAudio
                        tempFileMap[task.id] = rawAudio

                        val success = downloadStreamWithProgress(candUrl, streamUrl, rawAudio, task)
                        if (!success || isHalted(task)) {
                            rawAudio.delete()
                            tempFileMap.remove(task.id)
                            if (isHalted(task)) break
                            delay(1000L * attempt)
                            continue
                        }

                        if (rawAudio.length() < 30_000) {
                            rawAudio.delete()
                            tempFileMap.remove(task.id)
                            continue
                        }

                        if (completeDownloadedTrack(rawAudio, destFile, task)) {
                            downloadSucceeded = true
                            break
                        } else {
                            if (destFile.exists()) destFile.delete()
                            rawAudio.delete()
                            tempFileMap.remove(task.id)
                        }
                    } catch (e: CancellationException) {
                        rawAudio?.delete()
                        throw e
                    } catch (e: Exception) {
                        lastErrorMsg = e.message ?: "Candidate $candIdx attempt $attempt error"
                        rawAudio?.delete()
                        tempFileMap.remove(task.id)
                        delay(1000L * attempt)
                    }
                }

                if (downloadSucceeded || isHalted(task)) break
            }

            // Final Fallback
            if (!downloadSucceeded && !isHalted(task)) {
                val broadFallback = AudioMatcher.getBroadFallbackCandidates(task.track, limit = 4)
                    .filter { !candidates.contains(it) }

                for (fallbackUrl in broadFallback) {
                    if (isHalted(task)) break

                    var rawAudio: File? = null
                    try {
                        task.status.value = TrackStatus.MATCHING
                        val streamUrl = YouTubeMusicExtractor.getStreamUrl(fallbackUrl)

                        rawAudio = File.createTempFile("raw_audio_", ".tmp")
                        tempRawAudio = rawAudio
                        tempFileMap[task.id] = rawAudio

                        val success = downloadStreamWithProgress(fallbackUrl, streamUrl, rawAudio, task)
                        if (success && !isHalted(task) && rawAudio.length() >= 30_000) {
                            if (completeDownloadedTrack(rawAudio, destFile, task)) {
                                downloadSucceeded = true
                                break
                            }
                        }
                    } catch (e: CancellationException) {
                        rawAudio?.delete()
                        throw e
                    } catch (e: Exception) {
                        lastErrorMsg = e.message ?: "Fallback candidate error"
                    } finally {
                        rawAudio?.delete()
                        tempFileMap.remove(task.id)
                    }
                }
            }

            if (cancelledMap[task.id] == true) {
                task.status.value = TrackStatus.CANCELLED
                if (destFile.exists()) destFile.delete()
            } else if (pausedMap[task.id] == true) {
                task.status.value = TrackStatus.PAUSED
            } else if (!downloadSucceeded) {
                task.status.value = TrackStatus.FAILED
                task.errorMessage.value = lastErrorMsg
            }
        } catch (e: CancellationException) {
            if (cancelledMap[task.id] == true) {
                task.status.value = TrackStatus.CANCELLED
                if (destFile.exists()) destFile.delete()
            } else if (pausedMap[task.id] == true) {
                task.status.value = TrackStatus.PAUSED
            }
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            task.status.value = TrackStatus.FAILED
            task.errorMessage.value = e.message ?: "Unknown error"
        } finally {
            tempFileMap.remove(task.id)?.delete()
            tempRawAudio?.delete()
            if (slotAcquired) releaseSlot()
            jobMap.remove(task.id)
            checkAllFinished()
        }
    }

    internal fun registerSkippedExistingFile(
        destFile: File,
        task: DownloadTask,
        notifyLibrary: (File, TrackMetadata) -> Unit = { file, meta ->
            LibraryRepository.notifyFileDownloaded(file, meta)
        }
    ) {
        task.status.value = TrackStatus.SKIPPED
        task.progressPercent.value = 100f
        task.outputPath.value = destFile.absolutePath
        task.speedStr.value = ""
        task.etaStr.value = ""
        notifyLibrary(destFile, task.track)
        if (::appContext.isInitialized) {
            MediaScannerConnection.scanFile(
                appContext,
                arrayOf(destFile.absolutePath),
                null,
                null
            )
        }
        checkAllFinished()
    }

    private suspend fun completeDownloadedTrack(
        rawAudio: File,
        destFile: File,
        task: DownloadTask
    ): Boolean {
        if (isHalted(task)) return false

        var plainLyrics: String? = null
        var syncedLyrics: String? = null
        if (task.options.fetchLyrics) {
            try {
                val lyr = LyricsFetcher.fetchLyrics(task.track)
                plainLyrics = lyr.plainLyrics
                syncedLyrics = lyr.syncedLyrics
            } catch (_: Exception) {}
        }

        if (isHalted(task)) return false

        task.status.value = TrackStatus.CONVERTING
        val converted = AudioTranscoder.transcodeAndTag(
            rawAudioFile = rawAudio,
            destFile = destFile,
            track = task.track,
            options = task.options,
            plainLyrics = plainLyrics ?: syncedLyrics,
            cancellationKey = task.id
        )

        if (isHalted(task)) {
            if (destFile.exists()) destFile.delete()
            return false
        }

        if (converted && destFile.exists() && destFile.length() > 10_000) {
            if (task.options.fetchLyrics && task.options.saveLrc && !syncedLyrics.isNullOrBlank()) {
                LyricsFetcher.saveLrcFile(syncedLyrics, destFile)
            }

            if (isHalted(task)) {
                if (destFile.exists()) destFile.delete()
                File(destFile.parentFile, "${destFile.nameWithoutExtension}.lrc").takeIf { it.exists() }?.delete()
                return false
            }

            task.status.value = TrackStatus.COMPLETED
            task.progressPercent.value = 100f
            task.outputPath.value = destFile.absolutePath
            task.speedStr.value = ""
            task.etaStr.value = ""

            if (::appContext.isInitialized) {
                MediaScannerConnection.scanFile(
                    appContext,
                    arrayOf(destFile.absolutePath),
                    null,
                    null
                )
            }

            LibraryRepository.notifyFileDownloaded(destFile, task.track)
            return true
        }
        return false
    }

    private fun isHalted(task: DownloadTask): Boolean {
        return pausedMap[task.id] == true || cancelledMap[task.id] == true
    }

    private fun buildMediaRequest(url: String, fallbackUserAgent: String, rangeHeader: String? = null): Request {
        val headers = InnerTubeStreamResolver.resolveMediaHeadersForUrl(url)
        val builder = Request.Builder().url(url)
        headers.forEach { (k, v) -> builder.header(k, v) }
        if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            builder.header("User-Agent", fallbackUserAgent)
        }
        if (rangeHeader != null) {
            builder.header("Range", rangeHeader)
        }
        return builder.build()
    }

    private suspend fun downloadStreamWithProgress(
        candUrl: String,
        initialStreamUrl: String,
        targetFile: File,
        task: DownloadTask
    ): Boolean = withContext(Dispatchers.IO) {
        val userAgent = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
        var streamUrl = initialStreamUrl

        var totalBytes = -1L
        try {
            val headReq = buildMediaRequest(streamUrl, userAgent, rangeHeader = "bytes=0-0")
            httpClient.newCall(headReq).execute().use { resp ->
                val cr = resp.header("Content-Range")
                if (!cr.isNullOrBlank() && cr.contains("/")) {
                    totalBytes = cr.substringAfter("/").trim().toLongOrNull() ?: -1L
                }
                if (totalBytes <= 0) {
                    totalBytes = resp.body?.contentLength() ?: -1L
                }
            }
        } catch (_: Exception) {}

        val outputStream = FileOutputStream(targetFile)
        var downloadedBytes = 0L
        var lastUpdate = System.currentTimeMillis()
        var bytesSinceLastUpdate = 0L
        var markedDownloading = false

        try {
            if (totalBytes > 0) {
                val chunkSize = 1024 * 1024L
                while (downloadedBytes < totalBytes) {
                    if (isHalted(task)) return@withContext false

                    val endByte = (downloadedBytes + chunkSize - 1).coerceAtMost(totalBytes - 1)
                    var chunkSuccess = false

                    for (chunkAttempt in 1..3) {
                        if (isHalted(task)) return@withContext false
                        try {
                            val chunkReq = buildMediaRequest(
                                streamUrl,
                                userAgent,
                                rangeHeader = "bytes=$downloadedBytes-$endByte"
                            )

                            var chunkHttpCode: Int
                            var isEntireStream = false
                            httpClient.newCall(chunkReq).execute().use { chunkResp ->
                                chunkHttpCode = chunkResp.code
                                if (chunkResp.isSuccessful || chunkResp.code == 206) {
                                    isEntireStream = chunkResp.code == 200
                                    chunkResp.body?.byteStream()?.use { input ->
                                        val buffer = ByteArray(65536)
                                        var read: Int
                                        while (input.read(buffer).also { read = it } != -1) {
                                            if (isHalted(task)) return@withContext false
                                            if (!markedDownloading) {
                                                markedDownloading = true
                                                task.status.value = TrackStatus.DOWNLOADING
                                                lastUpdate = System.currentTimeMillis()
                                            }
                                            outputStream.write(buffer, 0, read)
                                            downloadedBytes += read
                                            bytesSinceLastUpdate += read

                                            val now = System.currentTimeMillis()
                                            if (now - lastUpdate >= 250) {
                                                val durationSec = (now - lastUpdate) / 1000.0
                                                val speed = if (durationSec > 0) bytesSinceLastUpdate / durationSec else 0.0
                                                val speedMb = speed / (1024.0 * 1024.0)
                                                val remainingBytes = (totalBytes - downloadedBytes).coerceAtLeast(0L)
                                                val etaSec = if (speed > 0) (remainingBytes / speed).toInt() else 0

                                                task.progressPercent.value = (downloadedBytes.toFloat() / totalBytes) * 100f
                                                task.speedStr.value = String.format(Locale.US, "%.1f MB/s", speedMb)
                                                task.etaStr.value = "${etaSec}s"

                                                lastUpdate = now
                                                bytesSinceLastUpdate = 0L
                                            }
                                        }
                                        chunkSuccess = true
                                    }
                                }
                            }

                            if (!chunkSuccess) {
                                if (chunkHttpCode == 403 || chunkHttpCode == 410) {
                                    try {
                                        val newUrl = YouTubeMusicExtractor.getStreamUrl(candUrl, forceRefresh = true)
                                        if (newUrl.isNotBlank()) streamUrl = newUrl
                                    } catch (_: Exception) {}
                                }
                                delay(400L * chunkAttempt)
                                continue
                            }

                            if (isEntireStream) {
                                downloadedBytes = totalBytes
                                break
                            }
                            break
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            if (isHalted(task)) return@withContext false
                            if (chunkAttempt == 3) break
                            delay(400L * chunkAttempt)
                        }
                    }

                    if (!chunkSuccess && downloadedBytes < totalBytes) break
                }
            }

            if (downloadedBytes == 0L || (totalBytes > 0 && downloadedBytes < totalBytes)) {
                for (fallbackAttempt in 1..3) {
                    if (isHalted(task)) return@withContext false
                    try {
                        val req = buildMediaRequest(streamUrl, userAgent)
                        var fallbackCode: Int
                        var fallbackOk = false
                        httpClient.newCall(req).execute().use { resp ->
                            fallbackCode = resp.code
                            if (resp.isSuccessful) {
                                resp.body?.byteStream()?.use { input ->
                                    val buffer = ByteArray(65536)
                                    var read: Int
                                    while (input.read(buffer).also { read = it } != -1) {
                                        if (isHalted(task)) return@withContext false
                                        if (!markedDownloading) {
                                            markedDownloading = true
                                            task.status.value = TrackStatus.DOWNLOADING
                                            lastUpdate = System.currentTimeMillis()
                                        }
                                        outputStream.write(buffer, 0, read)
                                        downloadedBytes += read
                                        bytesSinceLastUpdate += read

                                        val now = System.currentTimeMillis()
                                        if (now - lastUpdate >= 250) {
                                            val durationSec = (now - lastUpdate) / 1000.0
                                            val speed = if (durationSec > 0) bytesSinceLastUpdate / durationSec else 0.0
                                            val speedMb = speed / (1024.0 * 1024.0)

                                            if (totalBytes > 0) {
                                                task.progressPercent.value = (downloadedBytes.toFloat() / totalBytes) * 100f
                                            }
                                            task.speedStr.value = String.format(Locale.US, "%.1f MB/s", speedMb)
                                            lastUpdate = now
                                            bytesSinceLastUpdate = 0L
                                        }
                                    }
                                    fallbackOk = true
                                }
                            }
                        }
                        if (!fallbackOk) {
                            if (fallbackCode == 403 || fallbackCode == 410) {
                                try {
                                    val newUrl = YouTubeMusicExtractor.getStreamUrl(candUrl, forceRefresh = true)
                                    if (newUrl.isNotBlank()) streamUrl = newUrl
                                } catch (_: Exception) {}
                            }
                            delay(500L * fallbackAttempt)
                            continue
                        }
                        break
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (isHalted(task)) return@withContext false
                        delay(500L * fallbackAttempt)
                    }
                }
            }

            outputStream.flush()
            task.progressPercent.value = 100f
            return@withContext (targetFile.length() > 30_000)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            task.errorMessage.value = e.message ?: "Download error"
            return@withContext false
        } finally {
            try { outputStream.close() } catch (_: Exception) {}
        }
    }

    private fun getDestinationFile(task: DownloadTask): File {
        val baseDir = File(task.options.outputDir)
        val targetDir = if (task.playlistTitle.isNotBlank()) {
            File(baseDir, sanitizeFilename(task.playlistTitle))
        } else {
            baseDir
        }
        targetDir.mkdirs()

        val ext = task.options.format.lowercase().removePrefix(".")
        val artist = sanitizeFilename(task.track.primaryArtist)
        val title = sanitizeFilename(task.track.title)

        val digits = max(3, task.totalTracks.toString().length)
        val indexStr = task.index.toString().padStart(digits, '0')

        val fileName = if (task.options.sequentialNaming) {
            "$indexStr - $title - $artist.$ext"
        } else {
            "$title - $artist.$ext"
        }

        return File(targetDir, fileName)
    }

    private fun sanitizeFilename(name: String): String {
        val cleaned = name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (cleaned.isBlank()) "track" else cleaned
    }

    private fun checkAllFinished() {
        val active = _tasks.value.any { isActiveStatus(it.status.value) }
        if (!active && ::appContext.isInitialized) {
            DownloadForegroundService.stopService(appContext)
        }
    }
}
