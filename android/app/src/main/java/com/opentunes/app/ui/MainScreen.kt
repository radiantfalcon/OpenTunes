package com.opentunes.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.opentunes.app.core.config.AppConfig
import com.opentunes.app.core.library.LibraryRepository
import com.opentunes.app.core.library.RecentlyPlayedManager
import com.opentunes.app.service.MusicPlayerManager
import com.opentunes.app.ui.components.LiquidFeedbackPill
import com.opentunes.app.ui.download.DownloadScreen
import com.opentunes.app.ui.library.LibraryScreen
import com.opentunes.app.ui.navigation.AppTab
import com.opentunes.app.ui.navigation.BottomNavBar
import com.opentunes.app.ui.player.FullScreenPlayer
import com.opentunes.app.ui.player.MiniPlayerBar
import com.opentunes.app.ui.settings.SettingsScreen
import com.opentunes.app.ui.splash.SplashScreen
import com.opentunes.app.ui.theme.AmbientBackdrop
import com.opentunes.app.ui.theme.LocalOpenTunesAccent
import com.opentunes.app.ui.theme.LocalReducedMotion
import com.opentunes.app.ui.theme.OpenTunesTheme
import com.opentunes.app.ui.theme.rememberAmbientPaletteState

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MainScreen() {
    val options by AppConfig.options.collectAsState()
    var showSplash by remember { mutableStateOf(true) }
    var currentTab by remember { mutableStateOf(AppTab.DOWNLOAD) }
    var requestedLibraryPlaylist by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current

    val currentTrack by MusicPlayerManager.currentTrack.collectAsState()
    val recentTracks by RecentlyPlayedManager.recentTracks.collectAsState()
    val libraryTracks by LibraryRepository.tracks.collectAsState()
    val isFullScreenPlayerVisible by MusicPlayerManager.isFullScreenPlayerVisible.collectAsState()

    val ambientSourceCover = currentTrack?.coverUrl
        ?: recentTracks.firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl
        ?: libraryTracks.firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ -> }

    LaunchedEffect(Unit) {
        val permissions = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                permissions.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                permissions.add(Manifest.permission.READ_MEDIA_AUDIO)
            }
        } else {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                permissions.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }
        if (permissions.isNotEmpty()) {
            permissionLauncher.launch(permissions.toTypedArray())
        }
    }

    OpenTunesTheme(
        dynamicColor = options.dynamicColors,
        amoledBlack = options.amoledBlack
    ) {
        if (showSplash) {
            SplashScreen(onSplashFinished = { showSplash = false })
        } else {
            val fallbackAccent = MaterialTheme.colorScheme.primary
            val ambientPaletteState = rememberAmbientPaletteState(
                coverUrl = ambientSourceCover,
                fallbackAccent = fallbackAccent
            )
            val reducedMotion = LocalReducedMotion.current
            val fontScale = LocalDensity.current.fontScale
            val navInsetBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val extraFontRoom = if (fontScale > 1.25f) 24.dp else 0.dp
            val bottomClearance = navInsetBottom + (if (currentTrack != null) 172.dp else 100.dp) + extraFontRoom
            val playerOpen = isFullScreenPlayerVisible && currentTrack != null

            CompositionLocalProvider(
                LocalOpenTunesAccent provides ambientPaletteState.targetAccent
            ) {
                AmbientBackdrop(
                    paletteState = ambientPaletteState,
                    amoledBlack = options.amoledBlack,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .semantics {
                                if (playerOpen) {
                                    invisibleToUser()
                                }
                            }
                            .focusProperties {
                                canFocus = !playerOpen
                            }
                    ) {
                        AnimatedContent(
                            targetState = currentTab,
                            transitionSpec = {
                                if (reducedMotion) {
                                    fadeIn(snap()) togetherWith fadeOut(snap())
                                } else {
                                    val forward = targetState.ordinal > initialState.ordinal
                                    val slideSpec = spring<IntOffset>(dampingRatio = 0.86f, stiffness = 360f)
                                    if (forward) {
                                        (slideInHorizontally(slideSpec) { width -> width / 5 } + fadeIn()) togetherWith
                                            (slideOutHorizontally(slideSpec) { width -> -width / 5 } + fadeOut())
                                    } else {
                                        (slideInHorizontally(slideSpec) { width -> -width / 5 } + fadeIn()) togetherWith
                                            (slideOutHorizontally(slideSpec) { width -> width / 5 } + fadeOut())
                                    }
                                }
                            },
                            label = "TabAnimatedContent",
                            modifier = Modifier.fillMaxSize()
                        ) { tab ->
                            when (tab) {
                                AppTab.DOWNLOAD -> DownloadScreen(
                                    bottomOverlayPadding = bottomClearance,
                                    onOpenPlaylist = { playlistName ->
                                        requestedLibraryPlaylist = playlistName
                                        currentTab = AppTab.LIBRARY
                                    }
                                )
                                AppTab.LIBRARY -> LibraryScreen(
                                    bottomOverlayPadding = bottomClearance,
                                    requestedPlaylistName = requestedLibraryPlaylist,
                                    onPlaylistRequestConsumed = { requestedLibraryPlaylist = null }
                                )
                                AppTab.SETTINGS -> SettingsScreen(bottomOverlayPadding = bottomClearance)
                            }
                        }

                        // Floating Liquid Glass Dock (Feedback Pill + Pill Mini-Player + Pill Bottom Navigator)
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .displayCutoutPadding()
                                .padding(bottom = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LiquidFeedbackPill()

                            AnimatedVisibility(
                                visible = currentTrack != null,
                                enter = if (reducedMotion) {
                                    fadeIn(snap())
                                } else {
                                    slideInVertically(
                                        animationSpec = spring(dampingRatio = 0.80f, stiffness = 340f),
                                        initialOffsetY = { it / 2 }
                                    ) + fadeIn()
                                },
                                exit = if (reducedMotion) {
                                    fadeOut(snap())
                                } else {
                                    slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut()
                                }
                            ) {
                                MiniPlayerBar(ambientPaletteState = ambientPaletteState)
                            }

                            BottomNavBar(
                                currentTab = currentTab,
                                onTabSelected = { currentTab = it },
                                accentState = ambientPaletteState.accentState
                            )
                        }
                    }

                    // Full-Screen Player Morph Overlay
                    AnimatedVisibility(
                        visible = playerOpen,
                        enter = if (reducedMotion) {
                            fadeIn(snap())
                        } else {
                            slideInVertically(
                                animationSpec = spring(dampingRatio = 0.86f, stiffness = 320f),
                                initialOffsetY = { it }
                            ) + fadeIn()
                        },
                        exit = if (reducedMotion) {
                            fadeOut(snap())
                        } else {
                            slideOutVertically(
                                animationSpec = spring(dampingRatio = 0.90f, stiffness = 360f),
                                targetOffsetY = { it }
                            ) + fadeOut()
                        }
                    ) {
                        FullScreenPlayer(
                            ambientPaletteState = ambientPaletteState,
                            onCollapse = { MusicPlayerManager.setFullScreenPlayerVisible(false) }
                        )
                    }
                }
            }
        }
    }
}
