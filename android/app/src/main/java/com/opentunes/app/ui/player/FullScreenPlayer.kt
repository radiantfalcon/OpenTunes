package com.opentunes.app.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.opentunes.app.core.lyrics.LrcParser
import com.opentunes.app.core.lyrics.LyricsFetcher
import com.opentunes.app.core.lyrics.ParsedLyrics
import com.opentunes.app.core.models.TrackMetadata
import com.opentunes.app.service.MusicPlayerManager
import com.opentunes.app.service.RepeatMode
import com.opentunes.app.ui.components.LivingEqualizer
import com.opentunes.app.ui.components.TrackActionSheet
import com.opentunes.app.ui.theme.AmbientBackdrop
import com.opentunes.app.ui.theme.AmbientPaletteState
import com.opentunes.app.ui.theme.DarkCardElevated
import com.opentunes.app.ui.theme.DarkPanelSurface
import com.opentunes.app.ui.theme.Glassmorphism
import com.opentunes.app.ui.theme.HairlineDivider
import com.opentunes.app.ui.theme.LocalAmoledBlack
import com.opentunes.app.ui.theme.LocalOpenTunesAccent
import com.opentunes.app.ui.theme.LocalReducedMotion
import com.opentunes.app.ui.theme.OpenTunesMotion
import com.opentunes.app.ui.theme.PanelBorderSubtle
import com.opentunes.app.ui.theme.RefreshRateMath
import com.opentunes.app.ui.theme.TabularSubtleStyle
import com.opentunes.app.ui.theme.TabularTelemetryStyle
import com.opentunes.app.ui.theme.TextPrimary
import com.opentunes.app.ui.theme.TextSecondary
import com.opentunes.app.ui.theme.bouncyPress
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

private enum class PlayerDrawerTab { UP_NEXT, LYRICS }

@OptIn(ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
@Composable
fun FullScreenPlayer(
    ambientPaletteState: AmbientPaletteState,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier
) {
    val track by MusicPlayerManager.currentTrack.collectAsState()
    val isPlaying by MusicPlayerManager.isPlaying.collectAsState()
    val isShuffle by MusicPlayerManager.isShuffle.collectAsState()
    val repeatMode by MusicPlayerManager.repeatMode.collectAsState()
    val queue by MusicPlayerManager.queue.collectAsState()
    val currentQueueIndex by MusicPlayerManager.currentQueueIndex.collectAsState()
    val activePlaylistKey by MusicPlayerManager.activePlaylistKey.collectAsState()

    val amoled = LocalAmoledBlack.current
    val accent = LocalOpenTunesAccent.current
    val reducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current
    val fontScale = density.fontScale
    val scope = rememberCoroutineScope()

    var activeDrawerTab by remember { mutableStateOf(PlayerDrawerTab.UP_NEXT) }
    val drawerFraction = remember { Animatable(0f) }
    var menuTargetTrack by remember { mutableStateOf<TrackMetadata?>(null) }

    var parsedLyrics by remember { mutableStateOf(ParsedLyrics(emptyList(), false, emptyList())) }
    var isLoadingLyrics by remember { mutableStateOf(false) }

    val isDrawerOpen by remember { derivedStateOf { drawerFraction.value > 0.35f } }
    val isDrawerVisible by remember { derivedStateOf { drawerFraction.value > 0.01f || drawerFraction.isRunning } }

    fun animateDrawerTo(target: Float, tab: PlayerDrawerTab? = null) {
        if (tab != null) activeDrawerTab = tab
        scope.launch {
            if (reducedMotion) {
                drawerFraction.snapTo(target)
            } else {
                drawerFraction.animateTo(
                    targetValue = target,
                    animationSpec = spring(dampingRatio = 0.86f, stiffness = 360f)
                )
            }
        }
    }

    BackHandler {
        if (drawerFraction.value > 0.1f) {
            animateDrawerTo(0f)
        } else {
            onCollapse()
        }
    }

    LaunchedEffect(track == null) {
        if (track == null) onCollapse()
    }

    val currentTrack = track ?: return

    LaunchedEffect(currentTrack.sourceUrl, currentTrack.title, currentTrack.artistStr) {
        isLoadingLyrics = true
        parsedLyrics = try {
            LyricsFetcher.resolveLyricsForTrack(currentTrack)
        } finally {
            isLoadingLyrics = false
        }
    }

    AmbientBackdrop(
        paletteState = ambientPaletteState,
        amoledBlack = amoled,
        intensity = 1.15f,
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures { /* absorb stray taps so underlying UI cannot receive them */ }
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val veilAlpha = (drawerFraction.value * 0.28f).coerceIn(0f, 0.28f)
                    if (veilAlpha > 0.005f) {
                        drawRect(Color.Black.copy(alpha = veilAlpha))
                    }
                }
                .statusBarsPadding()
                .navigationBarsPadding()
                .displayCutoutPadding()
        ) {
            // Top Chrome Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val collapseInteraction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .bouncyPress(collapseInteraction, pressedScale = 0.88f)
                        .clickable(
                            interactionSource = collapseInteraction,
                            indication = null,
                            role = Role.Button,
                            onClickLabel = "Minimize player",
                            onClick = {
                                if (isDrawerOpen) animateDrawerTo(0f) else onCollapse()
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = if (isDrawerOpen) "Close drawer" else "Minimize player",
                        tint = TextPrimary,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = if (activePlaylistKey != null) "Playing from playlist" else "Now playing",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextSecondary
                    )
                    Text(
                        text = activePlaylistKey ?: currentTrack.album,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                val menuInteraction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .bouncyPress(menuInteraction, pressedScale = 0.88f)
                        .clickable(
                            interactionSource = menuInteraction,
                            indication = null,
                            role = Role.Button,
                            onClickLabel = "Track options",
                            onClick = { menuTargetTrack = currentTrack }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Track options",
                        tint = TextPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            // Stage + GPU-translated YT-Music Bottom Drawer Container
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
            ) {
                val maxH = maxHeight
                val maxW = maxWidth
                val collapsedHandleHeight = 68.dp
                val collapsedHandlePx = with(density) { collapsedHandleHeight.toPx() }
                val totalHeightPx = with(density) { maxH.toPx() }
                val travelPx = (totalHeightPx - collapsedHandlePx).coerceAtLeast(1f)

                val stageAreaHeight = (maxH - collapsedHandleHeight).coerceAtLeast(280.dp)
                val heroDim = min(maxW - 44.dp, 340.dp)
                    .coerceAtMost((stageAreaHeight * 0.48f).coerceAtLeast(156.dp))

                // 1. Main Hero Player Stage (scroll/swipe down closes player, swipe up pulls drawer)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(stageAreaHeight)
                        .padding(horizontal = 22.dp)
                        .then(if (isDrawerOpen) Modifier.clearAndSetSemantics {} else Modifier)
                        .focusProperties {
                            canFocus = !isDrawerOpen
                        }
                        .graphicsLayer {
                            val progress = drawerFraction.value
                            alpha = (1f - progress * 1.1f).coerceIn(0f, 1f)
                            translationY = -progress * 36.dp.toPx()
                        }
                        .pointerInput(travelPx, reducedMotion) {
                            var startFraction = 0f
                            var totalDeltaY = 0f
                            detectVerticalDragGestures(
                                onDragStart = {
                                    startFraction = drawerFraction.value
                                    totalDeltaY = 0f
                                },
                                onVerticalDrag = { _, dragAmount ->
                                    totalDeltaY += dragAmount
                                    if (totalDeltaY < 0f || startFraction > 0.02f) {
                                        val next = (startFraction - (totalDeltaY / travelPx)).coerceIn(0f, 1f)
                                        scope.launch { drawerFraction.snapTo(next) }
                                    }
                                },
                                onDragEnd = {
                                    if (startFraction < 0.05f && totalDeltaY > 125f) {
                                        onCollapse()
                                    } else {
                                        val target = if (drawerFraction.value > 0.20f || totalDeltaY < -85f) 1f else 0f
                                        animateDrawerTo(target)
                                    }
                                },
                                onDragCancel = {
                                    animateDrawerTo(if (drawerFraction.value > 0.5f) 1f else 0f)
                                }
                            )
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Spacer(modifier = Modifier.height(4.dp))

                    // Interactive Hero Cover Artwork (double-tap +/-10s + smooth horizontal skip swipe)
                    InteractiveHeroCoverStage(
                        track = currentTrack,
                        accent = accent,
                        reducedMotion = reducedMotion,
                        modifier = Modifier.size(heroDim)
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.Start
                    ) {
                        Text(
                            text = currentTrack.title,
                            color = TextPrimary,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = if (fontScale >= 1.5f) 2 else 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = currentTrack.artistStr,
                            color = TextSecondary,
                            fontSize = 15.sp,
                            maxLines = if (fontScale >= 1.5f) 2 else 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        maxItemsInEachRow = if (fontScale >= 1.6f) 2 else 3
                    ) {
                        PlayerActionChip(
                            icon = Icons.Rounded.Shuffle,
                            label = "Shuffle",
                            active = isShuffle,
                            stateText = if (isShuffle) "On" else "Off",
                            accent = accent,
                            onClick = { MusicPlayerManager.toggleShuffle() },
                            modifier = Modifier.weight(1f)
                        )
                        PlayerActionChip(
                            icon = Icons.Rounded.Lyrics,
                            label = "Lyrics",
                            active = isDrawerOpen && activeDrawerTab == PlayerDrawerTab.LYRICS,
                            stateText = if (isDrawerOpen && activeDrawerTab == PlayerDrawerTab.LYRICS) "Open" else "Open lyrics",
                            accent = accent,
                            onClick = {
                                if (isDrawerOpen && activeDrawerTab == PlayerDrawerTab.LYRICS) {
                                    animateDrawerTo(0f)
                                } else {
                                    animateDrawerTo(1f, tab = PlayerDrawerTab.LYRICS)
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        val repeatLabel = when (repeatMode) {
                            RepeatMode.ONE -> "Repeat 1"
                            RepeatMode.ALL -> "Repeat"
                            RepeatMode.OFF -> "Repeat"
                        }
                        val repeatState = when (repeatMode) {
                            RepeatMode.ONE -> "One track"
                            RepeatMode.ALL -> "All tracks"
                            RepeatMode.OFF -> "Off"
                        }
                        PlayerActionChip(
                            icon = if (repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            label = repeatLabel,
                            active = repeatMode != RepeatMode.OFF,
                            stateText = repeatState,
                            accent = accent,
                            onClick = { MusicPlayerManager.toggleRepeat() },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    PlayerScrubberSection(accent = accent)

                    Spacer(modifier = Modifier.height(4.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val prevInteraction = remember { MutableInteractionSource() }
                        val playInteraction = remember { MutableInteractionSource() }
                        val nextInteraction = remember { MutableInteractionSource() }

                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .bouncyPress(prevInteraction, pressedScale = 0.88f)
                                .clickable(
                                    interactionSource = prevInteraction,
                                    indication = null,
                                    role = Role.Button,
                                    onClickLabel = "Previous song",
                                    onClick = { MusicPlayerManager.skipPrevious() }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipPrevious,
                                contentDescription = "Previous song",
                                tint = TextPrimary,
                                modifier = Modifier.size(34.dp)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(70.dp)
                                .clip(CircleShape)
                                .background(TextPrimary)
                                .bouncyPress(playInteraction, pressedScale = 0.90f)
                                .clickable(
                                    interactionSource = playInteraction,
                                    indication = null,
                                    role = Role.Button,
                                    onClickLabel = if (isPlaying) "Pause" else "Play",
                                    onClick = { MusicPlayerManager.togglePlayPause() }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            AnimatedContent(
                                targetState = isPlaying,
                                transitionSpec = {
                                    if (reducedMotion) fadeIn(snap()) togetherWith fadeOut(snap())
                                    else (scaleIn(OpenTunesMotion.SnappyTapSpring, 0.7f) + fadeIn()) togetherWith
                                        (scaleOut(targetScale = 0.7f) + fadeOut())
                                },
                                label = "FullPlayerPlayPause"
                            ) { playing ->
                                Icon(
                                    imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (playing) "Pause" else "Play",
                                    tint = Color(0xFF070A10),
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .bouncyPress(nextInteraction, pressedScale = 0.88f)
                                .clickable(
                                    interactionSource = nextInteraction,
                                    indication = null,
                                    role = Role.Button,
                                    onClickLabel = "Next song",
                                    onClick = { MusicPlayerManager.skipNext() }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipNext,
                                contentDescription = "Next song",
                                tint = TextPrimary,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                }

                // 2. Seamless Gradient-Blended Up Next & Word-Synced Lyrics Drawer (zero boxed highlight)
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxSize()
                        .graphicsLayer {
                            translationY = (1f - drawerFraction.value) * travelPx
                        }
                        .pointerInput(Unit) {
                            detectTapGestures { /* prevent stray drawer taps from leaking to player stage */ }
                        }
                ) {
                    // Draggable handle + Docked current track header (blended cleanly above backdrop)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(travelPx, reducedMotion) {
                                var startFraction = 0f
                                var dragY = 0f
                                detectVerticalDragGestures(
                                    onDragStart = {
                                        startFraction = drawerFraction.value
                                        dragY = 0f
                                    },
                                    onVerticalDrag = { _, delta ->
                                        dragY += delta
                                        val next = (startFraction - (dragY / travelPx)).coerceIn(0f, 1f)
                                        scope.launch { drawerFraction.snapTo(next) }
                                    },
                                    onDragEnd = {
                                        val shouldOpen = if (dragY < -55f) true
                                        else if (dragY > 55f) false
                                        else drawerFraction.value >= 0.45f
                                        animateDrawerTo(if (shouldOpen) 1f else 0f)
                                    },
                                    onDragCancel = {
                                        animateDrawerTo(if (drawerFraction.value >= 0.5f) 1f else 0f)
                                    }
                                )
                            }
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp, bottom = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(38.dp)
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.34f))
                            )
                        }

                        val showDockedHeader by remember { derivedStateOf { drawerFraction.value > 0.12f } }
                        if (showDockedHeader) {
                            Box(
                                modifier = Modifier.graphicsLayer {
                                    alpha = ((drawerFraction.value - 0.10f) / 0.25f).coerceIn(0f, 1f)
                                }
                            ) {
                                DockedDrawerTrackHeader(
                                    track = currentTrack,
                                    isPlaying = isPlaying,
                                    accent = accent,
                                    onTogglePlay = { MusicPlayerManager.togglePlayPause() },
                                    onCollapseDrawer = { animateDrawerTo(0f) }
                                )
                            }
                        }

                        // Collapsed & Expanded YT-Music Tab Strip (UP NEXT | LYRICS)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            DrawerTabButton(
                                label = "UP NEXT",
                                selected = activeDrawerTab == PlayerDrawerTab.UP_NEXT,
                                accent = accent,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    if (!isDrawerOpen) {
                                        animateDrawerTo(1f, tab = PlayerDrawerTab.UP_NEXT)
                                    } else if (activeDrawerTab == PlayerDrawerTab.UP_NEXT) {
                                        animateDrawerTo(0f)
                                    } else {
                                        activeDrawerTab = PlayerDrawerTab.UP_NEXT
                                    }
                                }
                            )
                            DrawerTabButton(
                                label = "LYRICS",
                                selected = activeDrawerTab == PlayerDrawerTab.LYRICS,
                                accent = accent,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    if (!isDrawerOpen) {
                                        animateDrawerTo(1f, tab = PlayerDrawerTab.LYRICS)
                                    } else if (activeDrawerTab == PlayerDrawerTab.LYRICS) {
                                        animateDrawerTo(0f)
                                    } else {
                                        activeDrawerTab = PlayerDrawerTab.LYRICS
                                    }
                                }
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(0.65.dp)
                                .background(HairlineDivider)
                        )
                    }

                    // Blended drawer viewport with subtle top-edge scroll fade mask
                    val drawerFadeMask = remember {
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Transparent,
                                0.055f to Color.Black,
                                1.0f to Color.Black
                            )
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .focusProperties { canFocus = isDrawerOpen }
                            .then(if (isDrawerOpen) Modifier else Modifier.clearAndSetSemantics {})
                            .graphicsLayer {
                                compositingStrategy = CompositingStrategy.Offscreen
                            }
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    brush = drawerFadeMask,
                                    blendMode = BlendMode.DstIn
                                )
                            }
                    ) {
                        if (activeDrawerTab == PlayerDrawerTab.UP_NEXT) {
                            DrawerUpNextQueue(
                                queue = queue,
                                currentQueueIndex = currentQueueIndex,
                                isPlaying = isPlaying,
                                accent = accent,
                                drawerOpenTrigger = isDrawerOpen
                            )
                        } else {
                            DrawerLyricsView(
                                parsedLyrics = parsedLyrics,
                                isLoading = isLoadingLyrics,
                                isDrawerVisible = isDrawerVisible,
                                accent = accent,
                                reducedMotion = reducedMotion
                            )
                        }
                    }
                }
            }
        }
    }

    menuTargetTrack?.let { target ->
        TrackActionSheet(
            track = target,
            playlistName = activePlaylistKey,
            onDismiss = { menuTargetTrack = null }
        )
    }
}

@Composable
private fun InteractiveHeroCoverStage(
    track: TrackMetadata,
    accent: Color,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val dragOffsetX = remember(track.sourceUrl, track.title) { Animatable(0f) }

    var seekIndicatorDelta by remember { mutableIntStateOf(0) }
    var seekIndicatorTrigger by remember { mutableIntStateOf(0) }
    var showSeekIndicator by remember { mutableStateOf(false) }

    LaunchedEffect(seekIndicatorTrigger) {
        if (seekIndicatorTrigger > 0) {
            showSeekIndicator = true
            delay(680)
            showSeekIndicator = false
        }
    }

    Box(
        modifier = modifier
            .pointerInput(track.sourceUrl, track.title) {
                detectTapGestures(
                    onDoubleTap = { tapOffset ->
                        val isForward = tapOffset.x >= size.width / 2f
                        val deltaSec = if (isForward) 10 else -10
                        MusicPlayerManager.seekBy(deltaSec * 1000L)
                        seekIndicatorDelta = deltaSec
                        seekIndicatorTrigger++
                    }
                )
            }
            .pointerInput(track.sourceUrl, track.title, reducedMotion) {
                val velocityTracker = VelocityTracker()
                var totalX = 0f
                val maxSlide = (size.width * 0.42f).coerceAtLeast(120f)
                detectHorizontalDragGestures(
                    onDragStart = {
                        totalX = 0f
                        velocityTracker.resetTracking()
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        totalX += dragAmount
                        if (!reducedMotion) {
                            scope.launch {
                                dragOffsetX.snapTo(totalX.coerceIn(-maxSlide, maxSlide))
                            }
                        }
                    },
                    onDragEnd = {
                        val vx = velocityTracker.calculateVelocity().x
                        val nextTrack = totalX < -95f || vx < -600f
                        val prevTrack = totalX > 95f || vx > 600f
                        scope.launch {
                            when {
                                nextTrack -> {
                                    if (!reducedMotion) {
                                        dragOffsetX.animateTo(-maxSlide * 1.15f, tween(110))
                                    }
                                    MusicPlayerManager.skipNext()
                                    dragOffsetX.snapTo(0f)
                                }
                                prevTrack -> {
                                    if (!reducedMotion) {
                                        dragOffsetX.animateTo(maxSlide * 1.15f, tween(110))
                                    }
                                    MusicPlayerManager.skipPrevious()
                                    dragOffsetX.snapTo(0f)
                                }
                                else -> {
                                    if (reducedMotion) dragOffsetX.snapTo(0f)
                                    else dragOffsetX.animateTo(0f, OpenTunesMotion.SnappyTapSpring)
                                }
                            }
                        }
                    },
                    onDragCancel = {
                        scope.launch {
                            if (reducedMotion) dragOffsetX.snapTo(0f)
                            else dragOffsetX.animateTo(0f, OpenTunesMotion.SnappyTapSpring)
                        }
                    }
                )
            }
    ) {
        val maxShift = 180f
        val context = LocalContext.current
        AnimatedContent(
            targetState = track,
            transitionSpec = {
                if (reducedMotion) fadeIn(snap()) togetherWith fadeOut(snap())
                else fadeIn(tween(220)) togetherWith fadeOut(tween(180))
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val shift = dragOffsetX.value
                    translationX = shift
                    alpha = (1f - (abs(shift) / (maxShift * 2.2f))).coerceIn(0.45f, 1f)
                }
                .shadow(26.dp, RoundedCornerShape(24.dp), spotColor = Color.Black)
                .clip(RoundedCornerShape(24.dp))
                .background(DarkCardElevated)
                .border(0.9.dp, Glassmorphism.specularBorder(0.42f, 0.14f), RoundedCornerShape(24.dp)),
            label = "HeroArtworkSwipe"
        ) { activeTrack ->
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (!activeTrack.coverUrl.isNullOrBlank()) {
                    val coverRequest = remember(activeTrack.coverUrl, context) {
                        ImageRequest.Builder(context).data(activeTrack.coverUrl).size(720).build()
                    }
                    AsyncImage(
                        model = coverRequest,
                        contentDescription = "${activeTrack.title} album art",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(64.dp)
                    )
                }
            }
        }

        // Snappy +/-10s double-tap indicator badge
        AnimatedVisibility(
            visible = showSeekIndicator,
            enter = if (reducedMotion) fadeIn(snap()) else fadeIn(tween(110)) + scaleIn(initialScale = 0.86f),
            exit = if (reducedMotion) fadeOut(snap()) else fadeOut(tween(180)),
            modifier = Modifier
                .align(if (seekIndicatorDelta >= 0) Alignment.CenterEnd else Alignment.CenterStart)
                .padding(horizontal = 24.dp)
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color(0xDA080C14))
                    .border(0.9.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = if (seekIndicatorDelta >= 0) Icons.Rounded.FastForward else Icons.Rounded.FastRewind,
                    contentDescription = null,
                    tint = TextPrimary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = if (seekIndicatorDelta >= 0) "+10s" else "-10s",
                    style = TabularTelemetryStyle.copy(fontSize = 13.sp, color = TextPrimary)
                )
            }
        }
    }
}

/**
 * Isolated leaf scrubber section collecting currentPosition/duration without recomposing cover art or drawer.
 */
@Composable
private fun PlayerScrubberSection(accent: Color) {
    val position by MusicPlayerManager.currentPosition.collectAsState()
    val duration by MusicPlayerManager.duration.collectAsState()

    val progress = if (duration > 0L) (position.toFloat() / duration.toFloat()).coerceIn(0f, 1f) else 0f
    var isDragging by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableFloatStateOf(0f) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Slider(
            value = if (isDragging) dragProgress else progress,
            onValueChange = {
                isDragging = true
                dragProgress = it
            },
            onValueChangeFinished = {
                isDragging = false
                if (duration > 0L) {
                    MusicPlayerManager.seekTo((dragProgress * duration).toLong())
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp),
            colors = SliderDefaults.colors(
                thumbColor = TextPrimary,
                activeTrackColor = accent,
                inactiveTrackColor = Color.White.copy(alpha = 0.36f)
            )
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val currentLabel = if (isDragging) (dragProgress * duration).toLong() else position
            Text(text = formatPlayerTime(currentLabel), style = TabularSubtleStyle)
            Text(text = formatPlayerTime(duration), style = TabularSubtleStyle)
        }
    }
}

@Composable
private fun DockedDrawerTrackHeader(
    track: TrackMetadata,
    isPlaying: Boolean,
    accent: Color,
    onTogglePlay: () -> Unit,
    onCollapseDrawer: () -> Unit
) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = "Collapse drawer", onClick = onCollapseDrawer)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(DarkCardElevated)
                .border(0.75.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (!track.coverUrl.isNullOrBlank()) {
                val dockedCoverRequest = remember(track.coverUrl, context) {
                    ImageRequest.Builder(context).data(track.coverUrl).size(144).build()
                }
                AsyncImage(
                    model = dockedCoverRequest,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = TextSecondary)
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.artistStr,
                color = TextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        val playInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .bouncyPress(playInteraction, pressedScale = 0.88f)
                .clickable(
                    interactionSource = playInteraction,
                    indication = null,
                    role = Role.Button,
                    onClickLabel = if (isPlaying) "Pause" else "Play",
                    onClick = onTogglePlay
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                tint = accent,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

@Composable
private fun DrawerTabButton(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Tab,
                onClickLabel = label,
                onClick = onClick
            )
            .semantics { this.selected = selected },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            color = if (selected) TextPrimary else TextSecondary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            letterSpacing = 0.6.sp
        )
        Box(
            modifier = Modifier
                .width(52.dp)
                .height(2.5.dp)
                .clip(CircleShape)
                .background(if (selected) accent else Color.Transparent)
        )
    }
}

@Composable
private fun DrawerUpNextQueue(
    queue: List<TrackMetadata>,
    currentQueueIndex: Int,
    isPlaying: Boolean,
    accent: Color,
    drawerOpenTrigger: Boolean
) {
    val listState = rememberLazyListState()
    val context = LocalContext.current

    val queueWithKeys = remember(queue) {
        val seenCounts = mutableMapOf<String, Int>()
        queue.map { item ->
            val base = item.sourceUrl
                ?: item.sourceId?.takeIf { it.isNotBlank() }
                ?: "${item.title}_${item.primaryArtist}"
            val occurrence = seenCounts[base] ?: 0
            seenCounts[base] = occurrence + 1
            "${base}_$occurrence" to item
        }
    }

    LaunchedEffect(drawerOpenTrigger, currentQueueIndex, queue.size) {
        if (drawerOpenTrigger && currentQueueIndex in queue.indices) {
            listState.scrollToItem((currentQueueIndex - 1).coerceAtLeast(0))
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp)
    ) {
        itemsIndexed(queueWithKeys, key = { _, (stableKey, _) -> stableKey }) { idx, (_, qTrack) ->
            val isCurrent = idx == currentQueueIndex
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .background(if (isCurrent) accent.copy(alpha = 0.14f) else Color.Transparent)
                    .clickable(role = Role.Button, onClickLabel = "Play ${qTrack.title}") {
                        MusicPlayerManager.playQueueIndex(idx)
                    }
                    .padding(horizontal = 16.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF1D2230)),
                    contentAlignment = Alignment.Center
                ) {
                    if (!qTrack.coverUrl.isNullOrBlank()) {
                        val qCoverRequest = remember(qTrack.coverUrl, context) {
                            ImageRequest.Builder(context).data(qTrack.coverUrl).size(144).build()
                        }
                        AsyncImage(
                            model = qCoverRequest,
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp))
                    }
                    if (isCurrent) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.72f)),
                            contentAlignment = Alignment.Center
                        ) {
                            LivingEqualizer(isPlaying = isPlaying, color = accent, maxHeight = 14.dp)
                        }
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = qTrack.title,
                        color = if (isCurrent) accent else TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = qTrack.primaryArtist,
                        color = TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DrawerLyricsView(
    parsedLyrics: ParsedLyrics,
    isLoading: Boolean,
    isDrawerVisible: Boolean,
    accent: Color,
    reducedMotion: Boolean
) {
    if (isLoading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = accent, modifier = Modifier.size(30.dp))
        }
        return
    }

    if (parsedLyrics.isSynced && parsedLyrics.lines.isNotEmpty()) {
        val clockAnchor by MusicPlayerManager.clockAnchor.collectAsState()
        val livePositionState = remember { mutableLongStateOf(clockAnchor.positionMs) }

        LaunchedEffect(clockAnchor, isDrawerVisible, reducedMotion) {
            livePositionState.longValue = clockAnchor.positionMs
            if (!isDrawerVisible || !clockAnchor.isPlaying || reducedMotion) return@LaunchedEffect
            while (isActive) {
                withFrameNanos { _ ->
                    livePositionState.longValue = RefreshRateMath.interpolatePlaybackPositionMs(
                        anchorPositionMs = clockAnchor.positionMs,
                        anchorElapsedNanos = clockAnchor.elapsedRealtimeNanos,
                        nowElapsedNanos = android.os.SystemClock.elapsedRealtimeNanos(),
                        isPlaying = clockAnchor.isPlaying,
                        playbackSpeed = clockAnchor.playbackSpeed,
                        durationMs = clockAnchor.durationMs
                    )
                }
            }
        }

        val activeIndex by remember(parsedLyrics.lines) {
            derivedStateOf {
                LrcParser.findActiveLineIndex(parsedLyrics.lines, livePositionState.longValue)
            }
        }
        val listState = rememberLazyListState()

        LaunchedEffect(activeIndex) {
            if (activeIndex >= 0) {
                val target = (activeIndex - 2).coerceAtLeast(0)
                if (reducedMotion) {
                    listState.scrollToItem(target)
                } else {
                    listState.animateScrollToItem(target)
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            itemsIndexed(parsedLyrics.lines, key = { idx, line -> "${idx}_${line.timeMs}" }) { idx, line ->
                val isCurrent = idx == activeIndex
                val isPast = activeIndex >= 0 && idx < activeIndex
                val interaction = remember { MutableInteractionSource() }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            role = Role.Button,
                            onClickLabel = "Seek to lyric line ${line.text}"
                        ) {
                            MusicPlayerManager.seekTo(line.timeMs)
                        }
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (isCurrent && line.words.isNotEmpty() && !reducedMotion) {
                        WordSyncedLyricLine(
                            line = line,
                            positionProvider = { livePositionState.longValue }
                        )
                    } else {
                        Text(
                            text = line.text,
                            color = when {
                                isCurrent -> Color.White
                                isPast -> TextPrimary.copy(alpha = 0.68f)
                                else -> TextPrimary.copy(alpha = 0.60f)
                            },
                            fontSize = if (isCurrent) 22.sp else 17.sp,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                            lineHeight = if (isCurrent) 30.sp else 24.sp
                        )
                    }
                }
            }
        }
    } else if (parsedLyrics.plainFallback.isNotEmpty()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(parsedLyrics.plainFallback, key = { idx, _ -> idx }) { _, lineText ->
                Text(
                    text = lineText,
                    color = TextPrimary.copy(alpha = 0.90f),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 27.sp
                )
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = "No lyrics found for this track",
                color = TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Synced .lrc lyrics appear here when embedded or matched online.",
                color = TextSecondary,
                fontSize = 13.sp
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WordSyncedLyricLine(
    line: com.opentunes.app.core.lyrics.LrcLine,
    positionProvider: () -> Long
) {
    val activeStyle = remember {
        TextStyle(
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 30.sp
        )
    }
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        line.words.forEach { word ->
            val displayToken = word.text.trimEnd()
            if (displayToken.isNotEmpty()) {
                Box {
                    Text(
                        text = displayToken,
                        style = activeStyle,
                        color = Color.White.copy(alpha = 0.60f)
                    )
                    Text(
                        text = displayToken,
                        style = activeStyle,
                        color = Color.White.copy(alpha = 0.96f),
                        modifier = Modifier.drawWithContent {
                            val progress = LrcParser.computeWordFillProgress(word, positionProvider())
                            if (progress > 0.001f) {
                                clipRect(right = size.width * progress.coerceIn(0f, 1f)) {
                                    this@drawWithContent.drawContent()
                                }
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    stateText: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    DarkPanelSurface(
        modifier = modifier
            .defaultMinSize(minWidth = 92.dp, minHeight = 48.dp)
            .semantics {
                selected = active
                stateDescription = stateText
            }
            .bouncyPress(interactionSource, pressedScale = 0.95f)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClickLabel = "$label ($stateText)",
                onClick = onClick
            ),
        shape = CircleShape,
        tint = if (active) accent else Color.Transparent,
        elevated = active,
        borderColor = if (active) accent.copy(alpha = 0.65f) else PanelBorderSubtle
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (active) accent else TextPrimary,
                modifier = Modifier.size(17.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                color = if (active) accent else TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatPlayerTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", min, sec)
}
