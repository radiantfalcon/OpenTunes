package com.opentunes.app.core.youtube

import java.util.regex.Pattern

data class CachedStreamEntry(
    val cacheKey: String,
    val streamUrl: String,
    val mimeType: String,
    val bitrateBps: Int,
    val expiresAtMs: Long,
    val contentLength: Long = -1L,
    val mediaHeaders: Map<String, String> = emptyMap(),
    val clientName: String = ""
)

class StreamUrlCache(
    private val maxEntries: Int = 128,
    private val safetyMarginMs: Long = 300_000L
) {
    private val map = object : LinkedHashMap<String, CachedStreamEntry>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedStreamEntry>?): Boolean {
            return size > maxEntries
        }
    }

    @Synchronized
    fun get(cacheKey: String, nowMs: Long = System.currentTimeMillis()): CachedStreamEntry? {
        if (cacheKey.isBlank()) return null
        val entry = map[cacheKey] ?: return null
        if (entry.streamUrl.isBlank() || nowMs + safetyMarginMs >= entry.expiresAtMs) {
            map.remove(cacheKey)
            return null
        }
        return entry
    }

    @Synchronized
    fun put(cacheKey: String, entry: CachedStreamEntry, nowMs: Long = System.currentTimeMillis()) {
        if (cacheKey.isBlank() || entry.streamUrl.isBlank()) return
        if (nowMs + safetyMarginMs >= entry.expiresAtMs) return
        map[cacheKey] = entry
    }

    @Synchronized
    fun invalidate(cacheKey: String) {
        if (cacheKey.isBlank()) return
        map.remove(cacheKey)
    }

    @Synchronized
    fun invalidateByUrl(streamUrl: String) {
        if (streamUrl.isBlank()) return
        val iter = map.entries.iterator()
        while (iter.hasNext()) {
            if (iter.next().value.streamUrl == streamUrl) {
                iter.remove()
            }
        }
    }

    @Synchronized
    fun size(): Int = map.size

    @Synchronized
    fun clear() {
        map.clear()
    }

    companion object {
        private val EXPIRE_PATTERN = Pattern.compile("[?&]expire=(\\d{9,12})(?:&|$)")
        private const val DEFAULT_TTL_MS = 4 * 60 * 60 * 1000L

        fun parseExpiryFromUrlMs(
            url: String,
            nowMs: Long = System.currentTimeMillis(),
            defaultTtlMs: Long = DEFAULT_TTL_MS
        ): Long {
            val matcher = EXPIRE_PATTERN.matcher(url)
            if (matcher.find()) {
                val epochSec = matcher.group(1)?.toLongOrNull()
                if (epochSec != null && epochSec > 0L) {
                    return epochSec * 1000L
                }
            }
            return nowMs + defaultTtlMs
        }
    }
}
