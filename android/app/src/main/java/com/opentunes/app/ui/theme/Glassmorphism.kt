package com.opentunes.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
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
        val topWash = if (tint.alpha > 0f) {
            tint.copy(alpha = if (elevated) 0.22f else 0.16f).compositeOver(base)
        } else {
            Color(0x16FFFFFF).compositeOver(base)
        }
        val midWash = if (tint.alpha > 0f) {
            tint.copy(alpha = if (elevated) 0.11f else 0.08f).compositeOver(base)
        } else {
            base
        }
        val bottomAnchor = if (amoledBlack) {
            Color(0xEB070A11)
        } else {
            Color(0xEB0B101C)
        }
        return Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to topWash,
                0.42f to midWash,
                1.0f to bottomAnchor
            )
        )
    }

    fun topInnerSheen(): Brush {
        return Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = 0.15f),
                0.24f to Color.White.copy(alpha = 0.04f),
                0.55f to Color.Transparent,
                1.0f to Color.Black.copy(alpha = 0.10f)
            )
        )
    }
}

/**
 * Optical Liquid Glass capsule chrome (strictly used by BottomNavBar and MiniPlayerBar).
 */
fun Modifier.liquidGlassChrome(
    shape: Shape,
    tint: Color = Color.Transparent,
    elevated: Boolean = false,
    borderWidth: Dp = 0.95.dp,
    shadowElevation: Dp = 16.dp,
    borderBrush: Brush? = null
): Modifier = composed {
    val amoled = LocalAmoledBlack.current
    val density = LocalDensity.current
    val elevationPx = remember(shadowElevation, density) { with(density) { shadowElevation.toPx() } }
    val resolvedBorder = remember(borderBrush, elevated) {
        borderBrush ?: Glassmorphism.specularBorder(
            topStartAlpha = if (elevated) 0.56f else 0.44f,
            bottomEndAlpha = 0.14f
        )
    }
    val glassFill = remember(tint, elevated, amoled) {
        Glassmorphism.opticalGlassBrush(tint = tint, elevated = elevated, amoledBlack = amoled)
    }
    val innerSheen = remember { Glassmorphism.topInnerSheen() }

    this
        .graphicsLayer {
            this.shadowElevation = elevationPx
            this.shape = shape
            this.clip = true
            ambientShadowColor = Color.Black
            spotShadowColor = if (tint.alpha > 0f) tint.copy(alpha = 0.55f) else Color.Black
        }
        .background(glassFill, shape)
        .drawWithContent {
            drawContent()
            drawRect(brush = innerSheen)
            // Razor-thin top edge inner luminance catchlight inside capsule
            val radius = (size.height * 0.5f).coerceAtMost(size.width * 0.5f)
            drawRoundRect(
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.22f), Color.Transparent)
                ),
                topLeft = Offset(1.dp.toPx(), 1.dp.toPx()),
                size = Size(
                    (size.width - 2.dp.toPx()).coerceAtLeast(0f),
                    (size.height * 0.45f).coerceAtLeast(0f)
                ),
                cornerRadius = CornerRadius(radius, radius),
                style = Stroke(width = 0.75.dp.toPx())
            )
        }
        .border(borderWidth, resolvedBorder, shape)
}

@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    tint: Color = Color.Transparent,
    elevated: Boolean = false,
    shadowElevation: Dp = 14.dp,
    borderBrush: Brush? = null,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier.liquidGlassChrome(
            shape = shape,
            tint = tint,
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
