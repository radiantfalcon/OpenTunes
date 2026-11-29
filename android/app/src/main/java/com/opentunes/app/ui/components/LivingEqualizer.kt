package com.opentunes.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.opentunes.app.ui.theme.AccentBlue
import com.opentunes.app.ui.theme.LocalReducedMotion

@Composable
fun LivingEqualizer(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    color: Color = AccentBlue,
    barWidth: Dp = 3.dp,
    maxHeight: Dp = 16.dp
) {
    val reducedMotion = LocalReducedMotion.current
    val shouldAnimate = isPlaying && !reducedMotion

    val h1: Float
    val h2: Float
    val h3: Float

    if (shouldAnimate) {
        val transition = rememberInfiniteTransition(label = "LivingEq")
        val a1 by transition.animateFloat(
            initialValue = 0.30f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(420, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "EqBar1"
        )
        val a2 by transition.animateFloat(
            initialValue = 0.95f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(
                animation = tween(540, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "EqBar2"
        )
        val a3 by transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 0.92f,
            animationSpec = infiniteRepeatable(
                animation = tween(360, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "EqBar3"
        )
        h1 = a1
        h2 = a2
        h3 = a3
    } else if (isPlaying) {
        h1 = 0.65f
        h2 = 1.0f
        h3 = 0.50f
    } else {
        h1 = 0.35f
        h2 = 0.45f
        h3 = 0.35f
    }

    val barShape = RoundedCornerShape(50)
    Row(
        modifier = modifier.height(maxHeight),
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        EqBar(barWidth, maxHeight, barShape, color, h1)
        EqBar(barWidth, maxHeight, barShape, color, h2)
        EqBar(barWidth, maxHeight, barShape, color, h3)
    }
}

@Composable
private fun EqBar(
    width: Dp,
    height: Dp,
    shape: RoundedCornerShape,
    color: Color,
    fraction: Float
) {
    // GPU-only vertical scale transform pinned to bottom edge -> zero layout invalidations per frame
    Box(
        modifier = Modifier
            .width(width)
            .height(height)
            .graphicsLayer {
                transformOrigin = TransformOrigin(0.5f, 1f)
                scaleY = fraction.coerceIn(0.25f, 1f)
            }
            .clip(shape)
            .background(color)
    )
}
