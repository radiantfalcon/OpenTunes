package com.opentunes.app.ui.theme

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

data class AmbientPaletteArgb(
    val primaryArgb: Int,
    val secondaryArgb: Int,
    val accentArgb: Int
)

object AmbientColorMath {
    // Curated deep slate-cobalt & deep sea-teal fallback (avoids generic blue-purple default)
    val FallbackPalette = AmbientPaletteArgb(
        primaryArgb = 0xFF12263E.toInt(),
        secondaryArgb = 0xFF0B2A2F.toInt(),
        accentArgb = 0xFF8AB4F8.toInt()
    )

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

        val primaryRaw = averageBucketRgb(hueRedSum[bestBucket], hueGreenSum[bestBucket], hueBlueSum[bestBucket], hueBuckets[bestBucket])

        // Pick a second distinct bucket at least 3 buckets away in hue if populated
        var secondBucket = -1
        for (i in hueBuckets.indices) {
            if (hueBuckets[i] == 0) continue
            val dist = min(abs(i - bestBucket), 24 - abs(i - bestBucket))
            if (dist >= 3 && (secondBucket == -1 || hueBuckets[i] > hueBuckets[secondBucket])) {
                secondBucket = i
            }
        }

        val secondaryRaw = if (secondBucket != -1) {
            averageBucketRgb(hueRedSum[secondBucket], hueGreenSum[secondBucket], hueBlueSum[secondBucket], hueBuckets[secondBucket])
        } else {
            shiftLightness(primaryRaw, factor = 0.65f)
        }

        val primaryBackdrop = clampForDarkBackdrop(primaryRaw, maxLightness = 0.22f, maxSaturation = 0.62f)
        val secondaryBackdrop = clampForDarkBackdrop(secondaryRaw, maxLightness = 0.15f, maxSaturation = 0.52f)
        val accent = ensureAccentLuminance(primaryRaw)

        return AmbientPaletteArgb(
            primaryArgb = primaryBackdrop,
            secondaryArgb = secondaryBackdrop,
            accentArgb = accent
        )
    }

    fun clampForDarkBackdrop(
        argb: Int,
        maxLightness: Float = 0.22f,
        maxSaturation: Float = 0.62f
    ): Int {
        val hsl = FloatArray(3)
        rgbToHsl(argb, hsl)
        hsl[1] = hsl[1].coerceIn(0.18f, maxSaturation)
        hsl[2] = hsl[2].coerceIn(0.08f, maxLightness)
        return hslToRgb(hsl)
    }

    fun ensureAccentLuminance(argb: Int): Int {
        val hsl = FloatArray(3)
        rgbToHsl(argb, hsl)
        if (hsl[1] < 0.20f) return FallbackPalette.accentArgb
        hsl[1] = hsl[1].coerceIn(0.45f, 0.85f)
        hsl[2] = hsl[2].coerceIn(0.68f, 0.82f)
        return hslToRgb(hsl)
    }

    fun contrastRatio(fgArgb: Int, bgArgb: Int): Double {
        val l1 = relativeLuminance(fgArgb)
        val l2 = relativeLuminance(bgArgb)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun relativeLuminance(argb: Int): Double {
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

    private fun shiftLightness(argb: Int, factor: Float): Int {
        val hsl = FloatArray(3)
        rgbToHsl(argb, hsl)
        hsl[2] = (hsl[2] * factor).coerceIn(0.06f, 0.20f)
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
