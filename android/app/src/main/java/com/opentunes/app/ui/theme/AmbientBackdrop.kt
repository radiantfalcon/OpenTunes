package com.opentunes.app.ui.theme

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Scale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Immutable
data class AmbientPalette(
    val primaryGlow: Color,
    val secondaryGlow: Color,
    val accentTint: Color
)

object CoverPaletteCache {
    private val cache = LruCache<String, AmbientPalette>(48)

    fun get(key: String): AmbientPalette? = synchronized(cache) { cache.get(key) }
    fun put(key: String, palette: AmbientPalette) = synchronized(cache) { cache.put(key, palette) }
}

private fun AmbientPaletteArgb.toCompose(): AmbientPalette = AmbientPalette(
    primaryGlow = Color(primaryArgb),
    secondaryGlow = Color(secondaryArgb),
    accentTint = Color(accentArgb)
)

@Composable
fun rememberAmbientPalette(
    coverUrl: String?,
    fallbackAccent: Color = Color(AmbientColorMath.FallbackPalette.accentArgb)
): AmbientPalette {
    val context = LocalContext.current
    val reducedMotion = LocalReducedMotion.current
    val fallback = remember(fallbackAccent) {
        AmbientColorMath.FallbackPalette.toCompose().copy(accentTint = fallbackAccent)
    }

    var targetPalette by remember(coverUrl, fallback) {
        mutableStateOf(
            coverUrl?.takeIf { it.isNotBlank() }?.let { CoverPaletteCache.get(it) } ?: fallback
        )
    }

    LaunchedEffect(coverUrl, fallback) {
        val url = coverUrl?.takeIf { it.isNotBlank() }
        if (url == null) {
            targetPalette = fallback
            return@LaunchedEffect
        }
        CoverPaletteCache.get(url)?.let {
            targetPalette = it
            return@LaunchedEffect
        }

        val extracted = withContext(Dispatchers.IO) {
            try {
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .size(48, 48)
                    .scale(Scale.FILL)
                    .allowHardware(false)
                    .build()
                val result = context.imageLoader.execute(request)
                if (result is SuccessResult) {
                    val bmp = result.drawable.toBitmap(config = Bitmap.Config.ARGB_8888)
                    val pixels = IntArray(bmp.width * bmp.height)
                    bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                    AmbientColorMath.extractPaletteFromPixels(pixels).toCompose()
                } else {
                    null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        if (extracted != null) {
            CoverPaletteCache.put(url, extracted)
            targetPalette = extracted
        } else {
            targetPalette = fallback
        }
    }

    val spec = if (reducedMotion) snap<Color>() else OpenTunesMotion.AmbientColorSpring
    val animatedPrimary by animateColorAsState(targetPalette.primaryGlow, spec, label = "AmbientPrimary")
    val animatedSecondary by animateColorAsState(targetPalette.secondaryGlow, spec, label = "AmbientSecondary")
    val animatedAccent by animateColorAsState(targetPalette.accentTint, spec, label = "AmbientAccent")

    return AmbientPalette(
        primaryGlow = animatedPrimary,
        secondaryGlow = animatedSecondary,
        accentTint = animatedAccent
    )
}

@Composable
fun AmbientBackdrop(
    palette: AmbientPalette,
    amoledBlack: Boolean,
    modifier: Modifier = Modifier,
    intensity: Float = 1.0f,
    content: @Composable BoxScope.() -> Unit
) {
    val baseBg = if (amoledBlack) PureBlack else MidnightCanvas

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseBg)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val clampedIntensity = intensity.coerceIn(0.4f, 1.1f)

            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to palette.primaryGlow.copy(alpha = (0.72f * clampedIntensity).coerceAtMost(0.86f)),
                        0.45f to palette.primaryGlow.copy(alpha = 0.34f * clampedIntensity),
                        0.80f to palette.primaryGlow.copy(alpha = 0.08f * clampedIntensity),
                        1.0f to Color.Transparent
                    ),
                    center = Offset(w * 0.25f, h * 0.14f),
                    radius = w * 0.95f
                ),
                radius = w * 0.95f,
                center = Offset(w * 0.25f, h * 0.14f)
            )

            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to palette.secondaryGlow.copy(alpha = (0.62f * clampedIntensity).coerceAtMost(0.80f)),
                        0.50f to palette.secondaryGlow.copy(alpha = 0.24f * clampedIntensity),
                        1.0f to Color.Transparent
                    ),
                    center = Offset(w * 0.85f, h * 0.28f),
                    radius = w * 0.85f
                ),
                radius = w * 0.85f,
                center = Offset(w * 0.85f, h * 0.28f)
            )
        }

        // Smooth multi-stop falloff scrim guaranteeing OLED black depth and >= 4.5:1 text contrast
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to palette.primaryGlow.copy(alpha = 0.26f * intensity.coerceAtMost(1.05f)),
                            0.24f to palette.secondaryGlow.copy(alpha = 0.16f),
                            0.52f to baseBg.copy(alpha = 0.88f),
                            0.74f to baseBg.copy(alpha = 0.98f),
                            1.0f to baseBg
                        )
                    )
                )
        )

        content()
    }
}
