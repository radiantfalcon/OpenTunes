package com.opentunes.app.core.youtube

import com.opentunes.app.core.matcher.AudioMatcher
import com.opentunes.app.core.models.TrackMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class ResolvedAudioCandidate(
    val url: String,
    val mimeType: String,
    val bitrateBps: Int,
    val contentLength: Long,
    val clientLabel: String
)

private data class InnerTubeClientProfile(
    val clientName: String,
    val clientVersion: String,
    val userAgent: String,
    val clientIdHeader: String,
    val extraContextFields: Map<String, Any> = emptyMap()
)

object InnerTubeStreamResolver {
    private const val PLAYER_ENDPOINT = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val clientProfiles = listOf(
        InnerTubeClientProfile(
            clientName = "ANDROID_VR",
            clientVersion = "1.60.19",
            userAgent = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            clientIdHeader = "28",
            extraContextFields = mapOf(
                "deviceMake" to "Oculus",
                "deviceModel" to "Quest 3",
                "osName" to "Android",
                "osVersion" to "12L",
                "androidSdkVersion" to 32
            )
        ),
        InnerTubeClientProfile(
            clientName = "ANDROID_MUSIC",
            clientVersion = "7.29.52",
            userAgent = "com.google.android.apps.youtube.music/7.29.52 (Linux; U; Android 14) gzip",
            clientIdHeader = "21",
            extraContextFields = mapOf(
                "osName" to "Android",
                "osVersion" to "14",
                "androidSdkVersion" to 34
            )
        ),
        InnerTubeClientProfile(
            clientName = "IOS",
            clientVersion = "19.29.1",
            userAgent = "com.google.ios.youtube/19.29.1 (iPhone16,2; U; CPU iOS 17_5_1 like Mac OS X)",
            clientIdHeader = "5",
            extraContextFields = mapOf(
                "deviceMake" to "Apple",
                "deviceModel" to "iPhone16,2",
                "osName" to "iPhone",
                "osVersion" to "17.5.1.21F90"
            )
        )
    )

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val cache = StreamUrlCache(maxEntries = 128, safetyMarginMs = 300_000L)
    private val inFlight = ConcurrentHashMap<String, Deferred<CachedStreamEntry?>>()
    private val resolvedTrackVideoIdMap = ConcurrentHashMap<String, String>()

    fun canonicalKeyForTrack(track: TrackMetadata): String {
        val vid = track.youtubeId?.takeIf { it.isNotBlank() }
            ?: track.youtubeUrl?.let { YouTubeMusicExtractor.parseVideoId(it) }
            ?: track.sourceUrl?.let { YouTubeMusicExtractor.parseVideoId(it) }
        if (!vid.isNullOrBlank()) return "yt:$vid"
        val mapped = resolvedTrackVideoIdMap[fallbackMatchKey(track)]
        if (!mapped.isNullOrBlank()) return "yt:$mapped"
        return "meta:${fallbackMatchKey(track)}"
    }

    private fun fallbackMatchKey(track: TrackMetadata): String {
        return "${track.title.lowercase().trim()}::${track.primaryArtist.lowercase().trim()}"
    }

    fun invalidateTrack(track: TrackMetadata) {
        val key = canonicalKeyForTrack(track)
        cache.invalidate(key)
        track.youtubeId?.takeIf { it.isNotBlank() }?.let { cache.invalidate("yt:$it") }
    }

    fun invalidateKeyOrUrl(key: String?, youtubeUrl: String?) {
        key?.let { cache.invalidate(it) }
        youtubeUrl?.let { YouTubeMusicExtractor.parseVideoId(it) }?.let { cache.invalidate("yt:$it") }
    }

    suspend fun resolveFastAudioUrl(track: TrackMetadata, forceRefresh: Boolean = false): String? {
        return resolveAudioEntry(track, forceRefresh = forceRefresh)?.streamUrl
    }

    suspend fun resolveStreamUrlForYouTubeUrl(
        youtubeUrl: String,
        forceRefresh: Boolean = false
    ): String? {
        val vid = YouTubeMusicExtractor.parseVideoId(youtubeUrl)
        val syntheticTrack = TrackMetadata(
            title = vid ?: youtubeUrl,
            artists = listOf("YouTube"),
            sourceUrl = youtubeUrl,
            sourceId = vid,
            sourceProvider = "youtube",
            youtubeId = vid,
            youtubeUrl = youtubeUrl
        )
        return resolveAudioEntry(syntheticTrack, forceRefresh = forceRefresh)?.streamUrl
    }

    suspend fun preWarmTrack(track: TrackMetadata) {
        val entry = resolveAudioEntry(track, forceRefresh = false) ?: return
        withContext(Dispatchers.IO) {
            try {
                // Warm DNS/TLS connection and initial 64KB byte range so next-track transitions start without delay
                val req = Request.Builder()
                    .url(entry.streamUrl)
                    .header("Range", "bytes=0-65535")
                    .header("User-Agent", clientProfiles.first().userAgent)
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    resp.body?.source()?.readByteArray(minOf(65536L, resp.body?.contentLength()?.coerceAtLeast(1L) ?: 65536L))
                }
            } catch (_: Exception) {
            }
        }
    }

    suspend fun resolveAudioEntry(
        track: TrackMetadata,
        forceRefresh: Boolean = false
    ): CachedStreamEntry? = withContext(Dispatchers.IO) {
        val key = canonicalKeyForTrack(track)
        if (!forceRefresh) {
            cache.get(key)?.let { return@withContext it }
        } else {
            cache.invalidate(key)
        }

        val existing = inFlight[key]
        if (existing != null && existing.isActive && !forceRefresh) {
            return@withContext existing.await()
        }

        val deferred = CompletableDeferred<CachedStreamEntry?>()
        inFlight[key] = deferred

        val resolved = try {
            resolveUncached(track, key)
        } catch (e: CancellationException) {
            deferred.cancel(e)
            inFlight.remove(key, deferred)
            throw e
        } catch (_: Exception) {
            null
        } finally {
            inFlight.remove(key)
        }

        if (resolved != null) {
            cache.put(key, resolved)
            YouTubeMusicExtractor.parseVideoId(resolved.cacheKey.removePrefix("yt:"))?.let { vid ->
                resolvedTrackVideoIdMap[fallbackMatchKey(track)] = vid
            }
        }
        deferred.complete(resolved)
        resolved
    }

    private suspend fun resolveUncached(track: TrackMetadata, primaryKey: String): CachedStreamEntry? {
        var watchUrl = track.youtubeUrl?.takeIf { YouTubeMusicExtractor.isYouTubeUrl(it) }
            ?: track.sourceUrl?.takeIf { YouTubeMusicExtractor.isYouTubeUrl(it) }
            ?: track.youtubeId?.takeIf { it.isNotBlank() }?.let { "https://www.youtube.com/watch?v=$it" }

        if (watchUrl.isNullOrBlank()) {
            val candidates = AudioMatcher.getRankedCandidates(track, limit = 3)
            watchUrl = candidates.firstOrNull()
        }
        if (watchUrl.isNullOrBlank()) return null

        val videoId = YouTubeMusicExtractor.parseVideoId(watchUrl)
        val entryKey = if (!videoId.isNullOrBlank()) "yt:$videoId" else primaryKey

        if (!videoId.isNullOrBlank()) {
            resolvedTrackVideoIdMap[fallbackMatchKey(track)] = videoId
            for (profile in clientProfiles) {
                val streams = queryInnerTubeClient(videoId, profile)
                val best = selectPreferredAudioCandidate(streams)
                if (best != null) {
                    return CachedStreamEntry(
                        cacheKey = entryKey,
                        streamUrl = best.url,
                        mimeType = best.mimeType,
                        bitrateBps = best.bitrateBps,
                        expiresAtMs = StreamUrlCache.parseExpiryFromUrlMs(best.url),
                        contentLength = best.contentLength
                    )
                }
            }
        }

        // Resilient fallback to NewPipeExtractor when InnerTube clients require cipher decryption
        return try {
            val best = YouTubeMusicExtractor.resolveBestAudioUrlDirect(watchUrl) ?: return null
            CachedStreamEntry(
                cacheKey = entryKey,
                streamUrl = best,
                mimeType = "audio/mp4",
                bitrateBps = 128_000,
                expiresAtMs = StreamUrlCache.parseExpiryFromUrlMs(best)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun queryInnerTubeClient(
        videoId: String,
        profile: InnerTubeClientProfile
    ): List<ResolvedAudioCandidate> {
        return try {
            val clientJson = JSONObject().apply {
                put("clientName", profile.clientName)
                put("clientVersion", profile.clientVersion)
                put("hl", "en")
                put("gl", "US")
                profile.extraContextFields.forEach { (k, v) -> put(k, v) }
            }
            val payload = JSONObject().apply {
                put("context", JSONObject().apply { put("client", clientJson) })
                put("videoId", videoId)
                put("contentCheckOk", true)
                put("racyCheckOk", true)
            }

            val req = Request.Builder()
                .url(PLAYER_ENDPOINT)
                .header("User-Agent", profile.userAgent)
                .header("Content-Type", "application/json")
                .header("X-YouTube-Client-Name", profile.clientIdHeader)
                .header("X-YouTube-Client-Version", profile.clientVersion)
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val body = resp.body?.string() ?: return emptyList()
                parseInnerTubePlayerAudioStreams(body, profile.clientName)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun parseInnerTubePlayerAudioStreams(
        jsonBody: String,
        clientLabel: String = "INNERTUBE"
    ): List<ResolvedAudioCandidate> {
        if (jsonBody.isBlank()) return emptyList()
        return try {
            val root = JSONObject(jsonBody)
            val status = root.optJSONObject("playabilityStatus")?.optString("status") ?: ""
            if (status.isNotEmpty() && !status.equals("OK", ignoreCase = true)) {
                return emptyList()
            }

            val streamingData = root.optJSONObject("streamingData") ?: return emptyList()
            val adaptive = streamingData.optJSONArray("adaptiveFormats") ?: return emptyList()

            val result = ArrayList<ResolvedAudioCandidate>(adaptive.length())
            for (i in 0 until adaptive.length()) {
                val fmt = adaptive.optJSONObject(i) ?: continue
                val mime = fmt.optString("mimeType", "")
                if (!mime.startsWith("audio/", ignoreCase = true)) continue
                val directUrl = fmt.optString("url", "").trim()
                if (directUrl.isEmpty()) continue
                val bitrate = fmt.optInt("bitrate", fmt.optInt("averageBitrate", 0))
                val contentLength = fmt.optString("contentLength", "-1").toLongOrNull() ?: -1L
                result.add(
                    ResolvedAudioCandidate(
                        url = directUrl,
                        mimeType = mime.substringBefore(';').trim(),
                        bitrateBps = bitrate,
                        contentLength = contentLength,
                        clientLabel = clientLabel
                    )
                )
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Selects crisp, instant-buffering direct audio streams (~128-160kbps Opus/M4A sweet spot first,
     * falling back cleanly to highest available bitrate) for fast start & clean fidelity.
     */
    fun selectPreferredAudioCandidate(streams: List<ResolvedAudioCandidate>): ResolvedAudioCandidate? {
        if (streams.isEmpty()) return null
        val m4aOrOpus = streams.filter {
            it.mimeType.contains("opus", ignoreCase = true) ||
                it.mimeType.contains("mp4", ignoreCase = true) ||
                it.mimeType.contains("webm", ignoreCase = true)
        }.ifEmpty { streams }

        val sweetSpot = m4aOrOpus.filter { it.bitrateBps in 96_000..192_000 }
        if (sweetSpot.isNotEmpty()) {
            return sweetSpot.maxWithOrNull(
                compareBy<ResolvedAudioCandidate> { it.mimeType.contains("mp4", ignoreCase = true) }
                    .thenBy { it.bitrateBps }
            )
        }
        return m4aOrOpus.maxByOrNull { it.bitrateBps }
    }
}
