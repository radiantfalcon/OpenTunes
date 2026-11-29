package com.opentunes.app.ui.theme

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

data class AmbientPaletteArgb(
    val primaryArgb: Int,
    val secondaryArgb: Int,
    val accentArgb: Int,
    val tertiaryArgb: Int = primaryArgb
)

object AmbientColorMath {
    // Rich deep indigo-teal studio fallback
    val FallbackPalette = AmbientPaletteArgb(
        primaryArgb = 0xFF132945.toInt(),
        secondaryArgb = 0xFF0C2E35.toInt(),
        accentArgb = 0xFF8AB4F8.toInt(),
        tertiaryArgb = 0xFF1E1938.toInt()
    )

    private const val ON_ACCENT_ARGB = 0xFF071324.toInt()
    private const val DARK_SURFACE_ARGB = 0xFF141822.toInt()

    fun extractPaletteFromPixels(pixels: IntArray): AmbientPaletteArgb {
        if (pixels.isEmpty()) return FallbackPalette

        val hueBuckets = IntArray(24)
        val hueRedSum = LongArray(24)
        val hueGreenSum = LongArray(24)
        val hueBlueSum = LongArray(24)
        var validCount = 0

        val hsl = FloatArray(3)
        for (pixel in pixels) {
            val alpha = (pixel ushr 24) and 0xFF
            if (alpha < 128) continue
            rgbToHsl(pixel, hsl)
            val sat = hsl[1]
            val light = hsl[2]
            if (sat < 0.14f || light < 0.08f || light > 0.92f) continue

            val bucket = ((hsl[0] / 360f) * 24f).toInt().coerceIn(0, 23)
            val weight = if (sat > 0.45f) 3 else 1
            hueBuckets[bucket] += weight
            hueRedSum[bucket] += ((pixel ushr 16) and 0xFF) * weight.toLong()
            hueGreenSum[bucket] += ((pixel ushr 8) and 0xFF) * weight.toLong()
            hueBlueSum[bucket] += (pixel and 0xFF) * weight.toLong()
            validCount++
        }

        if (validCount == 0) return FallbackPalette

        var bestBucket = 0
        for (i in 1 until hueBuckets.size) {
            if (hueBuckets[i] > hueBuckets[bestBucket]) bestBucket = i
        }
        if (hueBuckets[bestBucket] == 0) return FallbackPalette

        val primaryRaw = averageBucketRgb(
            hueRedSum[bestBucket],
            hueGreenSum[bestBucket],
            hueBlueSum[bestBucket],
            hueBuckets[bestBucket]
        )

        var secondBucket = -1
        for (i in hueBuckets.indices) {
            if (hueBuckets[i] == 0) continue
            val dist = min(abs(i - bestBucket), 24 - abs(i - bestBucket))
            if (dist >= 3 && (secondBucket == -1 || hueBuckets[i] > hueBuckets[secondBucket])) {
                secondBucket = i
            }
        }

        val secondaryRaw = if (secondBucket != -1) {
            averageBucketRgb(
                hueRedSum[secondBucket],
                hueGreenSum[secondBucket],
                hueBlueSum[secondBucket],
                hueBuckets[secondBucket]
            )
        } else {
            shiftHueAndLightness(primaryRaw, hueShiftDeg = 28f, lightnessFactor = 0.72f)
        }

        val tertiaryRaw = shiftHueAndLightness(primaryRaw, hueShiftDeg = -32f, lightnessFactor = 0.54f)

        val primaryBackdrop = clampForDarkBackdrop(primaryRaw, maxRelativeLuminance = 0.028, maxSaturation = 0.66f)
        val secondaryBackdrop = clampForDarkBackdrop(secondaryRaw, maxRelativeLuminance = 0.022, maxSaturation = 0.58f)
        val tertiaryBackdrop = clampForDarkBackdrop(tertiaryRaw, maxRelativeLuminance = 0.016, maxSaturation = 0.50f)
        val accent = ensureAccentLuminance(primaryRaw)

        return AmbientPaletteArgb(
            primaryArgb = primaryBackdrop,
            secondaryArgb = secondaryBackdrop,
            accentArgb = accent,
            tertiaryArgb = tertiaryBackdrop
        )
    }

    /**
     * Clamps backdrop color by actual WCAG relative luminance (<= 0.028) rather than HSL lightness alone,
     * guaranteeing >= 4.5:1 contrast even for high-luminance yellow, green, and cyan hues.
     */
    fun clampForDarkBackdrop(
        argb: Int,
        maxRelativeLuminance: Double = 0.028,
        maxSaturation: Float = 0.66f
    ): Int {
        val hsl = FloatArray(3)
        rgbToHsl(argb, hsl)
        hsl[1] = hsl[1].coerceIn(0.22f, maxSaturation)
        hsl[2] = hsl[2].coerceIn(0.08f, 0.25f)

        var candidate = hslToRgb(hsl)
        var guard = 0
        while (relativeLuminance(candidate) > maxRelativeLuminance && hsl[2] > 0.03f && guard < 28) {
            hsl[2] = (hsl[2] - 0.012f).coerceAtLeast(0.03f)
            candidate = hslToRgb(hsl)
            guard++
        }
        return candidate
    }

    /**
     * Ensures extracted accent passes WCAG AA (>= 4.5:1) both as foreground text on dark glass
     * and as a button fill behind OnAccent (#071324), including deep indigo/blue hues.
     */
    fun ensureAccentLuminance(argb: Int): Int {
        val hsl = FloatArray(3)
        rgbToHsl(argb, hsl)
        if (hsl[1] < 0.20f) return FallbackPalette.accentArgb
        hsl[1] = hsl[1].coerceIn(0.42f, 0.85f)
        hsl[2] = hsl[2].coerceIn(0.62f, 0.86f)

        var candidate = hslToRgb(hsl)
        var guard = 0
        while (
            (contrastRatio(candidate, ON_ACCENT_ARGB) < 5.5 || contrastRatio(candidate, DARK_SURFACE_ARGB) < 5.0) &&
            hsl[2] < 0.90f &&
            guard < 24
        ) {
            hsl[2] = (hsl[2] + 0.02f).coerceAtMost(0.90f)
            candidate = hslToRgb(hsl)
            guard++
        }
        return if (contrastRatio(candidate, ON_ACCENT_ARGB) >= 4.8 && contrastRatio(candidate, DARK_SURFACE_ARGB) >= 4.6) {
            candidate
        } else {
            FallbackPalette.accentArgb
        }
    }

    fun contrastRatio(fgArgb: Int, bgArgb: Int): Double {
        val l1 = relativeLuminance(fgArgb)
        val l2 = relativeLuminance(bgArgb)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    fun relativeLuminance(argb: Int): Double {
        val r = linearize(((argb ushr 16) and 0xFF) / 255.0)
        val g = linearize(((argb ushr 8) and 0xFF) / 255.0)
        val b = linearize((argb and 0xFF) / 255.0)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun linearize(c: Double): Double {
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun averageBucketRgb(rSum: Long, gSum: Long, bSum: Long, weight: Int): Int {
        val r = (rSum / weight).toInt().coerceIn(0, 255)
        val g = (gSum / weight).toInt().coerceIn(0, 255)
        val b = (bSum / weight).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun shiftHueAndLightness(argb: Int, hueShiftDeg: Float, lightnessFactor: Float): Int {
        val hsl = FloatArray(3)
        rgbToHsl(argb, hsl)
        hsl[0] = ((hsl[0] + hueShiftDeg) % 360f + 360f) % 360f
        hsl[1] = (hsl[1] * 0.92f).coerceIn(0.20f, 0.75f)
        hsl[2] = (hsl[2] * lightnessFactor).coerceIn(0.06f, 0.22f)
        return hslToRgb(hsl)
    }

    fun rgbToHsl(argb: Int, out: FloatArray) {
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC
        val l = (maxC + minC) / 2f
        val s = if (delta == 0f) 0f else delta / (1f - abs(2f * l - 1f))
        var h = when {
            delta == 0f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }
        if (h < 0f) h += 360f
        out[0] = h
        out[1] = s.coerceIn(0f, 1f)
        out[2] = l.coerceIn(0f, 1f)
    }

    fun hslToRgb(hsl: FloatArray): Int {
        val h = ((hsl[0] % 360f) + 360f) % 360f
        val s = hsl[1].coerceIn(0f, 1f)
        val l = hsl[2].coerceIn(0f, 1f)
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = l - c / 2f

        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val r = ((r1 + m) * 255f).toInt().coerceIn(0, 255)
        val g = ((g1 + m) * 255f).toInt().coerceIn(0, 255)
        val b = ((b1 + m) * 255f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
