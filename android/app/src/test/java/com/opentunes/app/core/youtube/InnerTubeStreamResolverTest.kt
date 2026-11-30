package com.opentunes.app.core.youtube

import com.opentunes.app.core.models.TrackMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InnerTubeStreamResolverTest {

    @Test
    fun `parseInnerTubePlayerAudioStreams extracts direct adaptive audio streams and ignores video or ciphered ones`() {
        val json = """
            {
              "playabilityStatus": { "status": "OK" },
              "streamingData": {
                "adaptiveFormats": [
                  {
                    "itag": 137,
                    "mimeType": "video/mp4; codecs=\"avc1.640028\"",
                    "bitrate": 2400000,
                    "url": "https://cdn.example/video.mp4"
                  },
                  {
                    "itag": 251,
                    "mimeType": "audio/webm; codecs=\"opus\"",
                    "bitrate": 138000,
                    "contentLength": "3891200",
                    "url": "https://cdn.example/audio_opus.webm?expire=1700020000"
                  },
                  {
                    "itag": 140,
                    "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"",
                    "bitrate": 129500,
                    "contentLength": "3510000",
                    "url": "https://cdn.example/audio_m4a.m4a?expire=1700020000"
                  },
                  {
                    "itag": 250,
                    "mimeType": "audio/webm; codecs=\"opus\"",
                    "bitrate": 72000,
                    "signatureCipher": "s=abc&url=https://cdn.example/ciphered"
                  }
                ]
              }
            }
        """.trimIndent()

        val parsed = InnerTubeStreamResolver.parseInnerTubePlayerAudioStreams(json, clientLabel = "ANDROID_VR")
        assertEquals(2, parsed.size)
        assertEquals("audio/webm", parsed[0].mimeType)
        assertEquals(138_000, parsed[0].bitrateBps)
        assertEquals(3_891_200L, parsed[0].contentLength)
        assertEquals("ANDROID_VR", parsed[0].clientLabel)
        assertEquals("audio/mp4", parsed[1].mimeType)
    }

    @Test
    fun `parseInnerTubePlayerAudioStreams returns empty list for non-OK playabilityStatus`() {
        val blockedJson = """
            {
              "playabilityStatus": { "status": "LOGIN_REQUIRED" },
              "streamingData": {
                "adaptiveFormats": [
                  {
                    "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"",
                    "bitrate": 128000,
                    "url": "https://cdn.example/should_not_use.m4a"
                  }
                ]
              }
            }
        """.trimIndent()

        val parsed = InnerTubeStreamResolver.parseInnerTubePlayerAudioStreams(blockedJson)
        assertTrue(parsed.isEmpty())
    }

    @Test
    fun `selectPreferredAudioCandidate prioritizes sweet spot M4A or Opus for instant startup`() {
        val candidates = listOf(
            ResolvedAudioCandidate("https://cdn/low.opus", "audio/webm", 48_000, 1_200_000L, "IOS"),
            ResolvedAudioCandidate("https://cdn/sweet.opus", "audio/webm", 142_000, 3_900_000L, "ANDROID_VR"),
            ResolvedAudioCandidate("https://cdn/sweet.m4a", "audio/mp4", 129_000, 3_600_000L, "ANDROID_VR"),
            ResolvedAudioCandidate("https://cdn/huge.flac", "audio/flac", 950_000, 28_000_000L, "ANDROID_MUSIC")
        )

        val chosen = InnerTubeStreamResolver.selectPreferredAudioCandidate(candidates)
        assertNotNull(chosen)
        // Sweet spot (96-192kbps) prioritizes mp4/m4a hardware-friendly decode cleanly
        assertEquals("https://cdn/sweet.m4a", chosen?.url)
    }

    @Test
    fun `selectPreferredAudioCandidate falls back to highest bitrate outside sweet spot`() {
        val candidates = listOf(
            ResolvedAudioCandidate("https://cdn/48k.webm", "audio/webm", 48_000, 1_000_000L, "IOS"),
            ResolvedAudioCandidate("https://cdn/256k.m4a", "audio/mp4", 256_000, 6_000_000L, "IOS")
        )

        val chosen = InnerTubeStreamResolver.selectPreferredAudioCandidate(candidates)
        assertEquals("https://cdn/256k.m4a", chosen?.url)
        assertNull(InnerTubeStreamResolver.selectPreferredAudioCandidate(emptyList()))
    }

    @Test
    fun `resolveMediaHeadersForUrl matches c and cver query parameters for all innerTube client profiles`() {
        val tvHeaders = InnerTubeStreamResolver.resolveMediaHeadersForUrl(
            "https://rr1---sn.googlevideo.com/videoplayback?expire=1700020000&c=TVHTML5&cver=7.20260707.07.00"
        )
        assertTrue(tvHeaders["User-Agent"].orEmpty().contains("Tizen"))
        assertEquals("https://www.youtube.com", tvHeaders["Origin"])
        assertEquals("https://www.youtube.com/", tvHeaders["Referer"])

        val musicHeaders = InnerTubeStreamResolver.resolveMediaHeadersForUrl(
            "https://rr1---sn.googlevideo.com/videoplayback?expire=1700020000&c=ANDROID_MUSIC&cver=8.39.42"
        )
        assertTrue(musicHeaders["User-Agent"].orEmpty().contains("com.google.android.apps.youtube.music/8.39.42"))
        assertNull(musicHeaders["Origin"])

        val vrHeaders = InnerTubeStreamResolver.resolveMediaHeadersForUrl(
            "https://rr1---sn.googlevideo.com/videoplayback?expire=1700020000&c=ANDROID_VR&cver=1.65.10"
        )
        assertTrue(vrHeaders["User-Agent"].orEmpty().contains("com.google.android.apps.youtube.vr.oculus/1.65.10"))

        val vrLegacyHeaders = InnerTubeStreamResolver.resolveMediaHeadersForUrl(
            "https://rr1---sn.googlevideo.com/videoplayback?expire=1700020000&c=ANDROID_VR&cver=1.43.32"
        )
        assertTrue(vrLegacyHeaders["User-Agent"].orEmpty().contains("com.google.android.apps.youtube.vr.oculus/1.43.32"))

        val iosHeaders = InnerTubeStreamResolver.resolveMediaHeadersForUrl(
            "https://rr1---sn.googlevideo.com/videoplayback?expire=1700020000&c=IOS&cver=21.26.4"
        )
        assertTrue(iosHeaders["User-Agent"].orEmpty().contains("com.google.ios.youtube/21.26.4"))

        val iosRecentHeaders = InnerTubeStreamResolver.resolveMediaHeadersForUrl(
            "https://rr1---sn.googlevideo.com/videoplayback?expire=1700020000&c=IOS&cver=21.29.1"
        )
        assertTrue(iosRecentHeaders["User-Agent"].orEmpty().contains("com.google.ios.youtube/21.29.1"))

        val visionHeaders = InnerTubeStreamResolver.resolveMediaHeadersForUrl(
            "https://rr1---sn.googlevideo.com/videoplayback?expire=1700020000&c=VISIONOS&cver=1.02"
        )
        assertTrue(visionHeaders["User-Agent"].orEmpty().contains("com.google.visionos.youtube/1.02"))
    }

    @Test
    fun `isResolving returns false when idle and invalidateUrl clears cached stream`() {
        val track = TrackMetadata(
            title = "Test Track",
            artists = listOf("Tester"),
            youtubeId = "dQw4w9WgXcQ",
            youtubeUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
        )
        assertFalse(InnerTubeStreamResolver.isResolving(track))

        val url = "https://rr5---sn.googlevideo.com/videoplayback?id=403test&expire=9999999999"
        InnerTubeStreamResolver.cache.put(
            "yt:dQw4w9WgXcQ",
            CachedStreamEntry(
                cacheKey = "yt:dQw4w9WgXcQ",
                streamUrl = url,
                mimeType = "audio/mp4",
                bitrateBps = 128_000,
                expiresAtMs = System.currentTimeMillis() + 1_000_000L,
                mediaHeaders = mapOf("User-Agent" to "UA"),
                clientName = "ANDROID_MUSIC"
            )
        )
        assertNotNull(InnerTubeStreamResolver.cache.get("yt:dQw4w9WgXcQ"))
        InnerTubeStreamResolver.invalidateUrl(url)
        assertNull(InnerTubeStreamResolver.cache.get("yt:dQw4w9WgXcQ"))
    }

    @Test
    fun `resolveMediaHeadersForUrl substitutes url cver when client profile version differs`() {
        val headers = InnerTubeStreamResolver.resolveMediaHeadersForUrl(
            "https://rr1---sn.googlevideo.com/videoplayback?expire=1700020000&c=ANDROID_VR&cver=1.99.0"
        )
        assertTrue(headers["User-Agent"].orEmpty().contains("com.google.android.apps.youtube.vr.oculus/1.99.0"))
    }

    @Test
    fun `client policy stands down profile after cdn probe 403 failure`() {
        val policy = InnerTubeClientPolicy()
        policy.recordSuccess("TVHTML5")
        val stoodDown = policy.recordFailure(
            profileId = "TVHTML5",
            httpCode = 403,
            playabilityStatus = "CDN_PROBE_403",
            playabilityReason = "",
            nowMs = 2_000L
        )
        assertTrue(stoodDown)
        assertNull(policy.preferredClient.get())
        val ordered = policy.orderedCandidates(
            profiles = listOf("TVHTML5", "ANDROID_MUSIC", "ANDROID_VR"),
            idSelector = { it },
            nowMs = 3_000L
        )
        assertFalse(ordered.contains("TVHTML5"))
    }
}
