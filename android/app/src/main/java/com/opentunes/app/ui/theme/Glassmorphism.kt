package com.opentunes.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Multi-layer Liquid Glass material helpers.
 * Combines tinted translucent obsidian surfaces, directional specular rim borders,
 * top-edge inner refractive sheen, and soft ambient elevation.
 */
object Glassmorphism {
    fun specularBorder(
        topStartAlpha: Float = 0.38f,
        bottomEndAlpha: Float = 0.08f,
        tint: Color = Color.White
    ): Brush {
        return Brush.linearGradient(
            colors = listOf(
                tint.copy(alpha = topStartAlpha),
                Color.White.copy(alpha = (topStartAlpha * 0.45f).coerceIn(0.05f, 0.3f)),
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
                Color.White.copy(alpha = 0.28f),
                glowColor.copy(alpha = (alpha * 0.45f).coerceAtLeast(0.10f))
            ),
            start = Offset(0f, 0f),
            end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
        )
    }

    fun liquidBackground(
        topAlpha: Float = 0.16f,
        bottomAlpha: Float = 0.08f,
        tint: Color = Color.White
    ): Brush {
        return Brush.verticalGradient(
            listOf(
                tint.copy(alpha = topAlpha),
                tint.copy(alpha = bottomAlpha)
            )
        )
    }

    fun liquidSurfaceBrush(
        tint: Color = Color.Transparent,
        elevated: Boolean = false,
        amoledBlack: Boolean = false
    ): Brush {
        val base = when {
            amoledBlack && elevated -> GlassSurfaceOpaqueFallback
            elevated -> GlassSurfaceElevated
            else -> GlassSurfaceBase
        }
        val topTint = if (tint.alpha > 0f) {
            tint.copy(alpha = if (elevated) 0.14f else 0.10f).compositeOver(base)
        } else {
            base
        }
        val bottomTint = if (tint.alpha > 0f) {
            tint.copy(alpha = 0.04f).compositeOver(base)
        } else {
            base.copy(alpha = (base.alpha + 0.06f).coerceAtMost(0.96f))
        }
        return Brush.verticalGradient(listOf(topTint, bottomTint))
    }

    fun topInnerSheen(): Brush {
        return Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = 0.10f),
                0.35f to Color.White.copy(alpha = 0.025f),
                1.0f to Color.Transparent
            )
        )
    }
}

fun Modifier.liquidGlassChrome(
    shape: Shape,
    tint: Color = Color.Transparent,
    elevated: Boolean = false,
    borderWidth: Dp = 0.9.dp,
    shadowElevation: Dp = 12.dp,
    borderBrush: Brush? = null
): Modifier = composed {
    val amoled = LocalAmoledBlack.current
    val density = LocalDensity.current
    val elevationPx = with(density) { shadowElevation.toPx() }
    val resolvedBorder = borderBrush ?: Glassmorphism.specularBorder(
        topStartAlpha = if (elevated) 0.42f else 0.34f,
        bottomEndAlpha = 0.09f
    )
    this
        .graphicsLayer {
            this.shadowElevation = elevationPx
            this.shape = shape
            this.clip = true
            ambientShadowColor = Color.Black
            spotShadowColor = if (tint.alpha > 0f) tint.copy(alpha = 0.5f) else Color.Black
        }
        .background(Glassmorphism.liquidSurfaceBrush(tint = tint, elevated = elevated, amoledBlack = amoled), shape)
        .drawWithContent {
            drawContent()
            drawRect(brush = Glassmorphism.topInnerSheen())
        }
        .border(borderWidth, resolvedBorder, shape)
}

@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    tint: Color = Color.Transparent,
    elevated: Boolean = false,
    shadowElevation: Dp = 12.dp,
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
