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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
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

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseBg)
    ) {
        // Pure Draw-phase multi-stop radial + vertical atmospheric canvas (zero child recomposition on color transition)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val primary = paletteState.primaryState.value
            val secondary = paletteState.secondaryState.value
            val tertiary = paletteState.tertiaryState.value

            val w = size.width
            val h = size.height
            val clampedIntensity = intensity.coerceIn(0.55f, 1.15f)

            // 1. Wide top-left atmospheric studio wash
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to primary.copy(alpha = (0.86f * clampedIntensity).coerceAtMost(0.95f)),
                        0.32f to primary.copy(alpha = 0.54f * clampedIntensity),
                        0.68f to primary.copy(alpha = 0.16f * clampedIntensity),
                        1.0f to Color.Transparent
                    ),
                    center = Offset(w * 0.20f, h * 0.12f),
                    radius = w * 1.15f
                ),
                radius = w * 1.15f,
                center = Offset(w * 0.20f, h * 0.12f)
            )

            // 2. Complementary right mid-tone bloom
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to secondary.copy(alpha = (0.78f * clampedIntensity).coerceAtMost(0.90f)),
                        0.38f to secondary.copy(alpha = 0.40f * clampedIntensity),
                        0.75f to secondary.copy(alpha = 0.10f * clampedIntensity),
                        1.0f to Color.Transparent
                    ),
                    center = Offset(w * 0.88f, h * 0.26f),
                    radius = w * 0.98f
                ),
                radius = w * 0.98f,
                center = Offset(w * 0.88f, h * 0.26f)
            )

            // 3. Soft lower-mid harmonic fill behind floating chrome so capsules refract rich color
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to tertiary.copy(alpha = 0.42f * clampedIntensity),
                        0.55f to tertiary.copy(alpha = 0.14f * clampedIntensity),
                        1.0f to Color.Transparent
                    ),
                    center = Offset(w * 0.50f, h * 0.62f),
                    radius = w * 0.95f
                ),
                radius = w * 0.95f,
                center = Offset(w * 0.50f, h * 0.62f)
            )

            // 4. Multi-stop vertical velvet falloff for smooth transition & >= 4.5:1 legibility
            drawRect(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to primary.copy(alpha = 0.28f * clampedIntensity),
                        0.22f to secondary.copy(alpha = 0.18f),
                        0.48f to baseBg.copy(alpha = 0.72f),
                        0.72f to baseBg.copy(alpha = 0.94f),
                        1.0f to baseBg
                    )
                )
            )
        }

        content()
    }
}
