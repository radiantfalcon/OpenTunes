package com.opentunes.app.core.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LrcParserTest {

    @Test
    fun `parses standard mm ss xx, mm ss xxx, multi-timestamps, offset, and strips BOM`() {
        val raw = "\uFEFF" + """
            [ti:Starlight]
            [ar:Muse]
            [offset:500]
            [00:10.50]First sung line
            [00:20.125][01:05.00]Repeated chorus line
            [00:30]Short minute second line
        """.trimIndent()

        val parsed = LrcParser.parse(raw)
        assertTrue(parsed.isSynced)
        assertEquals(4, parsed.lines.size)

        // offset:500 advances display timestamps by -500ms
        assertEquals(10_000L, parsed.lines[0].timeMs)
        assertEquals("First sung line", parsed.lines[0].text)

        assertEquals(19_625L, parsed.lines[1].timeMs)
        assertEquals("Repeated chorus line", parsed.lines[1].text)

        assertEquals(29_500L, parsed.lines[2].timeMs)
        assertEquals("Short minute second line", parsed.lines[2].text)

        assertEquals(64_500L, parsed.lines[3].timeMs)
        assertEquals("Repeated chorus line", parsed.lines[3].text)
    }

    @Test
    fun `negative offset delays timestamps without negative clamping error`() {
        val raw = """
            [offset:-1000]
            [00:01.00]Start line
        """.trimIndent()
        val parsed = LrcParser.parse(raw)
        assertTrue(parsed.isSynced)
        assertEquals(2_000L, parsed.lines[0].timeMs)

        val earlyOffset = """
            [offset:5000]
            [00:02.00]Very early line
        """.trimIndent()
        val clamped = LrcParser.parse(earlyOffset)
        assertEquals(0L, clamped.lines[0].timeMs)
    }

    @Test
    fun `findActiveLineIndex returns highest matching line via binary search`() {
        val lines = listOf(
            LrcLine(5_000L, "Line 1"),
            LrcLine(10_000L, "Line 2"),
            LrcLine(15_000L, "Line 3")
        )
        assertEquals(-1, LrcParser.findActiveLineIndex(lines, 4_999L))
        assertEquals(0, LrcParser.findActiveLineIndex(lines, 5_000L))
        assertEquals(0, LrcParser.findActiveLineIndex(lines, 9_999L))
        assertEquals(1, LrcParser.findActiveLineIndex(lines, 10_000L))
        assertEquals(2, LrcParser.findActiveLineIndex(lines, 25_000L))
    }

    @Test
    fun `unsynced plain text falls back cleanly with isSynced false`() {
        val plain = "Line one of plain lyrics\n\nLine two of plain lyrics"
        val parsed = LrcParser.parse(plain)
        assertFalse(parsed.isSynced)
        assertTrue(parsed.lines.isEmpty())
        assertEquals(listOf("Line one of plain lyrics", "Line two of plain lyrics"), parsed.plainFallback)
    }

    @Test
    fun `resolveLocalLrcFile finds sibling matching audio filename and normalized fallback`() {
        val tempDir = java.nio.file.Files.createTempDirectory("opentunes_lrc_test_").toFile()
        try {
            val audio = File(tempDir, "001 - Midnight City (Live) - M83.mp3").apply { writeText("audio") }
            val exactLrc = File(tempDir, "001 - Midnight City (Live) - M83.lrc").apply {
                writeText("[00:01.00]Waiting in a car")
            }
            assertEquals(exactLrc.canonicalPath, LrcParser.resolveLocalLrcFile(audio)?.canonicalPath)

            // Test non-exact sanitized title fallback when exact filename differs slightly
            exactLrc.delete()
            val fallbackAudio = File(tempDir, "002 - Song_Name_ - Artist.mp3").apply { writeText("audio2") }
            val cleanLrc = File(tempDir, "Song Name - Artist.lrc").apply {
                writeText("[00:02.00]Fallback matched")
            }
            assertEquals(cleanLrc.canonicalPath, LrcParser.resolveLocalLrcFile(fallbackAudio, titleHint = "Song:Name?", artistHint = "Artist")?.canonicalPath)

            // Non-existent returns null
            assertNull(LrcParser.resolveLocalLrcFile(File(tempDir, "Missing.mp3")))
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
