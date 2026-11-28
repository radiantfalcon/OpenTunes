package com.opentunes.app.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.opentunes.app.core.config.AppConfig
import com.opentunes.app.core.library.LibraryRepository
import com.opentunes.app.core.library.PlaylistOrderLogic
import com.opentunes.app.core.library.PlaylistOrderStore
import com.opentunes.app.core.models.TrackMetadata
import com.opentunes.app.service.MusicPlayerManager
import com.opentunes.app.ui.components.FeedbackTone
import com.opentunes.app.ui.components.LiquidFeedbackManager
import com.opentunes.app.ui.components.TrackActionSheet
import com.opentunes.app.ui.components.UnifiedSongRow
import com.opentunes.app.ui.theme.Glassmorphism
import com.opentunes.app.ui.theme.LiquidGlassSurface
import com.opentunes.app.ui.theme.LocalOpenTunesAccent
import com.opentunes.app.ui.theme.LocalReducedMotion
import com.opentunes.app.ui.theme.OnAccent
import com.opentunes.app.ui.theme.TextPrimary
import com.opentunes.app.ui.theme.TextSecondary
import com.opentunes.app.ui.theme.bouncyPress
import java.io.File

private sealed class ActiveGallerySelection {
    data class Playlist(val name: String) : ActiveGallerySelection()
    data object AllSongs : ActiveGallerySelection()
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    modifier: Modifier = Modifier,
    bottomOverlayPadding: Dp = 96.dp
) {
    val context = LocalContext.current
    val view = LocalView.current
    val options by AppConfig.options.collectAsState()
    val downloadedTracks by LibraryRepository.tracks.collectAsState()
    val isScanning by LibraryRepository.isScanning.collectAsState()
    val orderRevision by PlaylistOrderStore.revision.collectAsState()

    val currentPlayingTrack by MusicPlayerManager.currentTrack.collectAsState()
    val isPlaying by MusicPlayerManager.isPlaying.collectAsState()
    val isShuffle by MusicPlayerManager.isShuffle.collectAsState()

    val accent = LocalOpenTunesAccent.current
    val reducedMotion = LocalReducedMotion.current

    var activeGallery by remember { mutableStateOf<ActiveGallerySelection?>(null) }
    var actionTargetTrack by remember { mutableStateOf<TrackMetadata?>(null) }
    var isEditMode by remember { mutableStateOf(false) }
    var editableTracks by remember { mutableStateOf<List<TrackMetadata>>(emptyList()) }

    BackHandler(enabled = activeGallery != null || isEditMode) {
        if (isEditMode) {
            isEditMode = false
        } else {
            activeGallery = null
        }
    }

    LaunchedEffect(Unit) {
        LibraryRepository.rescan()
    }

    LaunchedEffect(activeGallery) {
        isEditMode = false
        editableTracks = emptyList()
    }

    val baseDir = remember(options.outputDir) {
        File(options.outputDir).canonicalFile
    }

    val playlistGroups = remember(downloadedTracks, baseDir, orderRevision) {
        val groups = linkedMapOf<String, MutableList<TrackMetadata>>()
        for (t in downloadedTracks) {
            val f = t.sourceUrl?.let { File(it).canonicalFile }
            val parent = f?.parentFile
            if (parent != null && !parent.absolutePath.equals(baseDir.absolutePath, ignoreCase = true)) {
                groups.getOrPut(parent.name) { mutableListOf() }.add(t)
            }
        }
        groups.mapValues { (name, rawList) ->
            PlaylistOrderStore.applyOrder(name, rawList)
        }.filterValues { it.isNotEmpty() }
    }

    AnimatedContent(
        targetState = activeGallery,
        transitionSpec = {
            if (reducedMotion) {
                fadeIn(snap()) togetherWith fadeOut(snap())
            } else {
                val slideSpec = spring<IntOffset>(dampingRatio = 0.86f, stiffness = 360f)
                if (targetState != null) {
                    (slideInHorizontally(slideSpec) { width -> width / 4 } + fadeIn()) togetherWith
                        (slideOutHorizontally(slideSpec) { width -> -width / 4 } + fadeOut())
                } else {
                    (slideInHorizontally(slideSpec) { width -> -width / 4 } + fadeIn()) togetherWith
                        (slideOutHorizontally(slideSpec) { width -> width / 4 } + fadeOut())
                }
            }
        },
        label = "LibraryGalleryTransition",
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .displayCutoutPadding()
    ) { gallery ->
        if (gallery == null) {
            // Level 1: Playlists Overview
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 18.dp, bottom = bottomOverlayPadding + 16.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 18.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "Library",
                                    color = TextPrimary,
                                    fontSize = 32.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.semantics { heading() }
                                )

                                Spacer(modifier = Modifier.width(10.dp))

                                val shuffleInteraction = remember { MutableInteractionSource() }
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .semantics {
                                            selected = isShuffle
                                            stateDescription = if (isShuffle) "On" else "Off"
                                        }
                                        .bouncyPress(shuffleInteraction)
                                        .clickable(
                                            interactionSource = shuffleInteraction,
                                            indication = null,
                                            role = Role.Button,
                                            onClickLabel = "Shuffle library",
                                            onClick = { MusicPlayerManager.toggleShuffle(context, downloadedTracks) }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(if (isShuffle) accent.copy(alpha = 0.22f) else Color.Transparent),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Shuffle,
                                            contentDescription = "Shuffle playback",
                                            tint = if (isShuffle) accent else TextSecondary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }

                            val count = downloadedTracks.size
                            if (count > 0) {
                                val plCount = playlistGroups.size
                                val subtitle = if (plCount > 0) {
                                    "$plCount ${if (plCount == 1) "playlist" else "playlists"}, $count ${if (count == 1) "track" else "tracks"}"
                                } else {
                                    "$count downloaded ${if (count == 1) "track" else "tracks"}"
                                }
                                Text(
                                    text = subtitle,
                                    color = TextSecondary,
                                    fontSize = 14.sp
                                )
                            }
                        }

                        IconButton(
                            onClick = { LibraryRepository.rescan(force = true) },
                            enabled = !isScanning,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Rescan library",
                                tint = if (isScanning) accent else TextSecondary
                            )
                        }
                    }
                }

                if (downloadedTracks.isEmpty()) {
                    item {
                        LiquidGlassSurface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 24.dp),
                            shape = RoundedCornerShape(22.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = if (isScanning) "Scanning music library..." else "No downloaded music yet",
                                    color = TextPrimary,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center
                                )
                                if (!isScanning) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = "Tracks you download from the Download tab appear here automatically.",
                                        color = TextSecondary,
                                        fontSize = 13.sp,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }
                } else {
                    if (playlistGroups.isNotEmpty()) {
                        item {
                            Text(
                                text = "Downloaded playlists",
                                color = TextSecondary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .padding(bottom = 10.dp)
                                    .semantics { heading() }
                            )
                        }

                        items(playlistGroups.entries.toList(), key = { it.key }) { entry ->
                            PlaylistCard(
                                name = entry.key,
                                tracks = entry.value,
                                onClick = {
                                    isEditMode = false
                                    activeGallery = ActiveGallerySelection.Playlist(entry.key)
                                }
                            )
                        }

                        item {
                            Spacer(modifier = Modifier.height(14.dp))
                        }
                    }

                    item {
                        Text(
                            text = "All music",
                            color = TextSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .padding(bottom = 10.dp)
                                .semantics { heading() }
                        )

                        AllSongsCollageCard(
                            allTracks = downloadedTracks,
                            accent = accent,
                            onClick = {
                                isEditMode = false
                                activeGallery = ActiveGallerySelection.AllSongs
                            }
                        )
                    }
                }
            }
        } else {
            // Level 2: Playlist or All Songs View (Unified Continuous Song List)
            val isPlaylistContext = gallery is ActiveGallerySelection.Playlist
            val galleryTitle = when (gallery) {
                is ActiveGallerySelection.Playlist -> gallery.name
                ActiveGallerySelection.AllSongs -> "All downloaded songs"
            }
            val playlistKey = (gallery as? ActiveGallerySelection.Playlist)?.name
            val liveTracks = remember(gallery, downloadedTracks, playlistGroups) {
                when (gallery) {
                    is ActiveGallerySelection.Playlist -> playlistGroups[gallery.name].orEmpty()
                    ActiveGallerySelection.AllSongs -> downloadedTracks
                }
            }
            val displayedTracks = if (isEditMode) editableTracks else liveTracks

            val listState = rememberLazyListState()
            val dragState = rememberPlaylistDragReorderState(
                lazyListState = listState,
                itemOffsetInLazyList = 1,
                onMove = { from, to ->
                    editableTracks = PlaylistOrderLogic.moveTrack(editableTracks, from, to)
                }
            )

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 14.dp, bottom = bottomOverlayPadding + 16.dp)
            ) {
                item {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minWidth = 170.dp)
                        ) {
                            val backInteraction = remember { MutableInteractionSource() }
                            LiquidGlassSurface(
                                modifier = Modifier
                                    .size(48.dp)
                                    .bouncyPress(backInteraction)
                                    .clickable(
                                        interactionSource = backInteraction,
                                        indication = null,
                                        role = Role.Button,
                                        onClickLabel = "Back to playlists",
                                        onClick = {
                                            isEditMode = false
                                            activeGallery = null
                                        }
                                    ),
                                shape = CircleShape,
                                shadowElevation = 6.dp
                            ) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                        contentDescription = "Back to playlists",
                                        tint = TextPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = galleryTitle,
                                    color = TextPrimary,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.semantics { heading() }
                                )
                                Text(
                                    text = "${displayedTracks.size} ${if (displayedTracks.size == 1) "track" else "tracks"}",
                                    color = TextSecondary,
                                    fontSize = 13.sp
                                )
                            }
                        }

                        if (isPlaylistContext && liveTracks.isNotEmpty()) {
                            if (!isEditMode) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val editInteraction = remember { MutableInteractionSource() }
                                    LiquidGlassSurface(
                                        modifier = Modifier
                                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                            .bouncyPress(editInteraction)
                                            .clickable(
                                                interactionSource = editInteraction,
                                                indication = null,
                                                role = Role.Button,
                                                onClick = {
                                                    editableTracks = liveTracks
                                                    isEditMode = true
                                                }
                                            ),
                                        shape = CircleShape,
                                        shadowElevation = 6.dp
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .defaultMinSize(minHeight = 48.dp)
                                                .padding(horizontal = 16.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Edit,
                                                contentDescription = null,
                                                tint = accent,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "Edit",
                                                color = TextPrimary,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }

                                    IconButton(
                                        onClick = { MusicPlayerManager.toggleShuffle(context, liveTracks) },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(if (isShuffle) accent.copy(alpha = 0.22f) else Color.Transparent)
                                            .semantics {
                                                selected = isShuffle
                                                stateDescription = if (isShuffle) "On" else "Off"
                                            }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Shuffle,
                                            contentDescription = "Shuffle playlist",
                                            tint = if (isShuffle) accent else TextSecondary,
                                            modifier = Modifier.size(21.dp)
                                        )
                                    }
                                }
                            } else {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val cancelInteraction = remember { MutableInteractionSource() }
                                    Box(
                                        modifier = Modifier
                                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = 0.10f))
                                            .bouncyPress(cancelInteraction)
                                            .clickable(
                                                interactionSource = cancelInteraction,
                                                indication = null,
                                                role = Role.Button,
                                                onClick = { isEditMode = false }
                                            )
                                            .padding(horizontal = 16.dp, vertical = 10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "Cancel",
                                            color = TextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }

                                    val doneInteraction = remember { MutableInteractionSource() }
                                    Box(
                                        modifier = Modifier
                                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                            .clip(CircleShape)
                                            .background(accent)
                                            .bouncyPress(doneInteraction)
                                            .clickable(
                                                interactionSource = doneInteraction,
                                                indication = null,
                                                role = Role.Button,
                                                onClick = {
                                                    if (playlistKey != null) {
                                                        PlaylistOrderStore.saveOrder(playlistKey, editableTracks)
                                                        MusicPlayerManager.syncPlaylistOrder(playlistKey, editableTracks)
                                                    }
                                                    isEditMode = false
                                                    LiquidFeedbackManager.show("Playlist order saved", FeedbackTone.SUCCESS)
                                                }
                                            )
                                            .padding(horizontal = 18.dp, vertical = 10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "Done",
                                            color = OnAccent,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        } else {
                            IconButton(
                                onClick = { MusicPlayerManager.toggleShuffle(context, liveTracks) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(if (isShuffle) accent.copy(alpha = 0.22f) else Color.Transparent)
                                    .semantics {
                                        selected = isShuffle
                                        stateDescription = if (isShuffle) "On" else "Off"
                                    }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shuffle,
                                    contentDescription = "Shuffle songs",
                                    tint = if (isShuffle) accent else TextSecondary,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                        }
                    }
                }

                if (displayedTracks.isEmpty()) {
                    item {
                        LiquidGlassSurface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(22.dp)
                        ) {
                            Text(
                                text = "No tracks remain in this view.",
                                color = TextSecondary,
                                fontSize = 14.sp,
                                modifier = Modifier.padding(20.dp)
                            )
                        }
                    }
                } else {
                    itemsIndexed(
                        items = displayedTracks,
                        key = { idx, track -> track.sourceUrl ?: "${track.sourceId}_${track.title}_$idx" }
                    ) { index, track ->
                        val trackKey = track.sourceUrl ?: "${track.sourceId}_${track.title}_$index"
                        val isCurrent = currentPlayingTrack?.sourceUrl == track.sourceUrl
                        val isDragging = isEditMode && (dragState.draggingTrackKey == trackKey || dragState.draggingTrackIndex == index)

                        val placementModifier = if (!reducedMotion && !isDragging) {
                            Modifier.animateItemPlacement(
                                spring(dampingRatio = 0.80f, stiffness = 420f)
                            )
                        } else {
                            Modifier
                        }

                        UnifiedSongRow(
                            track = track,
                            index = index,
                            totalCount = displayedTracks.size,
                            isCurrentPlaying = isCurrent,
                            isPlaying = isPlaying && isCurrent,
                            isEditMode = isEditMode,
                            isDragging = isDragging,
                            dragHandleModifier = Modifier.dragHandlePointerInput(
                                trackKey = trackKey,
                                trackIndex = index,
                                totalCount = displayedTracks.size,
                                dragState = dragState,
                                enabled = isEditMode
                            ),
                            onMoveUp = if (isEditMode && index > 0) {
                                {
                                    val newIndex = index - 1
                                    editableTracks = PlaylistOrderLogic.moveTrack(editableTracks, index, newIndex)
                                    view.announceForAccessibility("Moved to position ${newIndex + 1} of ${editableTracks.size}")
                                }
                            } else null,
                            onMoveDown = if (isEditMode && index < displayedTracks.lastIndex) {
                                {
                                    val newIndex = index + 1
                                    editableTracks = PlaylistOrderLogic.moveTrack(editableTracks, index, newIndex)
                                    view.announceForAccessibility("Moved to position ${newIndex + 1} of ${editableTracks.size}")
                                }
                            } else null,
                            onClick = {
                                MusicPlayerManager.playTrack(
                                    context = context,
                                    track = track,
                                    fullPlaylist = displayedTracks,
                                    playlistKey = playlistKey
                                )
                            },
                            onMenuClick = {
                                actionTargetTrack = track
                            },
                            modifier = placementModifier.dragReorderItemVisuals(
                                isDragging = isDragging,
                                dragDeltaY = dragState.dragDeltaY
                            )
                        )
                    }
                }
            }
        }
    }

    actionTargetTrack?.let { target ->
        val playlistName = (activeGallery as? ActiveGallerySelection.Playlist)?.name
        TrackActionSheet(
            track = target,
            playlistName = playlistName,
            onDismiss = { actionTargetTrack = null }
        )
    }
}

@Composable
fun PlaylistCard(
    name: String,
    tracks: List<TrackMetadata>,
    onClick: () -> Unit
) {
    val firstCover = tracks.firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl
    val interactionSource = remember { MutableInteractionSource() }

    LiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .bouncyPress(interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            ),
        shape = RoundedCornerShape(18.dp),
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF1E2432))
                    .border(0.8.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (!firstCover.isNullOrBlank()) {
                    AsyncImage(
                        model = firstCover,
                        contentDescription = name,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = if (tracks.size == 1) "1 downloaded track" else "${tracks.size} downloaded tracks",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1
                )
            }

            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = "Open $name",
                tint = TextSecondary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
fun AllSongsCollageCard(
    allTracks: List<TrackMetadata>,
    accent: Color,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    LiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .bouncyPress(interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            ),
        shape = RoundedCornerShape(18.dp),
        tint = accent,
        borderBrush = Glassmorphism.glowBorder(accent, 0.55f),
        shadowElevation = 8.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CollageCoverArt(tracks = allTracks)

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "All downloaded songs",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = if (allTracks.size == 1) "1 downloaded track" else "${allTracks.size} downloaded tracks",
                    color = accent,
                    fontSize = 12.sp,
                    maxLines = 1
                )
            }

            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = "Open all songs",
                tint = accent,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
fun CollageCoverArt(
    tracks: List<TrackMetadata>,
    modifier: Modifier = Modifier
) {
    val validCovers = remember(tracks) {
        tracks.mapNotNull { it.coverUrl }.filter { it.isNotBlank() }.distinct().take(4)
    }

    Box(
        modifier = modifier
            .size(58.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF1E2028))
            .border(0.8.dp, Glassmorphism.specularBorder(0.35f, 0.10f), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center
    ) {
        when {
            validCovers.size >= 4 -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(modifier = Modifier.weight(1f)) {
                        AsyncImage(model = validCovers[0], contentDescription = null, modifier = Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Crop)
                        AsyncImage(model = validCovers[1], contentDescription = null, modifier = Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Crop)
                    }
                    Row(modifier = Modifier.weight(1f)) {
                        AsyncImage(model = validCovers[2], contentDescription = null, modifier = Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Crop)
                        AsyncImage(model = validCovers[3], contentDescription = null, modifier = Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Crop)
                    }
                }
            }
            validCovers.isNotEmpty() -> {
                AsyncImage(model = validCovers.first(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            else -> {
                Icon(imageVector = Icons.Rounded.MusicNote, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(26.dp))
            }
        }
    }
}
