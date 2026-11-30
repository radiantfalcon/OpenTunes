package com.opentunes.app.core.youtube

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Shared HTTP connection pools for YouTube InnerTube resolution, media streaming,
 * and isolated HTML/NewPipe extraction.
 */
object SharedYoutubeHttp {
    private const val GENERATE_204_URL = "https://www.youtube.com/generate_204"
    private const val VISITOR_ID_ENDPOINT = "https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false"
    private const val WARMUP_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36"

    private val sharedDispatcher = Dispatcher().apply {
        maxRequests = 64
        maxRequestsPerHost = 16
    }

    val client: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(sharedDispatcher)
        .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
        .pingInterval(5, TimeUnit.SECONDS)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /**
     * Dedicated pool for NewPipe HTML/watch-page scrapes so slow scrapes never
     * contend with or poison [client]'s live playback HTTP/2 sockets.
     */
    val extractorClient: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(4, 30, TimeUnit.SECONDS))
        .pingInterval(5, TimeUnit.SECONDS)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val cachedVisitorId = AtomicReference<String?>(null)

    fun getCachedVisitorId(): String? = cachedVisitorId.get()

    fun updateVisitorId(visitorId: String?) {
        val clean = visitorId?.trim()?.takeIf { it.isNotEmpty() } ?: return
        cachedVisitorId.set(clean)
    }

    suspend fun warmUpConnection() = withContext(Dispatchers.IO) {
        try {
            val probeReq = Request.Builder()
                .url(GENERATE_204_URL)
                .header("User-Agent", WARMUP_USER_AGENT)
                .get()
                .build()
            client.newCall(probeReq).execute().use { /* socket + TLS/H2 warm */ }

            if (cachedVisitorId.get().isNullOrBlank()) {
                val payload = JSONObject().apply {
                    put(
                        "context",
                        JSONObject().apply {
                            put(
                                "client",
                                JSONObject().apply {
                                    put("clientName", "WEB")
                                    put("clientVersion", "2.20260101.00.00")
                                    put("hl", "en")
                                    put("gl", "US")
                                }
                            )
                        }
                    )
                }
                val visitorReq = Request.Builder()
                    .url(VISITOR_ID_ENDPOINT)
                    .header("User-Agent", WARMUP_USER_AGENT)
                    .header("Origin", "https://www.youtube.com")
                    .header("Referer", "https://www.youtube.com/")
                    .header("Content-Type", "application/json")
                    .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                client.newCall(visitorReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string()
                        if (!body.isNullOrBlank()) {
                            val visitorData = JSONObject(body)
                                .optJSONObject("responseContext")
                                ?.optString("visitorData")
                            updateVisitorId(visitorData)
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Warmup is best-effort and must never fail startup.
        }
    }
}
