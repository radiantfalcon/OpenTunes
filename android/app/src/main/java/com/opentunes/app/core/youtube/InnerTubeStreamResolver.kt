package com.opentunes.app.core.youtube

import com.opentunes.app.core.matcher.AudioMatcher
import com.opentunes.app.core.models.TrackMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

data class ResolvedAudioCandidate(
    val url: String,
    val mimeType: String,
    val bitrateBps: Int,
    val contentLength: Long,
    val clientLabel: String
)

internal data class InnerTubeClientProfile(
    val profileId: String,
    val clientName: String,
    val clientVersion: String,
    val userAgent: String,
    val clientIdHeader: String,
    val origin: String? = null,
    val referer: String? = null,
    val playerEndpoint: String = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
    val needsSignatureTimestamp: Boolean = false,
    val extraContextFields: Map<String, Any> = emptyMap()
) {
    fun mediaHeaders(): Map<String, String> = buildMap {
        put("User-Agent", userAgent)
        if (!origin.isNullOrBlank()) put("Origin", origin)
        if (!referer.isNullOrBlank()) put("Referer", referer)
    }
}

/**
 * Pure client ordering, sticky preferred client pinning, and per-client stand-down policy.
 */
class InnerTubeClientPolicy(
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS
) {
    val preferredClient = AtomicReference<String?>(null)
    private val cooldownUntilMs = ConcurrentHashMap<String, Long>()

    fun <T> orderedCandidates(
        profiles: List<T>,
        idSelector: (T) -> String,
        nowMs: Long = System.currentTimeMillis()
    ): List<T> {
        val active = profiles.filter { !isCoolingDown(idSelector(it), nowMs) }
        val preferred = preferredClient.get() ?: return active
        val pinned = active.firstOrNull { idSelector(it) == preferred } ?: return active
        return buildList(active.size) {
            add(pinned)
            for (item in active) {
                if (idSelector(item) != preferred) add(item)
            }
        }
    }

    fun recordSuccess(profileId: String) {
        cooldownUntilMs.remove(profileId)
        preferredClient.set(profileId)
    }

    fun recordFailure(
        profileId: String,
        httpCode: Int,
        playabilityStatus: String?,
        playabilityReason: String?,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!shouldStandDownClient(httpCode, playabilityStatus, playabilityReason)) {
            return false
        }
        cooldownUntilMs[profileId] = nowMs + cooldownMs
        preferredClient.compareAndSet(profileId, null)
        return true
    }

    fun isCoolingDown(profileId: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val until = cooldownUntilMs[profileId] ?: return false
        if (nowMs >= until) {
            cooldownUntilMs.remove(profileId, until)
            return false
        }
        return true
    }

    fun reset() {
        preferredClient.set(null)
        cooldownUntilMs.clear()
    }

    companion object {
        const val DEFAULT_COOLDOWN_MS = 5 * 60 * 1000L

        fun shouldStandDownClient(
            httpCode: Int,
            playabilityStatus: String?,
            playabilityReason: String?
        ): Boolean {
            val status = playabilityStatus?.trim().orEmpty()
            val reasonLower = playabilityReason?.trim().orEmpty().lowercase()
            val isAgeGate = reasonLower.contains("age") ||
                reasonLower.contains("inappropriate for some users") ||
                reasonLower.contains("inappropriate for some audiences")

            if (httpCode == 400 || ((httpCode == 403 || httpCode == 410) && !isAgeGate)) return true

            if (status.equals("LOGIN_REQUIRED", ignoreCase = true)) {
                return !isAgeGate
            }

            if (!isAgeGate && (reasonLower.contains("not a bot") || reasonLower.contains("sign in"))) {
                return true
            }
            return false
        }
    }
}

private data class InnerTubeQueryResult(
    val httpCode: Int,
    val playabilityStatus: String,
    val playabilityReason: String,
    val candidates: List<ResolvedAudioCandidate>
)

object InnerTubeStreamResolver {
    private const val PLAYER_ENDPOINT = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
    private const val DEFAULT_WEB_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36"
    private val N_PARAM_REGEX = Regex("[?&]n=([^&]+)")

    private val resolverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    internal val clientProfiles = listOf(
        InnerTubeClientProfile(
            profileId = "VISIONOS",
            clientName = "VISIONOS",
            clientVersion = "1.02",
            userAgent = "com.google.visionos.youtube/1.02(RealityDevice14,1; U; CPU visionOS 25_6_0 like Mac OS X; US)",
            clientIdHeader = "101",
            extraContextFields = mapOf(
                "deviceMake" to "Apple",
                "deviceModel" to "RealityDevice14,1",
                "platform" to "MOBILE",
                "osName" to "visionOS",
                "osVersion" to "25.6.0.23O471",
                "clientScreen" to "WATCH"
            )
        ),
        InnerTubeClientProfile(
            profileId = "ANDROID",
            clientName = "ANDROID",
            clientVersion = "21.03.36",
            userAgent = "com.google.android.youtube/21.03.36 (Linux; U; Android 15; US) gzip",
            clientIdHeader = "3",
            playerEndpoint = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
            extraContextFields = mapOf(
                "platform" to "MOBILE",
                "osName" to "Android",
                "osVersion" to "16",
                "androidSdkVersion" to 36,
                "clientScreen" to "WATCH"
            )
        ),
        InnerTubeClientProfile(
            profileId = "IOS",
            clientName = "IOS",
            clientVersion = "21.03.2",
            userAgent = "com.google.ios.youtube/21.03.2(iPhone16,2; U; CPU iOS 18_7_2 like Mac OS X; US)",
            clientIdHeader = "5",
            extraContextFields = mapOf(
                "deviceMake" to "Apple",
                "deviceModel" to "iPhone16,2",
                "platform" to "MOBILE",
                "osName" to "iOS",
                "osVersion" to "18.7.2.22H124",
                "clientScreen" to "WATCH"
            )
        ),
        InnerTubeClientProfile(
            profileId = "TVHTML5",
            clientName = "TVHTML5",
            clientVersion = "7.20260707.07.00",
            userAgent = "Mozilla/5.0 (SMART-TV; LINUX; Tizen 4.0) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 TV Safari/537.36",
            clientIdHeader = "7",
            origin = "https://www.youtube.com",
            referer = "https://www.youtube.com/",
            needsSignatureTimestamp = true,
            extraContextFields = mapOf(
                "deviceMake" to "Samsung",
                "deviceModel" to "SmartTV",
                "osName" to "Tizen",
                "osVersion" to "4.0",
                "platform" to "TV",
                "clientScreen" to "WATCH"
            )
        ),
        InnerTubeClientProfile(
            profileId = "ANDROID_VR_LEGACY",
            clientName = "ANDROID_VR",
            clientVersion = "1.43.32",
            userAgent = "com.google.android.apps.youtube.vr.oculus/1.43.32 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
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
            profileId = "ANDROID_VR",
            clientName = "ANDROID_VR",
            clientVersion = "1.65.10",
            userAgent = "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 14; eureka-user Build/UP1A.231005.007.A1) gzip",
            clientIdHeader = "28",
            extraContextFields = mapOf(
                "deviceMake" to "Oculus",
                "deviceModel" to "Quest 3",
                "osName" to "Android",
                "osVersion" to "14",
                "androidSdkVersion" to 34
            )
        ),
        InnerTubeClientProfile(
            profileId = "ANDROID_MUSIC",
            clientName = "ANDROID_MUSIC",
            clientVersion = "8.39.42",
            userAgent = "com.google.android.apps.youtube.music/8.39.42 (Linux; U; Android 15; en_US; Pixel 9 Pro Build/AD1A.240905.004) gzip",
            clientIdHeader = "21",
            extraContextFields = mapOf(
                "deviceMake" to "Google",
                "deviceModel" to "Pixel 9 Pro",
                "osName" to "Android",
                "osVersion" to "15",
                "androidSdkVersion" to 35
            )
        ),
        InnerTubeClientProfile(
            profileId = "IOS_RECENT",
            clientName = "IOS",
            clientVersion = "21.29.1",
            userAgent = "com.google.ios.youtube/21.29.1 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X)",
            clientIdHeader = "5",
            extraContextFields = mapOf(
                "deviceMake" to "Apple",
                "deviceModel" to "iPhone16,2",
                "osName" to "iOS",
                "osVersion" to "18.3.2.22D82"
            )
        )
    )

    @Volatile
    private var cachedSignatureTimestamp: Int? = null

    val clientPolicy = InnerTubeClientPolicy()
    val cache = StreamUrlCache(maxEntries = 128, safetyMarginMs = 300_000L)
    private val inFlight = ConcurrentHashMap<String, Deferred<CachedStreamEntry?>>()
    private val keyGenerations = ConcurrentHashMap<String, AtomicLong>()
    private val resolvedTrackVideoIdMap = ConcurrentHashMap<String, String>()
    private val foregroundResolvingCount = AtomicInteger(0)
    private val preResolveSemaphore = Semaphore(permits = 2)
    @Volatile
    private var searchPreResolveJob: Job? = null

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

    fun isResolving(track: TrackMetadata): Boolean {
        val key = canonicalKeyForTrack(track)
        if (inFlight[key]?.isActive == true) return true
        val vid = track.youtubeId?.takeIf { it.isNotBlank() }
        if (vid != null && inFlight["yt:$vid"]?.isActive == true) return true
        if (inFlight["meta:${fallbackMatchKey(track)}"]?.isActive == true) return true
        return false
    }

    suspend fun warmUpOnStartup() {
        SharedYoutubeHttp.warmUpConnection()
        // Pre-warm NewPipe's player JS / throttling decipherer off the UI thread so n-param transforms stay instant.
        YouTubeMusicExtractor.withNewPipeJsLock {
            runCatching {
                YouTubeMusicExtractor.init()
                cachedSignatureTimestamp = YoutubeJavaScriptPlayerManager.getSignatureTimestamp("dQw4w9WgXcQ")
            }
        }
    }

    fun preResolveSearchTop(tracks: List<TrackMetadata>) {
        val targets = tracks.asSequence()
            .filter { it.sourceUrl?.startsWith("/") != true }
            .distinctBy { canonicalKeyForTrack(it) }
            .filter { cache.get(canonicalKeyForTrack(it)) == null }
            .take(3)
            .toList()
        if (targets.isEmpty()) return

        searchPreResolveJob?.cancel()
        searchPreResolveJob = resolverScope.launch {
            coroutineScope {
                val first = targets.firstOrNull() ?: return@coroutineScope
                if (cache.get(canonicalKeyForTrack(first)) == null) {
                    while (foregroundResolvingCount.get() > 0) {
                        delay(60L)
                    }
                    resolveAudioEntryInternal(first, forceRefresh = false, isForeground = false)
                }
                for (track in targets.drop(1)) {
                    if (cache.get(canonicalKeyForTrack(track)) != null) continue
                    launch {
                        preResolveSemaphore.withPermit {
                            while (foregroundResolvingCount.get() > 0) {
                                delay(60L)
                            }
                            if (cache.get(canonicalKeyForTrack(track)) == null) {
                                resolveAudioEntryInternal(track, forceRefresh = false, isForeground = false)
                            }
                        }
                    }
                }
            }
        }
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

    fun invalidateUrl(url: String) {
        if (url.isBlank()) return
        cache.invalidateByUrl(url)
        YouTubeMusicExtractor.parseVideoId(url)?.let { cache.invalidate("yt:$it") }
    }

    fun reportStreamHttpFailure(url: String, httpCode: Int) {
        if (url.isBlank()) return
        invalidateUrl(url)
        if (httpCode != 403 && httpCode != 410) return
        val params = parseQueryParams(url)
        val c = params["c"]?.uppercase().orEmpty()
        val cver = params["cver"].orEmpty()
        if (c.isEmpty()) return
        val matched = clientProfiles.firstOrNull {
            it.clientName.equals(c, ignoreCase = true) && it.clientVersion == cver
        } ?: clientProfiles.firstOrNull {
            it.clientName.equals(c, ignoreCase = true)
        } ?: return
        clientPolicy.recordFailure(
            profileId = matched.profileId,
            httpCode = httpCode,
            playabilityStatus = "CDN_STREAM_$httpCode",
            playabilityReason = ""
        )
    }

    fun resolveMediaHeadersForUrl(url: String): Map<String, String> {
        val params = parseQueryParams(url)
        val c = params["c"]?.uppercase().orEmpty()
        val cver = params["cver"].orEmpty()

        if (c.isNotEmpty() && cver.isNotEmpty()) {
            clientProfiles.firstOrNull {
                it.clientName.equals(c, ignoreCase = true) && it.clientVersion == cver
            }?.let { return it.mediaHeaders() }
        }

        if (c.isNotEmpty()) {
            clientProfiles.firstOrNull {
                it.clientName.equals(c, ignoreCase = true)
            }?.let { matched ->
                val headers = matched.mediaHeaders().toMutableMap()
                if (cver.isNotEmpty() && cver != matched.clientVersion) {
                    headers["User-Agent"] = matched.userAgent.replace("/${matched.clientVersion}", "/$cver")
                }
                return headers
            }

            when (c) {
                "ANDROID" -> {
                    val ver = cver.ifBlank { "21.03.36" }
                    return mapOf("User-Agent" to "com.google.android.youtube/$ver (Linux; U; Android 14) gzip")
                }
                "VISIONOS" -> {
                    val ver = cver.ifBlank { "1.02" }
                    return mapOf("User-Agent" to "com.google.visionos.youtube/$ver(RealityDevice14,1; U; CPU visionOS 25_6_0 like Mac OS X; US)")
                }
                "WEB", "WEB_REMIX", "WEB_EMBEDDED_PLAYER", "MWEB" -> {
                    return mapOf(
                        "User-Agent" to DEFAULT_WEB_UA,
                        "Origin" to "https://www.youtube.com",
                        "Referer" to "https://www.youtube.com/"
                    )
                }
            }
        }

        return mapOf("User-Agent" to DEFAULT_WEB_UA)
    }

    private fun parseQueryParams(url: String): Map<String, String> {
        val qIdx = url.indexOf('?')
        if (qIdx < 0 || qIdx + 1 >= url.length) return emptyMap()
        val query = url.substring(qIdx + 1).substringBefore('#')
        if (query.isEmpty()) return emptyMap()
        val result = HashMap<String, String>(8)
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val eqIdx = pair.indexOf('=')
            if (eqIdx <= 0) continue
            val rawKey = pair.substring(0, eqIdx)
            val rawVal = pair.substring(eqIdx + 1)
            val key = runCatching { URLDecoder.decode(rawKey, "UTF-8") }.getOrDefault(rawKey)
            val value = runCatching { URLDecoder.decode(rawVal, "UTF-8") }.getOrDefault(rawVal)
            result[key] = value
        }
        return result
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
        val entry = resolveAudioEntryInternal(track, forceRefresh = false, isForeground = false) ?: return
        val headers = entry.mediaHeaders.ifEmpty { resolveMediaHeadersForUrl(entry.streamUrl) }
        withContext(Dispatchers.IO) {
            try {
                // Warm DNS/TLS/HTTP2 socket and initial 64KB byte range with matching client headers.
                val reqBuilder = Request.Builder()
                    .url(entry.streamUrl)
                    .header("Range", "bytes=0-65535")
                headers.forEach { (k, v) -> reqBuilder.header(k, v) }
                SharedYoutubeHttp.client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (resp.code == 403 || resp.code == 410) {
                        invalidateUrl(entry.streamUrl)
                    } else {
                        val len = resp.body?.contentLength()?.coerceIn(1L, 65536L) ?: 65536L
                        resp.body?.source()?.readByteArray(len)
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    suspend fun resolveAudioEntry(
        track: TrackMetadata,
        forceRefresh: Boolean = false
    ): CachedStreamEntry? = resolveAudioEntryInternal(track, forceRefresh = forceRefresh, isForeground = true)

    private suspend fun resolveAudioEntryInternal(
        track: TrackMetadata,
        forceRefresh: Boolean,
        isForeground: Boolean
    ): CachedStreamEntry? = withContext(Dispatchers.IO) {
        val key = canonicalKeyForTrack(track)
        if (!forceRefresh) {
            cache.get(key)?.let { return@withContext it }
        } else {
            cache.invalidate(key)
        }

        if (isForeground) foregroundResolvingCount.incrementAndGet()
        try {
            val walk: Deferred<CachedStreamEntry?> = synchronized(inFlight) {
                if (!forceRefresh) {
                    val existing = inFlight[key]
                    if (existing != null && existing.isActive) {
                        return@synchronized existing
                    }
                }
                val genCounter = keyGenerations.computeIfAbsent(key) { AtomicLong(0L) }
                val launchGen = if (forceRefresh) genCounter.incrementAndGet() else genCounter.get()
                val created = resolverScope.async {
                    resolveAndCacheUncached(
                        track = track,
                        primaryKey = key,
                        expectedGen = launchGen,
                        forceRefresh = forceRefresh,
                        isForeground = isForeground
                    )
                }
                inFlight[key] = created
                created.invokeOnCompletion {
                    inFlight.remove(key, created)
                }
                created
            }
            walk.await()
        } finally {
            if (isForeground) foregroundResolvingCount.decrementAndGet()
        }
    }

    private suspend fun resolveAndCacheUncached(
        track: TrackMetadata,
        primaryKey: String,
        expectedGen: Long,
        forceRefresh: Boolean,
        isForeground: Boolean
    ): CachedStreamEntry? {
        val resolved = try {
            resolveUncached(
                track = track,
                primaryKey = primaryKey,
                forceRefresh = forceRefresh,
                isForeground = isForeground
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return null

        val latestPrimaryGen = keyGenerations[primaryKey]?.get() ?: expectedGen
        if (latestPrimaryGen != expectedGen) {
            return resolved
        }

        cache.put(primaryKey, resolved)
        if (resolved.cacheKey != primaryKey) {
            cache.put(resolved.cacheKey, resolved)
        }
        val vid = resolved.cacheKey.removePrefix("yt:").takeIf { it.isNotBlank() && resolved.cacheKey.startsWith("yt:") }
        if (vid != null) {
            if (resolvedTrackVideoIdMap.size > 512) {
                resolvedTrackVideoIdMap.clear()
            }
            resolvedTrackVideoIdMap[fallbackMatchKey(track)] = vid
        }
        return resolved
    }

    private suspend fun resolveUncached(
        track: TrackMetadata,
        primaryKey: String,
        forceRefresh: Boolean,
        isForeground: Boolean
    ): CachedStreamEntry? {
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
            val pinnedBefore = clientPolicy.preferredClient.get()
            val orderedProfiles = clientPolicy.orderedCandidates(clientProfiles, { it.profileId })
            for (profile in orderedProfiles) {
                val cStart = android.os.SystemClock.elapsedRealtime()
                val queryResult = queryInnerTubeClient(videoId, profile)
                val best = selectPreferredAudioCandidate(queryResult.candidates)

                var probeCode = -1
                var finalUrl: String? = null
                var headers: Map<String, String> = emptyMap()

                if (best != null) {
                    val candidateUrl = deobfuscateThrottlingIfNeeded(videoId, best.url)
                    headers = resolveMediaHeadersForUrl(candidateUrl).ifEmpty { profile.mediaHeaders() }
                    val skipProbe = isForeground && !forceRefresh && pinnedBefore == profile.profileId
                    if (skipProbe) {
                        probeCode = 0
                        finalUrl = candidateUrl
                    } else {
                        probeCode = probeStreamUrl(candidateUrl, headers)
                        if (probeCode == 200 || probeCode == 206) {
                            finalUrl = candidateUrl
                        } else if (probeCode == 403 || probeCode == 410) {
                            clientPolicy.recordFailure(
                                profileId = profile.profileId,
                                httpCode = probeCode,
                                playabilityStatus = "CDN_PROBE_$probeCode",
                                playabilityReason = ""
                            )
                        }
                    }
                } else {
                    clientPolicy.recordFailure(
                        profileId = profile.profileId,
                        httpCode = queryResult.httpCode,
                        playabilityStatus = queryResult.playabilityStatus,
                        playabilityReason = queryResult.playabilityReason
                    )
                }

                val cMs = android.os.SystemClock.elapsedRealtime() - cStart
                val reasonTag = queryResult.playabilityReason.take(60).replace('"', '\'')
                android.util.Log.i(
                    "StreamLatency",
                    "  client=${profile.profileId} code=${queryResult.httpCode} status=${queryResult.playabilityStatus.ifBlank { "NONE" }} streams=${queryResult.candidates.size} picked=${best != null} probe=$probeCode took=${cMs}ms reason=\"$reasonTag\""
                )

                if (best != null && finalUrl != null) {
                    clientPolicy.recordSuccess(profile.profileId)
                    return CachedStreamEntry(
                        cacheKey = entryKey,
                        streamUrl = finalUrl,
                        mimeType = best.mimeType,
                        bitrateBps = best.bitrateBps,
                        expiresAtMs = StreamUrlCache.parseExpiryFromUrlMs(finalUrl),
                        contentLength = best.contentLength,
                        mediaHeaders = headers,
                        clientName = profile.profileId
                    )
                }
            }
        }

        // Resilient fallback to NewPipeExtractor when InnerTube clients fail or return cipher-only formats.
        return try {
            val npStart = android.os.SystemClock.elapsedRealtime()
            val bestUrl = YouTubeMusicExtractor.resolveBestAudioUrlDirect(watchUrl) ?: return null
            val headers = resolveMediaHeadersForUrl(bestUrl)
            val probeCode = probeStreamUrl(bestUrl, headers)
            android.util.Log.i(
                "StreamLatency",
                "  fallback=NewPipe probe=$probeCode took=${android.os.SystemClock.elapsedRealtime() - npStart}ms"
            )
            if (probeCode != 200 && probeCode != 206) {
                return null
            }
            CachedStreamEntry(
                cacheKey = entryKey,
                streamUrl = bestUrl,
                mimeType = "audio/mp4",
                bitrateBps = 128_000,
                expiresAtMs = StreamUrlCache.parseExpiryFromUrlMs(bestUrl),
                mediaHeaders = headers,
                clientName = "NEWPIPE"
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun deobfuscateThrottlingIfNeeded(videoId: String, rawUrl: String): String {
        if (!N_PARAM_REGEX.containsMatchIn(rawUrl)) return rawUrl
        return YouTubeMusicExtractor.withNewPipeJsLock {
            runCatching {
                YouTubeMusicExtractor.init()
                YoutubeJavaScriptPlayerManager.getUrlWithThrottlingParameterDeobfuscated(videoId, rawUrl)
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: rawUrl
        }
    }

    private fun probeStreamUrl(url: String, headers: Map<String, String>): Int {
        return try {
            // Use an open GET (matching ExoPlayer's initial stream read) and verify at least 1 byte
            // arrives cleanly; 1-byte Range=0-0 probes can return 206 even when full playback 403s.
            val builder = Request.Builder().url(url)
            headers.forEach { (k, v) -> builder.header(k, v) }
            SharedYoutubeHttp.client.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) {
                    return resp.code
                }
                val firstByte = resp.body?.byteStream()?.read() ?: -1
                if (firstByte < 0) -1 else resp.code
            }
        } catch (_: Exception) {
            -1
        }
    }

    private fun queryInnerTubeClient(
        videoId: String,
        profile: InnerTubeClientProfile
    ): InnerTubeQueryResult {
        return try {
            val visitorId = SharedYoutubeHttp.getCachedVisitorId()
            val clientJson = JSONObject().apply {
                put("clientName", profile.clientName)
                put("clientVersion", profile.clientVersion)
                put("hl", "en")
                put("gl", "US")
                if (!visitorId.isNullOrBlank()) {
                    put("visitorData", visitorId)
                }
                profile.extraContextFields.forEach { (k, v) -> put(k, v) }
            }
            val payload = JSONObject().apply {
                put("context", JSONObject().apply { put("client", clientJson) })
                put("videoId", videoId)
                put("contentCheckOk", true)
                put("racyCheckOk", true)
                val sts = if (profile.needsSignatureTimestamp) cachedSignatureTimestamp else null
                if (sts != null) {
                    put(
                        "playbackContext",
                        JSONObject().apply {
                            put(
                                "contentPlaybackContext",
                                JSONObject().apply {
                                    put("signatureTimestamp", sts)
                                    put("html5Preference", "HTML5_PREF_WANTS")
                                }
                            )
                        }
                    )
                }
            }

            val reqBuilder = Request.Builder()
                .url(profile.playerEndpoint)
                .header("User-Agent", profile.userAgent)
                .header("Content-Type", "application/json")
                .header("X-YouTube-Client-Name", profile.clientIdHeader)
                .header("X-YouTube-Client-Version", profile.clientVersion)
            if (!visitorId.isNullOrBlank()) {
                reqBuilder.header("X-Goog-Visitor-Id", visitorId)
            }
            if (!profile.origin.isNullOrBlank()) {
                reqBuilder.header("Origin", profile.origin)
            }
            if (!profile.referer.isNullOrBlank()) {
                reqBuilder.header("Referer", profile.referer)
            }
            val req = reqBuilder
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            SharedYoutubeHttp.client.newCall(req).execute().use { resp ->
                val httpCode = resp.code
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful || body.isBlank()) {
                    return InnerTubeQueryResult(httpCode, "", "", emptyList())
                }
                val root = runCatching { JSONObject(body) }.getOrNull()
                    ?: return InnerTubeQueryResult(httpCode, "", "", emptyList())

                val respVisitor = root.optJSONObject("responseContext")?.optString("visitorData")
                SharedYoutubeHttp.updateVisitorId(respVisitor)

                val playability = root.optJSONObject("playabilityStatus")
                val status = playability?.optString("status").orEmpty()
                val reason = playability?.optString("reason").orEmpty()
                val candidates = parseInnerTubePlayerAudioStreams(body, profile.profileId)
                InnerTubeQueryResult(httpCode, status, reason, candidates)
            }
        } catch (_: Exception) {
            InnerTubeQueryResult(-1, "", "", emptyList())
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
