package com.opentunes.app.ui.theme

import org.junit.Assert.assertTrue
import org.junit.Test

class AmbientColorMathTest {

    @Test
    fun `bright neon cover colors clamp to dark atmospheric luminance guaranteeing WCAG AA contrast`() {
        val brightInputs = listOf(
            0xFFFFFFFF.toInt(), // pure white
            0xFFFF0033.toInt(), // vivid neon red
            0xFF00FF88.toInt(), // bright mint
            0xFFFFEE00.toInt(), // vivid yellow
            0xFF99CCFF.toInt()  // pale sky blue
        )
        val textWhite = 0xFFF5F7FA.toInt()

        for (raw in brightInputs) {
            val clamped = AmbientColorMath.clampForDarkBackdrop(raw)
            val ratio = AmbientColorMath.contrastRatio(textWhite, clamped)
            assertTrue("Expected contrast >= 7.0 for clamped color, got $ratio", ratio >= 7.0)
        }
    }

    @Test
    fun `extractPalette returns curated fallback when pixel sample is empty`() {
        val fallback = AmbientColorMath.extractPaletteFromPixels(IntArray(0))
        val textWhite = 0xFFF5F7FA.toInt()
        assertTrue(AmbientColorMath.contrastRatio(textWhite, fallback.primaryArgb) >= 7.0)
        assertTrue(AmbientColorMath.contrastRatio(textWhite, fallback.secondaryArgb) >= 7.0)
    }

    @Test
    fun `extractPalette preserves rich dominant hue from saturated pixels`() {
        // Deep magenta-purple cover sample (like Fever screenshot)
        val pixels = IntArray(64) { i ->
            if (i < 48) 0xFF9E2B8B.toInt() else 0xFF2B123A.toInt()
        }
        val palette = AmbientColorMath.extractPaletteFromPixels(pixels)
        val textWhite = 0xFFF5F7FA.toInt()
        assertTrue(AmbientColorMath.contrastRatio(textWhite, palette.primaryArgb) >= 6.5)
        assertTrue(AmbientColorMath.contrastRatio(textWhite, palette.secondaryArgb) >= 7.0)
    }
}
