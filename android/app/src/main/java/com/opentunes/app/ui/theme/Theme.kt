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

val LocalOpenTunesAccent = compositionLocalOf { AccentBlue }

private val OpenTunesDarkColorScheme = darkColorScheme(
    primary = AccentBlue,
    onPrimary = AccentBlueOnPill,
    primaryContainer = AccentBlueContainer,
    onPrimaryContainer = AccentBlue,
    secondary = AccentBlue,
    secondaryContainer = ActiveIndicator,
    onSecondaryContainer = TextPrimary,
    background = PureBlack,
    onBackground = TextPrimary,
    surface = PureBlack,
    onSurface = TextPrimary,
    surfaceVariant = DarkCard,
    onSurfaceVariant = TextSecondary,
    outline = DarkCardBorder,
    error = CrimsonAlert
)

@Composable
fun OpenTunesTheme(
    ambientAccent: Color? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val isDynamicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val baseScheme = remember(context) {
        if (isDynamicSupported) {
            dynamicDarkColorScheme(context).copy(
                background = PureBlack,
                surface = PureBlack,
                surfaceVariant = DarkCard,
                onBackground = TextPrimary,
                onSurface = TextPrimary,
                onSurfaceVariant = TextSecondary
            )
        } else {
            OpenTunesDarkColorScheme
        }
    }

    val resolvedAccent = ambientAccent ?: if (isDynamicSupported) {
        baseScheme.primary
    } else {
        AccentBlue
    }
    val reducedMotion = rememberPrefersReducedMotion()

    CompositionLocalProvider(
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
