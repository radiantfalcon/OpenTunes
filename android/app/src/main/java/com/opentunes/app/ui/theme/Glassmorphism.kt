package com.opentunes.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Optical chrome and matte panel helpers.
 * True Liquid Glass chrome is strictly reserved for the floating Bottom Navigation pill
 * and Mini-Player pill; all cards, lists, sheets, and drawers use clean DarkPanelSurface.
 */
object Glassmorphism {
    fun specularBorder(
        topStartAlpha: Float = 0.42f,
        bottomEndAlpha: Float = 0.12f,
        tint: Color = Color.White
    ): Brush {
        return Brush.linearGradient(
            colors = listOf(
                tint.copy(alpha = topStartAlpha),
                Color.White.copy(alpha = (topStartAlpha * 0.42f).coerceIn(0.06f, 0.30f)),
                Color.White.copy(alpha = bottomEndAlpha)
            ),
            start = Offset(0f, 0f),
            end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
        )
    }

    fun glowBorder(
        glowColor: Color = AccentBlue,
        alpha: Float = 0.65f
    ): Brush {
        return Brush.linearGradient(
            colors = listOf(
                glowColor.copy(alpha = alpha),
                Color.White.copy(alpha = 0.34f),
                glowColor.copy(alpha = (alpha * 0.48f).coerceAtLeast(0.12f))
            ),
            start = Offset(0f, 0f),
            end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
        )
    }

    fun opticalGlassBrush(
        tint: Color = Color.Transparent,
        elevated: Boolean = false,
        amoledBlack: Boolean = false
    ): Brush {
        val base = when {
            amoledBlack && elevated -> GlassSurfaceOpaqueFallback
            elevated -> GlassSurfaceElevated
            else -> GlassSurfaceBase
        }
        // Rich frosted satin density with vibrant ambient chromatic edges (neither too clear nor muddy)
        val topWash = if (tint.alpha > 0f) {
            tint.copy(alpha = if (elevated) 0.24f else 0.18f).compositeOver(base)
        } else {
            Color(0x1EFFFFFF).compositeOver(base)
        }
        val midWash = if (tint.alpha > 0f) {
            tint.copy(alpha = if (elevated) 0.12f else 0.08f).compositeOver(base)
        } else {
            base
        }
        val bottomAnchor = if (tint.alpha > 0f) {
            tint.copy(alpha = 0.16f).compositeOver(base)
        } else {
            base
        }
        return Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to topWash,
                0.48f to midWash,
                1.0f to bottomAnchor
            )
        )
    }

    fun topInnerSheen(): Brush {
        // Full-capsule milky frosted dispersion sheen with zero interior horizontal seams
        return Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = 0.19f),
                0.22f to Color.White.copy(alpha = 0.06f),
                0.55f to Color.White.copy(alpha = 0.015f),
                0.86f to Color.Transparent,
                1.0f to Color.White.copy(alpha = 0.07f)
            )
        )
    }

    fun applePerimeterRim(
        tint: Color = Color.Transparent,
        elevated: Boolean = false
    ): Brush {
        val topAlpha = if (elevated) 0.68f else 0.58f
        val accentEdge = if (tint.alpha > 0f) tint.copy(alpha = 0.48f) else Color.White.copy(alpha = 0.24f)
        return Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = topAlpha),
                0.28f to accentEdge,
                0.72f to Color.White.copy(alpha = 0.14f),
                1.0f to Color.White.copy(alpha = if (elevated) 0.30f else 0.24f)
            )
        )
    }
}

private class CachedGlassBrushes {
    var lastTint: Color = Color.Unspecified
    var lastBorderBrush: Brush? = null
    var glassFill: Brush? = null
    var resolvedBorder: Brush? = null
    var innerBevelRim: Brush? = null
}

/**
 * Apple-style frosted Liquid Glass capsule chrome (strictly used by BottomNavBar and MiniPlayerBar).
 * Renders frosted satin translucency with a perimeter-only dual optical bevel and zero interior line artifacts.
 */
fun Modifier.liquidGlassChrome(
    shape: Shape,
    tint: Color = Color.Transparent,
    tintState: State<Color>? = null,
    elevated: Boolean = false,
    borderWidth: Dp = 1.05.dp,
    shadowElevation: Dp = 22.dp,
    borderBrush: Brush? = null
): Modifier = composed {
    val amoled = LocalAmoledBlack.current
    val density = LocalDensity.current
    val elevationPx = remember(shadowElevation, density) { with(density) { shadowElevation.toPx() } }
    val innerSheen = remember { Glassmorphism.topInnerSheen() }
    val brushCache = remember(elevated, amoled) { CachedGlassBrushes() }

    this
        .graphicsLayer {
            this.shadowElevation = elevationPx
            this.shape = shape
            this.clip = true
            ambientShadowColor = Color.Black
            spotShadowColor = (tintState?.value ?: tint).let { c ->
                if (c.alpha > 0f) c.copy(alpha = 0.42f) else Color.Black
            }
        }
        .drawWithContent {
            val activeTint = tintState?.value ?: tint
            if (brushCache.lastTint != activeTint ||
                brushCache.lastBorderBrush !== borderBrush ||
                brushCache.glassFill == null
            ) {
                brushCache.lastTint = activeTint
                brushCache.lastBorderBrush = borderBrush
                brushCache.glassFill = Glassmorphism.opticalGlassBrush(
                    tint = activeTint,
                    elevated = elevated,
                    amoledBlack = amoled
                )
                brushCache.resolvedBorder = borderBrush
                    ?: Glassmorphism.applePerimeterRim(tint = activeTint, elevated = elevated)
                brushCache.innerBevelRim = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.White.copy(alpha = 0.20f),
                        0.35f to if (activeTint.alpha > 0f) activeTint.copy(alpha = 0.10f) else Color.Transparent,
                        0.75f to Color.Transparent,
                        1.0f to Color.White.copy(alpha = 0.08f)
                    )
                )
            }

            drawRect(brush = brushCache.glassFill!!)
            // Render frosted dispersion sheen under child content so foreground icons/text stay crisp
            drawRect(brush = innerSheen)
            drawContent()

            val inset = 1.4.dp.toPx()
            val insetOutline = shape.createOutline(
                size = Size(
                    (size.width - inset * 2f).coerceAtLeast(0f),
                    (size.height - inset * 2f).coerceAtLeast(0f)
                ),
                layoutDirection = layoutDirection,
                density = this
            )
            when (insetOutline) {
                is Outline.Rounded -> {
                    drawRoundRect(
                        brush = brushCache.innerBevelRim!!,
                        topLeft = Offset(inset, inset),
                        size = Size(insetOutline.roundRect.width, insetOutline.roundRect.height),
                        cornerRadius = insetOutline.roundRect.topLeftCornerRadius,
                        style = Stroke(width = 0.65.dp.toPx())
                    )
                }
                else -> {
                    val radius = ((size.height - inset * 2f) * 0.5f).coerceAtLeast(0f)
                    drawRoundRect(
                        brush = brushCache.innerBevelRim!!,
                        topLeft = Offset(inset, inset),
                        size = Size(
                            (size.width - inset * 2f).coerceAtLeast(0f),
                            (size.height - inset * 2f).coerceAtLeast(0f)
                        ),
                        cornerRadius = CornerRadius(radius, radius),
                        style = Stroke(width = 0.65.dp.toPx())
                    )
                }
            }
            drawOutline(
                outline = shape.createOutline(size, layoutDirection, this),
                brush = brushCache.resolvedBorder!!,
                style = Stroke(width = borderWidth.toPx())
            )
        }
}

@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    tint: Color = Color.Transparent,
    tintState: State<Color>? = null,
    elevated: Boolean = false,
    shadowElevation: Dp = 14.dp,
    borderBrush: Brush? = null,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier.liquidGlassChrome(
            shape = shape,
            tint = tint,
            tintState = tintState,
            elevated = elevated,
            shadowElevation = shadowElevation,
            borderBrush = borderBrush
        ),
        content = content
    )
}

/**
 * Lightweight, high-FPS dark tonal card/panel surface without glass blur or sheen overdraw.
 * Used for cards, search bar, compact download window, sheets, and drawers.
 */
@Composable
fun DarkPanelSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    tint: Color = Color.Transparent,
    elevated: Boolean = false,
    borderColor: Color = if (elevated) PanelBorderStrong else PanelBorderSubtle,
    borderBrush: Brush? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val amoled = LocalAmoledBlack.current
    val base = when {
        amoled && elevated -> Color(0xFF151A25)
        elevated -> DarkCardElevated
        else -> DarkCard
    }
    val surfaceColor = remember(tint, base) {
        if (tint.alpha > 0f) tint.copy(alpha = 0.08f).compositeOver(base) else base
    }

    val shapedModifier = modifier
        .clip(shape)
        .background(surfaceColor, shape)
        .then(
            if (borderBrush != null) {
                Modifier.border(0.85.dp, borderBrush, shape)
            } else {
                Modifier.border(0.8.dp, borderColor, shape)
            }
        )

    Box(modifier = shapedModifier, content = content)
}
