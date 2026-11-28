package com.opentunes.app.ui.theme

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp

val LocalReducedMotion = staticCompositionLocalOf { false }

@Composable
fun rememberPrefersReducedMotion(): Boolean {
    val context = LocalContext.current

    fun readScale(): Boolean {
        return try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        } catch (_: Exception) {
            false
        }
    }

    var prefersReduced by remember(context) { mutableStateOf(readScale()) }

    DisposableEffect(context) {
        val uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                prefersReduced = readScale()
            }
        }
        try {
            context.contentResolver.registerContentObserver(uri, false, observer)
        } catch (_: Exception) {}
        onDispose {
            try {
                context.contentResolver.unregisterContentObserver(observer)
            } catch (_: Exception) {}
        }
    }

    return prefersReduced
}

object OpenTunesMotion {
    val SnappyTapSpring = spring<Float>(
        dampingRatio = 0.72f,
        stiffness = 520f
    )

    val PillMorphDpSpring = spring<Dp>(
        dampingRatio = 0.76f,
        stiffness = 380f
    )

    val DragLiftSpring = spring<Float>(
        dampingRatio = 0.75f,
        stiffness = 420f
    )

    val AmbientColorSpring = spring<Color>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 65f
    )

    fun <T> specOrSnap(reducedMotion: Boolean, normal: AnimationSpec<T>): AnimationSpec<T> {
        return if (reducedMotion) snap() else normal
    }
}

fun Modifier.bouncyPress(
    interactionSource: InteractionSource,
    enabled: Boolean = true,
    pressedScale: Float = 0.96f
): Modifier = composed {
    val reducedMotion = LocalReducedMotion.current
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (enabled && isPressed && !reducedMotion) pressedScale else 1f,
        animationSpec = OpenTunesMotion.specOrSnap(reducedMotion, OpenTunesMotion.SnappyTapSpring),
        label = "BouncyPressScale"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
