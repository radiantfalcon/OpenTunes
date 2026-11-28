package com.opentunes.app.ui.theme

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

val LocalAmoledBlack = compositionLocalOf { true }
val LocalOpenTunesAccent = compositionLocalOf { AccentBlue }

private val OpenTunesDarkColorScheme = darkColorScheme(
    primary = AccentBlue,
    onPrimary = AccentBlueOnPill,
    primaryContainer = AccentBlueContainer,
    onPrimaryContainer = AccentBlue,
    secondary = AccentBlue,
    secondaryContainer = ActiveIndicator,
    onSecondaryContainer = TextPrimary,
    background = MidnightCanvas,
    onBackground = TextPrimary,
    surface = MidnightCanvas,
    onSurface = TextPrimary,
    surfaceVariant = DarkCard,
    onSurfaceVariant = TextSecondary,
    outline = DarkCardBorder,
    error = CrimsonAlert
)

@Composable
fun OpenTunesTheme(
    dynamicColor: Boolean = true,
    amoledBlack: Boolean = true,
    ambientAccent: Color? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val baseScheme = remember(context, dynamicColor, amoledBlack) {
        when {
            dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                val dynamic = dynamicDarkColorScheme(context)
                if (amoledBlack) {
                    dynamic.copy(
                        background = PureBlack,
                        surface = PureBlack,
                        surfaceVariant = DarkCard,
                        onBackground = TextPrimary,
                        onSurface = TextPrimary,
                        onSurfaceVariant = TextSecondary
                    )
                } else {
                    dynamic.copy(
                        background = MidnightCanvas,
                        surface = MidnightCanvas,
                        onBackground = TextPrimary,
                        onSurface = TextPrimary,
                        onSurfaceVariant = TextSecondary
                    )
                }
            }
            amoledBlack -> OpenTunesDarkColorScheme.copy(background = PureBlack, surface = PureBlack)
            else -> OpenTunesDarkColorScheme
        }
    }

    val resolvedAccent = ambientAccent ?: if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        baseScheme.primary
    } else {
        AccentBlue
    }
    val reducedMotion = rememberPrefersReducedMotion()

    CompositionLocalProvider(
        LocalAmoledBlack provides amoledBlack,
        LocalOpenTunesAccent provides resolvedAccent,
        LocalReducedMotion provides reducedMotion
    ) {
        MaterialTheme(
            colorScheme = baseScheme,
            typography = Typography,
            content = content
        )
    }
}
