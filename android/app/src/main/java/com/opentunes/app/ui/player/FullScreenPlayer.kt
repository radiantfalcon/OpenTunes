package com.opentunes.app.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.opentunes.app.core.lyrics.LyricsFetcher
import com.opentunes.app.core.models.TrackMetadata
import com.opentunes.app.service.MusicPlayerManager
import com.opentunes.app.service.RepeatMode
import com.opentunes.app.ui.components.LivingEqualizer
import com.opentunes.app.ui.components.TrackActionSheet
import com.opentunes.app.ui.theme.AmbientBackdrop
import com.opentunes.app.ui.theme.AmbientPalette
import com.opentunes.app.ui.theme.Glassmorphism
import com.opentunes.app.ui.theme.HairlineDivider
import com.opentunes.app.ui.theme.LiquidGlassSurface
import com.opentunes.app.ui.theme.LocalAmoledBlack
import com.opentunes.app.ui.theme.LocalOpenTunesAccent
import com.opentunes.app.ui.theme.LocalReducedMotion
import com.opentunes.app.ui.theme.OpenTunesMotion
import com.opentunes.app.ui.theme.TabularSubtleStyle
import com.opentunes.app.ui.theme.TextPrimary
import com.opentunes.app.ui.theme.TextSecondary
import com.opentunes.app.ui.theme.TextTertiary
import com.opentunes.app.ui.theme.bouncyPress
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FullScreenPlayer(
    ambientPalette: AmbientPalette,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier
) {
    val track by MusicPlayerManager.currentTrack.collectAsState()
    val isPlaying by MusicPlayerManager.isPlaying.collectAsState()
    val position by MusicPlayerManager.currentPosition.collectAsState()
    val duration by MusicPlayerManager.duration.collectAsState()
    val isShuffle by MusicPlayerManager.isShuffle.collectAsState()
    val repeatMode by MusicPlayerManager.repeatMode.collectAsState()
    val queue by MusicPlayerManager.queue.collectAsState()
    val currentQueueIndex by MusicPlayerManager.currentQueueIndex.collectAsState()
    val activePlaylistKey by MusicPlayerManager.activePlaylistKey.collectAsState()

    val amoled = LocalAmoledBlack.current
    val accent = LocalOpenTunesAccent.current
    val reducedMotion = LocalReducedMotion.current
    val fontScale = LocalDensity.current.fontScale

    var showQueueSheet by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var fetchedLyrics by remember { mutableStateOf<String?>(null) }
    var isLoadingLyrics by remember { mutableStateOf(false) }
    var menuTargetTrack by remember { mutableStateOf<TrackMetadata?>(null) }

    BackHandler {
        if (showQueueSheet) {
            showQueueSheet = false
        } else if (showLyrics) {
            showLyrics = false
        } else {
            onCollapse()
        }
    }

    LaunchedEffect(track == null) {
        if (track == null) {
            onCollapse()
        }
    }

    val currentTrack = track ?: return

    LaunchedEffect(currentTrack.sourceUrl, currentTrack.title, showLyrics) {
        if (!showLyrics) {
            isLoadingLyrics = false
            return@LaunchedEffect
        }
        val embedded = currentTrack.lyrics
        if (!embedded.isNullOrBlank()) {
            fetchedLyrics = embedded
            isLoadingLyrics = false
            return@LaunchedEffect
        }
        isLoadingLyrics = true
        try {
            val res = LyricsFetcher.fetchLyrics(currentTrack)
            fetchedLyrics = res.plainLyrics ?: res.syncedLyrics ?: "No lyrics found for this track."
        } finally {
            isLoadingLyrics = false
        }
    }

    val progress = if (duration > 0L) (position.toFloat() / duration.toFloat()).coerceIn(0f, 1f) else 0f
    var isDragging by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableFloatStateOf(0f) }

    AmbientBackdrop(
        palette = ambientPalette,
        amoledBlack = amoled,
        intensity = 1.15f,
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures { /* absorb stray taps so underlying dock/lists cannot receive them */ }
            }
            .pointerInput(showQueueSheet) {
                if (showQueueSheet) return@pointerInput
                var totalDragY = 0f
                detectVerticalDragGestures(
                    onDragStart = { totalDragY = 0f },
                    onVerticalDrag = { _, dragAmount -> totalDragY += dragAmount },
                    onDragEnd = {
                        if (totalDragY > 120f) onCollapse()
                    }
                )
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .displayCutoutPadding()
                .padding(horizontal = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 8.dp),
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
                            onClick = onCollapse
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Minimize player",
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

            if (!showQueueSheet) {
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f, fill = true)
                        .fillMaxWidth()
                ) {
                    val heroDim = min(maxWidth, 340.dp).coerceAtMost((maxHeight * 0.44f).coerceAtLeast(160.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Spacer(modifier = Modifier.height(6.dp))

                        // Hero Cover Artwork or Lyrics Panel
                        AnimatedContent(
                            targetState = Pair(currentTrack, showLyrics),
                            transitionSpec = {
                                if (reducedMotion) fadeIn(snap()) togetherWith fadeOut(snap())
                                else fadeIn() togetherWith fadeOut()
                            },
                            modifier = Modifier
                                .size(heroDim)
                                .sizeIn(minHeight = 160.dp, minWidth = 160.dp),
                            label = "PlayerHeroCanvas"
                        ) { (activeTrack, lyricsMode) ->
                            if (!lyricsMode) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(24.dp))
                                        .background(Color(0xFF151924))
                                        .border(
                                            width = 1.dp,
                                            brush = Glassmorphism.specularBorder(0.42f, 0.10f),
                                            shape = RoundedCornerShape(24.dp)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (!activeTrack.coverUrl.isNullOrBlank()) {
                                        AsyncImage(
                                            model = activeTrack.coverUrl,
                                            contentDescription = "${activeTrack.title} cover",
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Crop
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.GraphicEq,
                                            contentDescription = null,
                                            tint = TextSecondary,
                                            modifier = Modifier.size(88.dp)
                                        )
                                    }
                                }
                            } else {
                                LiquidGlassSurface(
                                    modifier = Modifier.fillMaxSize(),
                                    shape = RoundedCornerShape(24.dp),
                                    tint = ambientPalette.primaryGlow,
                                    elevated = true
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .verticalScroll(rememberScrollState())
                                            .padding(20.dp)
                                    ) {
                                        Text(
                                            text = if (isLoadingLyrics) "Loading lyrics..." else (fetchedLyrics ?: "No lyrics found."),
                                            color = TextPrimary,
                                            fontSize = 15.sp,
                                            lineHeight = 24.sp
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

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

                        Spacer(modifier = Modifier.height(12.dp))

                        // Liquid Glass Pill Actions (Shuffle, Lyrics, Repeat)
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
                                active = showLyrics,
                                stateText = if (showLyrics) "Shown" else "Hidden",
                                accent = accent,
                                onClick = { showLyrics = !showLyrics },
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

                        Spacer(modifier = Modifier.height(10.dp))

                        // Scrubber + Transport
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
                                inactiveTrackColor = Color.White.copy(alpha = 0.40f)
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

                        Spacer(modifier = Modifier.height(10.dp))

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
                                    .size(72.dp)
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
                                        modifier = Modifier.size(38.dp)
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
                }
            } else {
                // Compact Header + Transport + Expanded Up Next Queue Drawer
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF151924))
                            .border(0.8.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!currentTrack.coverUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = currentTrack.coverUrl,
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
                            text = currentTrack.title,
                            color = TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = currentTrack.artistStr,
                            color = TextSecondary,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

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
                        inactiveTrackColor = Color.White.copy(alpha = 0.40f)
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

                Spacer(modifier = Modifier.height(6.dp))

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
                            .size(64.dp)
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
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color(0xFF070A10),
                            modifier = Modifier.size(34.dp)
                        )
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

            // Expandable Up Next Queue Drawer
            AnimatedVisibility(
                visible = showQueueSheet,
                enter = if (reducedMotion) fadeIn(snap()) else expandVertically() + fadeIn(),
                exit = if (reducedMotion) fadeOut(snap()) else shrinkVertically() + fadeOut(),
                modifier = Modifier.weight(1f, fill = true)
            ) {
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

                LiquidGlassSurface(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = 8.dp),
                    shape = RoundedCornerShape(24.dp),
                    tint = ambientPalette.primaryGlow,
                    elevated = true
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Up next (${queue.size})",
                                color = TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.semantics { heading() }
                            )
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button, onClickLabel = "Hide queue") {
                                        showQueueSheet = false
                                    }
                                    .padding(horizontal = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Hide",
                                    color = accent,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(0.6.dp)
                                .background(HairlineDivider)
                        )

                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(vertical = 6.dp)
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
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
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
                                            AsyncImage(
                                                model = qTrack.coverUrl,
                                                contentDescription = null,
                                                modifier = Modifier.fillMaxSize(),
                                                contentScale = ContentScale.Crop
                                            )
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

                                    Spacer(modifier = Modifier.width(10.dp))

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = qTrack.title,
                                            color = if (isCurrent) accent else TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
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

                                    Spacer(modifier = Modifier.width(4.dp))

                                    if (idx > 0) {
                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(CircleShape)
                                                .clickable(role = Role.Button, onClickLabel = "Move ${qTrack.title} up") {
                                                    MusicPlayerManager.moveQueueItem(idx, idx - 1)
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ArrowUpward,
                                                contentDescription = "Move ${qTrack.title} up",
                                                tint = TextSecondary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    if (idx > 0 && idx < queue.lastIndex) {
                                        Spacer(modifier = Modifier.width(4.dp))
                                    }
                                    if (idx < queue.lastIndex) {
                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(CircleShape)
                                                .clickable(role = Role.Button, onClickLabel = "Move ${qTrack.title} down") {
                                                    MusicPlayerManager.moveQueueItem(idx, idx + 1)
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ArrowDownward,
                                                contentDescription = "Move ${qTrack.title} down",
                                                tint = TextSecondary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (!showQueueSheet) {
                // Bottom Up Next Pill Bar
                val queueInteraction = remember { MutableInteractionSource() }
                LiquidGlassSurface(
                    modifier = Modifier
                        .padding(bottom = 14.dp)
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(CircleShape)
                        .bouncyPress(queueInteraction)
                        .clickable(
                            interactionSource = queueInteraction,
                            indication = null,
                            role = Role.Button,
                            onClick = { showQueueSheet = true }
                        ),
                    shape = CircleShape,
                    tint = ambientPalette.primaryGlow
                ) {
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                            contentDescription = null,
                            tint = TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (queue.size > 1) "Up next (${queue.size})" else "Up next",
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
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
    LiquidGlassSurface(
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
                onClick = onClick
            ),
        shape = CircleShape,
        tint = if (active) accent else Color.Transparent,
        borderBrush = if (active) {
            Glassmorphism.glowBorder(accent, 0.72f)
        } else {
            Glassmorphism.specularBorder(0.28f, 0.08f)
        },
        shadowElevation = 4.dp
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
