package com.opentunes.app.core.youtube

import org.junit.Assert.assertEquals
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
}
