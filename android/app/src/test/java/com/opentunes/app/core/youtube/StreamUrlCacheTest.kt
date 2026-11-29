package com.opentunes.app.core.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class StreamUrlCacheTest {

    private fun entry(
        key: String,
        url: String = "https://rr1---sn.googlevideo.com/videoplayback?id=1",
        expiresAtMs: Long
    ) = CachedStreamEntry(
        cacheKey = key,
        streamUrl = url,
        mimeType = "audio/mp4",
        bitrateBps = 128_000,
        expiresAtMs = expiresAtMs,
        contentLength = 4_200_000L
    )

    @Test
    fun `parseExpiryFromUrlMs parses expire query parameter and falls back when missing`() {
        val now = 1_700_000_000_000L
        val parsed = StreamUrlCache.parseExpiryFromUrlMs(
            url = "https://example.googlevideo.com/videoplayback?mime=audio%2Fmp4&expire=1700021600&sparams=expire",
            nowMs = now,
            defaultTtlMs = 3_600_000L
        )
        assertEquals(1_700_021_600_000L, parsed)

        val fallback = StreamUrlCache.parseExpiryFromUrlMs(
            url = "https://example.googlevideo.com/videoplayback?mime=audio%2Fmp4",
            nowMs = now,
            defaultTtlMs = 3_600_000L
        )
        assertEquals(now + 3_600_000L, fallback)
    }

    @Test
    fun `get returns cached stream before safety margin and evicts once inside margin`() {
        val cache = StreamUrlCache(maxEntries = 8, safetyMarginMs = 300_000L)
        val now = 1_000_000L
        val expiresAt = now + 900_000L

        cache.put("yt:abc", entry(key = "yt:abc", expiresAtMs = expiresAt), nowMs = now)
        assertNotNull(cache.get("yt:abc", nowMs = now + 500_000L))

        // Inside the 300s safety margin before expiration -> evict and force re-resolution
        assertNull(cache.get("yt:abc", nowMs = now + 600_000L))
        assertEquals(0, cache.size())
    }

    @Test
    fun `cache evicts least recently used entry when capacity exceeded`() {
        val cache = StreamUrlCache(maxEntries = 2, safetyMarginMs = 60_000L)
        val now = 1_000L
        val future = now + 1_000_000L

        cache.put("k1", entry("k1", expiresAtMs = future), nowMs = now)
        cache.put("k2", entry("k2", expiresAtMs = future), nowMs = now)
        // Touch k1 so k2 becomes least-recently-used
        assertNotNull(cache.get("k1", nowMs = now))

        cache.put("k3", entry("k3", expiresAtMs = future), nowMs = now)
        assertEquals(2, cache.size())
        assertNotNull(cache.get("k1", nowMs = now))
        assertNull(cache.get("k2", nowMs = now))
        assertNotNull(cache.get("k3", nowMs = now))
    }

    @Test
    fun `invalidate explicitly clears target stream entry`() {
        val cache = StreamUrlCache(maxEntries = 4, safetyMarginMs = 60_000L)
        val now = 1_000L
        cache.put("yt:vid1", entry("yt:vid1", expiresAtMs = now + 500_000L), nowMs = now)
        assertNotNull(cache.get("yt:vid1", nowMs = now))

        cache.invalidate("yt:vid1")
        assertNull(cache.get("yt:vid1", nowMs = now))
    }
}
