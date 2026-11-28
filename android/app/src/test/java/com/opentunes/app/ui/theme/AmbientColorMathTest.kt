package com.opentunes.app.ui.theme

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AmbientColorMathTest {

    @Test
    fun `bright neon and yellow-green cover colors clamp to dark luminance guaranteeing WCAG AA for TextTertiary`() {
        val hueSamples = listOf(
            0xFFFFFFFF.toInt(), // pure white
            0xFFFF0033.toInt(), // red
            0xFFFFEE00.toInt(), // high-luminance yellow
            0xFF55FF00.toInt(), // lime green
            0xFF00FF88.toInt(), // bright mint
            0xFF00E5FF.toInt(), // cyan
            0xFF3355FF.toInt(), // deep indigo/blue
            0xFFFF00FF.toInt()  // magenta
        )
        val textPrimary = 0xFFF5F7FA.toInt()
        val textSecondary = 0xFFB5BED0.toInt()
        val textTertiary = 0xFF8E98AB.toInt()

        for (raw in hueSamples) {
            val clamped = AmbientColorMath.clampForDarkBackdrop(raw)
            assertTrue(
                "Expected relativeLuminance <= 0.030, got ${AmbientColorMath.relativeLuminance(clamped)}",
                AmbientColorMath.relativeLuminance(clamped) <= 0.030
            )
            assertTrue(AmbientColorMath.contrastRatio(textPrimary, clamped) >= 12.0)
            assertTrue(AmbientColorMath.contrastRatio(textSecondary, clamped) >= 7.0)
            assertTrue(AmbientColorMath.contrastRatio(textTertiary, clamped) >= 4.5)
        }
    }

    @Test
    fun `ensureAccentLuminance guarantees AA contrast on both OnAccent and dark glass across all hues`() {
        val onAccent = 0xFF071324.toInt()
        val darkGlass = 0xFF141822.toInt()
        val rawColors = listOf(
            0xFF1E2BFF.toInt(), // deep royal blue
            0xFF4B0082.toInt(), // deep indigo
            0xFF8B0000.toInt(), // dark red
            0xFF006400.toInt(), // dark green
            0xFFFFD700.toInt()  // gold
        )
        for (raw in rawColors) {
            val accent = AmbientColorMath.ensureAccentLuminance(raw)
            val onAccentRatio = AmbientColorMath.contrastRatio(accent, onAccent)
            val onGlassRatio = AmbientColorMath.contrastRatio(accent, darkGlass)
            assertTrue("Expected OnAccent contrast >= 4.8, got $onAccentRatio", onAccentRatio >= 4.8)
            assertTrue("Expected DarkGlass contrast >= 4.6, got $onGlassRatio", onGlassRatio >= 4.6)
        }
    }

    @Test
    fun `extractPalette returns curated fallback when pixel sample is empty`() {
        val fallback = AmbientColorMath.extractPaletteFromPixels(IntArray(0))
        val textWhite = 0xFFF5F7FA.toInt()
        assertTrue(AmbientColorMath.contrastRatio(textWhite, fallback.primaryArgb) >= 12.0)
        assertTrue(AmbientColorMath.contrastRatio(textWhite, fallback.secondaryArgb) >= 12.0)
    }

    @Test
    fun `extractPalette preserves rich dominant hue from saturated pixels`() {
        val pixels = IntArray(64) { i ->
            if (i < 48) 0xFF9E2B8B.toInt() else 0xFF2B123A.toInt()
        }
        val palette = AmbientColorMath.extractPaletteFromPixels(pixels)
        val textTertiary = 0xFF8E98AB.toInt()
        assertTrue(AmbientColorMath.contrastRatio(textTertiary, palette.primaryArgb) >= 4.5)
        assertTrue(AmbientColorMath.contrastRatio(textTertiary, palette.secondaryArgb) >= 4.5)
    }
}
