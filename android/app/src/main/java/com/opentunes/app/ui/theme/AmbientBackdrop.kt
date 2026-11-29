package com.opentunes.app.ui.theme

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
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
    val tertiaryGlow: Color,
    val accentTint: Color
)

/**
 * State-holder exposing animated colors via State<Color> so Draw-phase consumers
 * cross-fade without recomposing child UI trees on every animation frame.
 */
@Stable
class AmbientPaletteState(
    val primaryState: State<Color>,
    val secondaryState: State<Color>,
    val tertiaryState: State<Color>,
    val accentState: State<Color>,
    val targetAccent: Color
) {
    fun snapshot(): AmbientPalette = AmbientPalette(
        primaryGlow = primaryState.value,
        secondaryGlow = secondaryState.value,
        tertiaryGlow = tertiaryState.value,
        accentTint = targetAccent
    )
}

object CoverPaletteCache {
    private val cache = LruCache<String, AmbientPalette>(64)

    fun get(key: String): AmbientPalette? = synchronized(cache) { cache.get(key) }
    fun put(key: String, palette: AmbientPalette) = synchronized(cache) { cache.put(key, palette) }
}

private fun AmbientPaletteArgb.toCompose(): AmbientPalette = AmbientPalette(
    primaryGlow = Color(primaryArgb),
    secondaryGlow = Color(secondaryArgb),
    tertiaryGlow = Color(tertiaryArgb),
    accentTint = Color(accentArgb)
)

@Composable
fun rememberAmbientPaletteState(
    coverUrl: String?,
    fallbackAccent: Color = Color(AmbientColorMath.FallbackPalette.accentArgb)
): AmbientPaletteState {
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
    val animatedPrimary = animateColorAsState(targetPalette.primaryGlow, spec, label = "AmbientPrimary")
    val animatedSecondary = animateColorAsState(targetPalette.secondaryGlow, spec, label = "AmbientSecondary")
    val animatedTertiary = animateColorAsState(targetPalette.tertiaryGlow, spec, label = "AmbientTertiary")
    val animatedAccent = animateColorAsState(targetPalette.accentTint, spec, label = "AmbientAccent")

    return remember(targetPalette.accentTint) {
        AmbientPaletteState(
            primaryState = animatedPrimary,
            secondaryState = animatedSecondary,
            tertiaryState = animatedTertiary,
            accentState = animatedAccent,
            targetAccent = targetPalette.accentTint
        )
    }
}

@Composable
fun AmbientBackdrop(
    paletteState: AmbientPaletteState,
    amoledBlack: Boolean,
    modifier: Modifier = Modifier,
    intensity: Float = 1.0f,
    content: @Composable BoxScope.() -> Unit
) {
    val baseBg = if (amoledBlack) PureBlack else MidnightCanvas
    val clampedIntensity = intensity.coerceIn(0.55f, 1.15f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseBg)
    ) {
        // Hardware-blitted low-res cached atmospheric gradient surface (< 0.1ms GPU blit per frame)
        val rasterCache = remember { BackdropRasterCache() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val dstW = size.width.toInt().coerceAtLeast(1)
                    val dstH = size.height.toInt().coerceAtLeast(1)
                    onDrawBehind {
                        val bmp = rasterCache.resolveBitmap(
                            primary = paletteState.primaryState.value,
                            secondary = paletteState.secondaryState.value,
                            tertiary = paletteState.tertiaryState.value,
                            baseBg = baseBg,
                            intensity = clampedIntensity
                        )
                        drawImage(
                            image = bmp,
                            dstSize = IntSize(dstW, dstH),
                            filterQuality = FilterQuality.Medium
                        )
                    }
                }
        )

        content()
    }
}

private class BackdropRasterCache {
    private val texWidth = 180
    private val texHeight = 396
    private val bitmap = ImageBitmap(texWidth, texHeight, ImageBitmapConfig.Argb8888)
    private val canvas = ComposeCanvas(bitmap)
    private val drawScope = CanvasDrawScope()

    private var lastPrimary = Color.Unspecified
    private var lastSecondary = Color.Unspecified
    private var lastTertiary = Color.Unspecified
    private var lastBase = Color.Unspecified
    private var lastIntensity = -1f

    fun resolveBitmap(
        primary: Color,
        secondary: Color,
        tertiary: Color,
        baseBg: Color,
        intensity: Float
    ): ImageBitmap {
        if (lastPrimary == primary &&
            lastSecondary == secondary &&
            lastTertiary == tertiary &&
            lastBase == baseBg &&
            lastIntensity == intensity
        ) {
            return bitmap
        }

        val w = texWidth.toFloat()
        val h = texHeight.toFloat()

        drawScope.draw(
            density = Density(1f, 1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = canvas,
            size = Size(w, h)
        ) {
            drawRect(color = baseBg)

            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to primary.copy(alpha = (0.86f * intensity).coerceAtMost(0.95f)),
                        0.32f to primary.copy(alpha = 0.54f * intensity),
                        0.68f to primary.copy(alpha = 0.16f * intensity),
                        1.0f to Color.Transparent
                    ),
                    center = Offset(w * 0.20f, h * 0.12f),
                    radius = w * 1.15f
                ),
                radius = w * 1.15f,
                center = Offset(w * 0.20f, h * 0.12f)
            )

            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to secondary.copy(alpha = (0.78f * intensity).coerceAtMost(0.90f)),
                        0.38f to secondary.copy(alpha = 0.40f * intensity),
                        0.75f to secondary.copy(alpha = 0.10f * intensity),
                        1.0f to Color.Transparent
                    ),
                    center = Offset(w * 0.88f, h * 0.26f),
                    radius = w * 0.98f
                ),
                radius = w * 0.98f,
                center = Offset(w * 0.88f, h * 0.26f)
            )

            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to tertiary.copy(alpha = 0.42f * intensity),
                        0.55f to tertiary.copy(alpha = 0.14f * intensity),
                        1.0f to Color.Transparent
                    ),
                    center = Offset(w * 0.50f, h * 0.62f),
                    radius = w * 0.95f
                ),
                radius = w * 0.95f,
                center = Offset(w * 0.50f, h * 0.62f)
            )

            drawRect(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to primary.copy(alpha = 0.28f * intensity),
                        0.22f to secondary.copy(alpha = 0.18f),
                        0.48f to baseBg.copy(alpha = 0.72f),
                        0.72f to baseBg.copy(alpha = 0.94f),
                        1.0f to baseBg
                    )
                )
            )
        }

        lastPrimary = primary
        lastSecondary = secondary
        lastTertiary = tertiary
        lastBase = baseBg
        lastIntensity = intensity
        return bitmap
    }
}
