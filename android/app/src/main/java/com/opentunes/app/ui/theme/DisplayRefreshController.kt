package com.opentunes.app.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import kotlin.math.max

data class DisplayModeCandidate(
    val modeId: Int,
    val physicalWidth: Int,
    val physicalHeight: Int,
    val refreshRateHz: Float
)

object RefreshRateMath {
    private const val MIN_REFRESH_TOLERANCE_HZ = 0.5f

    /**
     * Picks the highest refresh rate mode matching the display's native pixel dimensions.
     * Returns null when the display is already running at or above the maximum matching rate.
     */
    fun selectOptimalMode(
        currentMode: DisplayModeCandidate,
        supportedModes: List<DisplayModeCandidate>
    ): DisplayModeCandidate? {
        val matchingResolution = supportedModes.filter {
            it.physicalWidth == currentMode.physicalWidth &&
                it.physicalHeight == currentMode.physicalHeight
        }
        val best = matchingResolution.maxByOrNull { it.refreshRateHz } ?: return null
        return if (best.refreshRateHz > currentMode.refreshRateHz + MIN_REFRESH_TOLERANCE_HZ) {
            best
        } else {
            null
        }
    }

    /**
     * Converts VSync elapsed nanoseconds to seconds with safe bounds preventing
     * GC or cold-start stalls from causing animation teleports at 60/90/120/144Hz+.
     */
    fun clampFrameDeltaSeconds(
        elapsedNanos: Long,
        activeRefreshHz: Float
    ): Float {
        if (elapsedNanos <= 0L) {
            val nominalHz = activeRefreshHz.coerceIn(30f, 240f)
            return 1f / nominalHz
        }
        val rawSec = elapsedNanos.toFloat() / 1_000_000_000f
        val safeMax = max(1f / 24f, 3f / activeRefreshHz.coerceAtLeast(30f))
        return rawSec.coerceIn(0.001f, safeMax.coerceAtMost(0.042f))
    }

    /**
     * Computes high-precision interpolated playback milliseconds between audio engine polls,
     * allowing 60/90/120/144Hz word-synced lyrics and smooth scrubbers without IPC polling overhead.
     */
    fun interpolatePlaybackPositionMs(
        anchorPositionMs: Long,
        anchorElapsedNanos: Long,
        nowElapsedNanos: Long,
        isPlaying: Boolean,
        playbackSpeed: Float = 1.0f,
        durationMs: Long = Long.MAX_VALUE
    ): Long {
        val safeAnchor = anchorPositionMs.coerceAtLeast(0L)
        val clampedDuration = if (durationMs > 0L) durationMs else Long.MAX_VALUE
        if (!isPlaying || nowElapsedNanos <= anchorElapsedNanos) {
            return safeAnchor.coerceAtMost(clampedDuration)
        }
        val elapsedMs = ((nowElapsedNanos - anchorElapsedNanos).toDouble() / 1_000_000.0) * playbackSpeed.coerceIn(0.25f, 3.0f)
        val estimated = safeAnchor + elapsedMs.toLong()
        return estimated.coerceIn(safeAnchor, clampedDuration)
    }
}

val LocalDisplayRefreshHz = staticCompositionLocalOf { 60f }

object DisplayRefreshController {

    fun applyOptimalRefreshRate(activity: Activity): Float {
        val display = resolveDisplay(activity) ?: return 60f
        val activeMode = display.mode ?: return display.refreshRate.coerceAtLeast(60f)
        val currentCandidate = activeMode.toCandidate()
        val candidates = display.supportedModes.map { it.toCandidate() }
        val optimal = RefreshRateMath.selectOptimalMode(currentCandidate, candidates)

        if (optimal != null && optimal.modeId != activeMode.modeId) {
            try {
                val params = activity.window.attributes
                if (params.preferredDisplayModeId != optimal.modeId) {
                    params.preferredDisplayModeId = optimal.modeId
                    activity.window.attributes = params
                }
                return optimal.refreshRateHz
            } catch (_: Exception) {
                // Fall back safely if OEM locks display mode switching
            }
        }
        return (optimal?.refreshRateHz ?: activeMode.refreshRate).coerceAtLeast(60f)
    }

    fun detectActiveRefreshHz(context: Context): Float {
        val display = context.findActivity()?.let { resolveDisplay(it) }
            ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    context.display
                } catch (_: Exception) {
                    null
                }
            } else {
                @Suppress("DEPRECATION")
                (context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)
                    ?.getDisplay(Display.DEFAULT_DISPLAY)
            }
        val mode = display?.mode
        return (mode?.refreshRate ?: display?.refreshRate ?: 60f).coerceAtLeast(60f)
    }

    private fun resolveDisplay(activity: Activity): Display? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity.display
        } else {
            @Suppress("DEPRECATION")
            activity.windowManager.defaultDisplay
        }
    }

    private fun Display.Mode.toCandidate(): DisplayModeCandidate = DisplayModeCandidate(
        modeId = modeId,
        physicalWidth = physicalWidth,
        physicalHeight = physicalHeight,
        refreshRateHz = refreshRate
    )
}

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun rememberActiveRefreshRateHz(): Float {
    val context = LocalContext.current
    var activeHz by remember(context) {
        mutableFloatStateOf(
            context.findActivity()?.let { DisplayRefreshController.applyOptimalRefreshRate(it) }
                ?: DisplayRefreshController.detectActiveRefreshHz(context)
        )
    }

    DisposableEffect(context) {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = refresh()
            override fun onDisplayRemoved(displayId: Int) = refresh()
            override fun onDisplayChanged(displayId: Int) = refresh()

            private fun refresh() {
                val act = context.findActivity()
                activeHz = if (act != null) {
                    DisplayRefreshController.applyOptimalRefreshRate(act)
                } else {
                    DisplayRefreshController.detectActiveRefreshHz(context)
                }
            }
        }
        try {
            dm?.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        } catch (_: Exception) {}

        onDispose {
            try {
                dm?.unregisterDisplayListener(listener)
            } catch (_: Exception) {}
        }
    }

    return activeHz
}
