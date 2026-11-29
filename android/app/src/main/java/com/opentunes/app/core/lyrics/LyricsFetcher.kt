package com.opentunes.app.core.lyrics

import com.opentunes.app.core.config.AppConfig
import com.opentunes.app.core.models.TrackMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

object LyricsFetcher {
    private const val API_GET_URL = "https://lrclib.net/api/get"
    private const val API_SEARCH_URL = "https://lrclib.net/api/search"
    private const val USER_AGENT = "OpenTunes/1.0 (https://github.com/opentunes/opentunes)"

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    data class LyricsResult(
        val plainLyrics: String?,
        val syncedLyrics: String?
    )

    suspend fun fetchLyrics(track: TrackMetadata): LyricsResult = withContext(Dispatchers.IO) {
        val exact = queryExactGet(track)
        if (!exact.syncedLyrics.isNullOrBlank()) {
            return@withContext exact
        }
        val searched = querySearchFallback(track)
        LyricsResult(
            plainLyrics = searched.plainLyrics ?: exact.plainLyrics,
            syncedLyrics = searched.syncedLyrics ?: exact.syncedLyrics
        )
    }

    private fun normalizeArtistForQuery(rawArtist: String): String {
        return rawArtist
            .replace(Regex("\\s*-\\s*Topic$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*(?:VEVO|Official)$", RegexOption.IGNORE_CASE), "")
            .trim()
            .ifBlank { rawArtist }
    }

    private fun queryExactGet(track: TrackMetadata): LyricsResult {
        val urlBuilder = API_GET_URL.toHttpUrlOrNull()?.newBuilder() ?: return LyricsResult(null, null)
        val cleanArtist = normalizeArtistForQuery(track.primaryArtist)
        urlBuilder.addQueryParameter("track_name", track.title)
        urlBuilder.addQueryParameter("artist_name", cleanArtist)
        if (track.album.isNotBlank() && track.album != "Single" && track.album != "Unknown Album") {
            urlBuilder.addQueryParameter("album_name", track.album)
        }
        if (track.durationSeconds > 0) {
            urlBuilder.addQueryParameter("duration", track.durationSeconds.roundToInt().toString())
        }

        val request = Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", USER_AGENT)
            .build()

        return try {
            httpClient.newCall(request).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string() ?: return LyricsResult(null, null)
                    val json = JSONObject(body)
                    LyricsResult(
                        plainLyrics = json.optString("plainLyrics").takeIf { it.isNotBlank() },
                        syncedLyrics = json.optString("syncedLyrics").takeIf { it.isNotBlank() }
                    )
                } else {
                    LyricsResult(null, null)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            LyricsResult(null, null)
        }
    }

    private fun querySearchFallback(track: TrackMetadata): LyricsResult {
        val cleanTitle = track.title
            .replace(Regex("\\s*[(\\[]?(?:official.*|lyrics.*|audio.*|video.*|feat\\.?.*|ft\\.?.*)[)\\]]?", RegexOption.IGNORE_CASE), "")
            .trim()
            .ifBlank { track.title }

        val urlBuilder = API_SEARCH_URL.toHttpUrlOrNull()?.newBuilder() ?: return LyricsResult(null, null)
        val cleanArtist = normalizeArtistForQuery(track.primaryArtist)
        urlBuilder.addQueryParameter("track_name", cleanTitle)
        if (cleanArtist.isNotBlank() && !cleanArtist.equals("Unknown Artist", ignoreCase = true)) {
            urlBuilder.addQueryParameter("artist_name", cleanArtist)
        }

        val request = Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", USER_AGENT)
            .build()

        return try {
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return LyricsResult(null, null)
                val body = resp.body?.string() ?: return LyricsResult(null, null)
                val arr = JSONArray(body)
                if (arr.length() == 0) return LyricsResult(null, null)

                var bestSynced: String? = null
                var bestPlain: String? = null
                var bestDeltaSec = Double.MAX_VALUE

                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val synced = obj.optString("syncedLyrics").takeIf { it.isNotBlank() }
                    val plain = obj.optString("plainLyrics").takeIf { it.isNotBlank() }
                    val dur = obj.optDouble("duration", 0.0)
                    val delta = if (track.durationSeconds > 0.0 && dur > 0.0) abs(dur - track.durationSeconds) else 10.0

                    if (synced != null && (bestSynced == null || delta < bestDeltaSec)) {
                        bestSynced = synced
                        bestPlain = plain ?: bestPlain
                        bestDeltaSec = delta
                    } else if (bestPlain == null && plain != null) {
                        bestPlain = plain
                    }
                }
                LyricsResult(plainLyrics = bestPlain, syncedLyrics = bestSynced)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            LyricsResult(null, null)
        }
    }

    suspend fun saveLrcFile(lrcContent: String, audioFile: File): File? = withContext(Dispatchers.IO) {
        if (lrcContent.isBlank()) return@withContext null
        try {
            audioFile.parentFile?.mkdirs()
            val nameWithoutExt = audioFile.nameWithoutExtension
            val lrcFile = File(audioFile.parentFile, "$nameWithoutExt.lrc")
            lrcFile.writeText(lrcContent, Charsets.UTF_8)
            lrcFile
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Resolves lyrics for playback strictly preferring local synced `.lrc` sidecars first,
     * then online LRCLIB synced/plain fallback (saving local sidecar when Save synced .LRC is enabled),
     * and finally embedded plain lyrics.
     */
    suspend fun resolveLyricsForTrack(
        track: TrackMetadata,
        saveSidecarIfEnabled: Boolean = AppConfig.options.value.saveLrc
    ): ParsedLyrics = withContext(Dispatchers.IO) {
        val localAudio = track.sourceUrl
            ?.takeIf { it.isNotBlank() }
            ?.let(::File)
            ?.takeIf { it.exists() && it.isFile }

        if (localAudio != null) {
            val sidecar = LrcParser.resolveLocalLrcFile(
                audioFile = localAudio,
                titleHint = track.title,
                artistHint = track.primaryArtist
            )
            if (sidecar != null) {
                try {
                    val parsedLocal = LrcParser.parse(sidecar.readText(Charsets.UTF_8))
                    if (parsedLocal.isSynced || parsedLocal.plainFallback.isNotEmpty()) {
                        return@withContext parsedLocal
                    }
                } catch (_: Exception) {}
            }
        }

        val parsedEmbedded = LrcParser.parse(track.lyrics)
        if (parsedEmbedded.isSynced) {
            return@withContext parsedEmbedded
        }

        val remote = fetchLyrics(track)
        if (!remote.syncedLyrics.isNullOrBlank()) {
            if (saveSidecarIfEnabled && localAudio != null && localAudio.parentFile?.canWrite() == true) {
                saveLrcFile(remote.syncedLyrics, localAudio)
            }
            val parsedRemoteSynced = LrcParser.parse(remote.syncedLyrics)
            if (parsedRemoteSynced.isSynced || parsedRemoteSynced.plainFallback.isNotEmpty()) {
                return@withContext parsedRemoteSynced
            }
        }

        val remotePlain = LrcParser.parse(remote.plainLyrics)
        if (remotePlain.plainFallback.isNotEmpty()) {
            return@withContext remotePlain
        }

        parsedEmbedded
    }
}
