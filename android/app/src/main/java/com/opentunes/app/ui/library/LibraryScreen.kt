package com.opentunes.app.ui.library

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.opentunes.app.core.config.AppConfig
import com.opentunes.app.core.library.LibraryRepository
import com.opentunes.app.core.library.PlaylistCatalogLogic
import com.opentunes.app.core.library.PlaylistDeletionLogic
import com.opentunes.app.core.library.PlaylistDeletionResult
import com.opentunes.app.core.library.PlaylistOrderLogic
import com.opentunes.app.core.library.PlaylistOrderStore
import com.opentunes.app.core.library.ResolvedPlaylist
import com.opentunes.app.core.library.UserPlaylistStore
import com.opentunes.app.core.models.TrackMetadata
import com.opentunes.app.service.MusicPlayerManager
import com.opentunes.app.ui.components.AudioPermissionHelper
import com.opentunes.app.ui.components.CreatePlaylistSheet
import com.opentunes.app.ui.components.FeedbackTone
import com.opentunes.app.ui.components.LiquidFeedbackManager
import com.opentunes.app.ui.components.TrackActionSheet
import com.opentunes.app.ui.components.UnifiedSongRow
import com.opentunes.app.ui.components.rememberSyncedAudioPermissionState
import com.opentunes.app.ui.theme.CrimsonAlert
import com.opentunes.app.ui.theme.DarkCardElevated
import com.opentunes.app.ui.theme.DarkPanelSurface
import com.opentunes.app.ui.theme.Glassmorphism
import com.opentunes.app.ui.theme.LocalOpenTunesAccent
import com.opentunes.app.ui.theme.LocalReducedMotion
import com.opentunes.app.ui.theme.OnAccent
import com.opentunes.app.ui.theme.PanelBorderStrong
import com.opentunes.app.ui.theme.PanelBorderSubtle
import com.opentunes.app.ui.theme.TextPrimary
import com.opentunes.app.ui.theme.TextSecondary
import com.opentunes.app.ui.theme.bouncyPress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private sealed class ActiveGallerySelection {
    data class Playlist(val name: String) : ActiveGallerySelection()
    data object AllSongs : ActiveGallerySelection()
}

private data class PendingSystemPlaylistDelete(
    val playlistName: String,
    val allPlaylists: Map<String, ResolvedPlaylist>,
    val pendingPaths: Set<String>
)

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
@Composable
fun LibraryScreen(
    modifier: Modifier = Modifier,
    bottomOverlayPadding: Dp = 96.dp,
    requestedPlaylistName: String? = null,
    onPlaylistRequestConsumed: () -> Unit = {},
    isTabActive: Boolean = true
) {
    val context = LocalContext.current
    val options by AppConfig.options.collectAsState()
    val downloadedTracks by LibraryRepository.tracks.collectAsState()
    val isScanning by LibraryRepository.isScanning.collectAsState()
    val orderRevision by PlaylistOrderStore.revision.collectAsState()
    val userPlaylists by UserPlaylistStore.playlists.collectAsState()

    val currentPlayingTrack by MusicPlayerManager.currentTrack.collectAsState()
    val isPlaying by MusicPlayerManager.isPlaying.collectAsState()
    val isShuffle by MusicPlayerManager.isShuffle.collectAsState()

    val accent = LocalOpenTunesAccent.current
    val reducedMotion = LocalReducedMotion.current
    val scope = rememberCoroutineScope()

    var activeGallery by remember { mutableStateOf<ActiveGallerySelection?>(null) }
    var actionTargetTrack by remember { mutableStateOf<TrackMetadata?>(null) }
    var showCreatePlaylist by remember { mutableStateOf(false) }
    var deleteTargetPlaylistName by remember { mutableStateOf<String?>(null) }
    var isDeletingPlaylist by remember { mutableStateOf(false) }
    var pendingSystemDelete by remember { mutableStateOf<PendingSystemPlaylistDelete?>(null) }
    var isEditMode by remember { mutableStateOf(false) }
    var editableTracks by remember { mutableStateOf<List<TrackMetadata>>(emptyList()) }
    var hasAudioPermission by rememberSyncedAudioPermissionState {
        LibraryRepository.rescan(force = true)
    }
    var lastPermissionPromptAtMs by remember { mutableLongStateOf(0L) }

    fun finishPlaylistDeletionResult(targetName: String, deleteFiles: Boolean, result: PlaylistDeletionResult) {
        isDeletingPlaylist = false
        deleteTargetPlaylistName = null
        if (result.playlistDeleted &&
            (activeGallery as? ActiveGallerySelection.Playlist)?.name
                ?.equals(targetName, ignoreCase = true) == true
        ) {
            isEditMode = false
            activeGallery = null
        }
        val message = when {
            deleteFiles && result.deletedAudioCount > 0 ->
                "Deleted \"$targetName\" (${result.deletedAudioCount} ${if (result.deletedAudioCount == 1) "song" else "songs"} removed)"
            result.playlistDeleted ->
                "Deleted \"$targetName\""
            else ->
                "Could not delete \"$targetName\""
        }
        LiquidFeedbackManager.show(message, FeedbackTone.DESTRUCTIVE)
    }

    val systemDeleteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { activityResult ->
        val pending = pendingSystemDelete
        pendingSystemDelete = null
        if (pending == null) {
            isDeletingPlaylist = false
            return@rememberLauncherForActivityResult
        }
        if (activityResult.resultCode == Activity.RESULT_OK) {
            scope.launch {
                val finalized = LibraryRepository.deletePlaylist(
                    playlistName = pending.playlistName,
                    deleteDownloadedFiles = true,
                    allPlaylists = pending.allPlaylists,
                    confirmedSystemDeletedPaths = pending.pendingPaths
                )
                finishPlaylistDeletionResult(pending.playlistName, true, finalized)
            }
        } else {
            isDeletingPlaylist = false
            deleteTargetPlaylistName = null
            LibraryRepository.rescan(force = false)
            LiquidFeedbackManager.show(
                "Cancelled deleting \"${pending.playlistName}\"",
                FeedbackTone.INFO
            )
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPermission = granted || AudioPermissionHelper.hasAudioLibraryPermission(context)
        if (hasAudioPermission) {
            LibraryRepository.rescan(force = true)
        } else {
            val elapsedMs = System.currentTimeMillis() - lastPermissionPromptAtMs
            val audioPerm = AudioPermissionHelper.audioLibraryPermission()
            if (elapsedMs < 350L && !AudioPermissionHelper.shouldShowRationale(context, audioPerm)) {
                AudioPermissionHelper.openAppSettings(context)
            }
        }
    }

    LaunchedEffect(isTabActive, hasAudioPermission) {
        if (isTabActive && hasAudioPermission && downloadedTracks.isEmpty() && !isScanning) {
            LibraryRepository.rescan(force = false)
        }
    }

    BackHandler(enabled = isTabActive && (activeGallery != null || isEditMode)) {
        if (isEditMode) {
            isEditMode = false
        } else {
            activeGallery = null
        }
    }

    LaunchedEffect(activeGallery) {
        isEditMode = false
        editableTracks = emptyList()
    }

    val playlistGroups = remember(downloadedTracks, options.outputDir, userPlaylists, orderRevision) {
        PlaylistCatalogLogic.mergePlaylists(
            downloadedTracks = downloadedTracks,
            baseOutputDir = options.outputDir,
            userPlaylists = userPlaylists,
            applyOrder = { name, rawList -> PlaylistOrderStore.applyOrder(name, rawList) }
        )
    }

    LaunchedEffect(requestedPlaylistName, playlistGroups, isScanning) {
        val target = requestedPlaylistName?.trim()?.takeIf { it.isNotEmpty() } ?: return@LaunchedEffect
        val matchedKey = playlistGroups.keys.firstOrNull { it.equals(target, ignoreCase = true) }
        if (matchedKey != null) {
            isEditMode = false
            activeGallery = ActiveGallerySelection.Playlist(matchedKey)
            onPlaylistRequestConsumed()
        } else if (!isScanning) {
            onPlaylistRequestConsumed()
        }
    }

    var lastNonNullGallery by remember { mutableStateOf<ActiveGallerySelection?>(activeGallery) }
    if (activeGallery != null) {
        lastNonNullGallery = activeGallery
    }
    val isDetailOpen = activeGallery != null
    val detailProgress = remember { Animatable(if (isDetailOpen) 1f else 0f) }
    LaunchedEffect(isDetailOpen, reducedMotion) {
        val target = if (isDetailOpen) 1f else 0f
        if (reducedMotion) {
            detailProgress.snapTo(target)
        } else {
            detailProgress.animateTo(
                targetValue = target,
                animationSpec = spring(dampingRatio = 0.90f, stiffness = 460f)
            )
        }
        if (!isDetailOpen) {
            lastNonNullGallery = null
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .displayCutoutPadding()
    ) {
        // Level 1: Playlists Overview — kept warm & placed so scroll offset and TextLayouts survive drill-down
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = detailProgress.value
                    alpha = (1f - p * 1.15f).coerceIn(0f, 1f)
                    translationX = if (reducedMotion || p <= 0.001f) 0f else -p * size.width * 0.14f
                }
                .focusProperties { canFocus = !isDetailOpen }
                .then(
                    if (!isDetailOpen) {
                        Modifier
                    } else {
                        Modifier
                            .clearAndSetSemantics {}
                            .pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) {
                                        awaitPointerEvent(PointerEventPass.Initial)
                                            .changes
                                            .forEach { it.consume() }
                                    }
                                }
                            }
                    }
                )
        ) {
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
                                            .clip(CircleShape),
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
                            val plCount = playlistGroups.size
                            if (count > 0 || plCount > 0) {
                                val subtitle = when {
                                    plCount > 0 && count > 0 ->
                                        "$plCount ${if (plCount == 1) "playlist" else "playlists"}, $count ${if (count == 1) "track" else "tracks"}"
                                    plCount > 0 ->
                                        "$plCount ${if (plCount == 1) "playlist" else "playlists"}"
                                    else ->
                                        "$count downloaded ${if (count == 1) "track" else "tracks"}"
                                }
                                Text(
                                    text = subtitle,
                                    color = TextSecondary,
                                    fontSize = 14.sp
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { showCreatePlaylist = true },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "Create new playlist",
                                    tint = accent
                                )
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
                }

                if (downloadedTracks.isEmpty() && playlistGroups.isEmpty()) {
                    item {
                        DarkPanelSurface(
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
                                    text = when {
                                        isScanning -> "Scanning music library..."
                                        !hasAudioPermission -> "Music permission required"
                                        else -> "No music in library yet"
                                    },
                                    color = TextPrimary,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center
                                )
                                if (!isScanning) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = if (!hasAudioPermission) {
                                            "Allow audio access to load your existing songs and playlists from Music/OpenTunes."
                                        } else {
                                            "Download tracks from Download or tap + above to create a playlist."
                                        },
                                        color = TextSecondary,
                                        fontSize = 13.sp,
                                        textAlign = TextAlign.Center
                                    )
                                    if (!hasAudioPermission) {
                                        Spacer(modifier = Modifier.height(14.dp))
                                        Button(
                                            onClick = {
                                                lastPermissionPromptAtMs = System.currentTimeMillis()
                                                audioPermissionLauncher.launch(AudioPermissionHelper.audioLibraryPermission())
                                            },
                                            shape = CircleShape,
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = accent,
                                                contentColor = OnAccent
                                            ),
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                        ) {
                                            Text(
                                                text = "Allow audio access",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    if (playlistGroups.isNotEmpty()) {
                        item {
                            Text(
                                text = "Playlists",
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
                                tracks = entry.value.tracks,
                                coverUrls = entry.value.coverUrls,
                                onClick = {
                                    isEditMode = false
                                    activeGallery = ActiveGallerySelection.Playlist(entry.key)
                                },
                                onDeleteClick = {
                                    if (!isDeletingPlaylist) {
                                        deleteTargetPlaylistName = entry.key
                                    }
                                }
                            )
                        }

                        if (downloadedTracks.isNotEmpty()) {
                            item {
                                Spacer(modifier = Modifier.height(14.dp))
                            }
                        }
                    }

                    if (downloadedTracks.isNotEmpty()) {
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
            }
        }

        // Level 2: Playlist or All Songs View (GPU slide-over overlay)
        val gallery = activeGallery ?: lastNonNullGallery
        if (gallery != null) {
            key(gallery) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(1f)
                        .graphicsLayer {
                            val p = detailProgress.value
                            alpha = p
                            translationX = if (reducedMotion || p >= 0.999f) 0f else (1f - p) * size.width * 0.22f
                        }
                        .focusProperties { canFocus = isDetailOpen }
                        .then(
                            if (isDetailOpen) {
                                Modifier
                            } else {
                                Modifier
                                    .clearAndSetSemantics {}
                                    .pointerInput(Unit) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                awaitPointerEvent(PointerEventPass.Initial)
                                                    .changes
                                                    .forEach { it.consume() }
                                            }
                                        }
                                    }
                            }
                        )
                ) {
            // Level 2: Playlist or All Songs View (Unified Continuous Song List)
            val isPlaylistContext = gallery is ActiveGallerySelection.Playlist
            val galleryTitle = when (gallery) {
                is ActiveGallerySelection.Playlist -> gallery.name
                ActiveGallerySelection.AllSongs -> "All downloaded songs"
            }
            val playlistKey = (gallery as? ActiveGallerySelection.Playlist)?.name
            val liveTracks = remember(gallery, downloadedTracks, playlistGroups) {
                when (gallery) {
                    is ActiveGallerySelection.Playlist -> playlistGroups[gallery.name]?.tracks.orEmpty()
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
                            DarkPanelSurface(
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
                                elevated = true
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

                        if (isPlaylistContext) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                if (liveTracks.isNotEmpty()) {
                                    IconButton(
                                        onClick = {
                                            if (!isEditMode) {
                                                editableTracks = liveTracks
                                                isEditMode = true
                                            } else {
                                                if (playlistKey != null) {
                                                    PlaylistOrderStore.saveOrder(playlistKey, editableTracks)
                                                    UserPlaylistStore.saveOrderIfCustomPlaylist(playlistKey, editableTracks)
                                                    MusicPlayerManager.syncPlaylistOrder(playlistKey, editableTracks)
                                                }
                                                isEditMode = false
                                                LiquidFeedbackManager.show("Playlist order saved", FeedbackTone.SUCCESS)
                                            }
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .semantics {
                                                selected = isEditMode
                                                stateDescription = if (isEditMode) "Editing" else "View"
                                            }
                                    ) {
                                        Icon(
                                            imageVector = if (isEditMode) Icons.Rounded.Check else Icons.Rounded.Edit,
                                            contentDescription = if (isEditMode) "Save playlist order" else "Reorder playlist tracks",
                                            tint = if (isEditMode) accent else TextSecondary,
                                            modifier = Modifier.size(21.dp)
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = {
                                        if (playlistKey != null && !isDeletingPlaylist) {
                                            deleteTargetPlaylistName = playlistKey
                                        }
                                    },
                                    enabled = !isDeletingPlaylist,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete playlist",
                                        tint = CrimsonAlert,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }

                                if (liveTracks.isNotEmpty()) {
                                    IconButton(
                                        onClick = { MusicPlayerManager.toggleShuffle(context, liveTracks) },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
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
                            }
                        } else {
                            IconButton(
                                onClick = { MusicPlayerManager.toggleShuffle(context, liveTracks) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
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
                        DarkPanelSurface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(22.dp)
                        ) {
                            Text(
                                text = if (isPlaylistContext) {
                                    "No tracks in this playlist yet. Add songs via Download -> ⋮ -> Add to playlist."
                                } else {
                                    "No tracks remain in this view."
                                },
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

                        val rowModifier = if (isEditMode) {
                            val placementModifier = if (!reducedMotion && !isDragging) {
                                Modifier.animateItemPlacement(
                                    spring(dampingRatio = 0.80f, stiffness = 420f)
                                )
                            } else {
                                Modifier
                            }
                            placementModifier.dragReorderItemVisuals(
                                isDragging = isDragging,
                                dragDeltaY = dragState.dragDeltaY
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
                            dragHandleModifier = if (isEditMode) {
                                Modifier.dragHandlePointerInput(
                                    trackKey = trackKey,
                                    trackIndex = index,
                                    totalCount = displayedTracks.size,
                                    dragState = dragState,
                                    enabled = true
                                )
                            } else {
                                Modifier
                            },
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
                            modifier = rowModifier
                        )
                    }
                }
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
            allowDelete = !target.sourceUrl.isNullOrBlank() && File(target.sourceUrl).exists(),
            onDismiss = { actionTargetTrack = null }
        )
    }

    if (showCreatePlaylist) {
        CreatePlaylistSheet(
            existingNames = playlistGroups.keys,
            onCreate = { title ->
                val created = UserPlaylistStore.createPlaylist(title)
                if (created != null) {
                    LiquidFeedbackManager.show("Created \"$created\"", FeedbackTone.SUCCESS)
                    true
                } else {
                    false
                }
            },
            onDismiss = { showCreatePlaylist = false }
        )
    }

    deleteTargetPlaylistName?.let { targetPlaylistName ->
        val deletionPreviewPlan = remember(targetPlaylistName, playlistGroups, downloadedTracks) {
            PlaylistDeletionLogic.buildPlan(
                playlistName = targetPlaylistName,
                allPlaylists = playlistGroups,
                allLibraryTracks = downloadedTracks,
                deleteDownloadedFiles = true
            )
        }
        val folderAudioCount by produceState(
            initialValue = 0,
            key1 = targetPlaylistName,
            key2 = options.outputDir
        ) {
            value = withContext(Dispatchers.IO) {
                val baseDir = File(options.outputDir)
                val folder = File(baseDir, targetPlaylistName).takeIf { it.isDirectory }
                    ?: baseDir.listFiles()?.firstOrNull {
                        it.isDirectory && it.name.equals(targetPlaylistName, ignoreCase = true)
                    }
                val exts = setOf("mp3", "flac", "opus", "wav", "m4a", "ogg")
                folder?.walkTopDown()?.count { it.isFile && it.extension.lowercase() in exts } ?: 0
            }
        }
        val downloadedCount = maxOf(
            deletionPreviewPlan.downloadedTracksInPlaylist.size,
            folderAudioCount
        )

        fun executeDelete(deleteFiles: Boolean) {
            if (isDeletingPlaylist) return
            isDeletingPlaylist = true
            val snapshotPlaylists = playlistGroups
            scope.launch {
                val result = LibraryRepository.deletePlaylist(
                    playlistName = targetPlaylistName,
                    deleteDownloadedFiles = deleteFiles,
                    allPlaylists = snapshotPlaylists
                )
                val intentSender = result.pendingDeleteIntentSender
                if (intentSender != null) {
                    deleteTargetPlaylistName = null
                    pendingSystemDelete = PendingSystemPlaylistDelete(
                        playlistName = targetPlaylistName,
                        allPlaylists = snapshotPlaylists,
                        pendingPaths = result.pendingDeletePaths
                    )
                    runCatching {
                        systemDeleteLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                    }.onFailure {
                        pendingSystemDelete = null
                        isDeletingPlaylist = false
                        LiquidFeedbackManager.show(
                            "Could not open system delete confirmation",
                            FeedbackTone.DESTRUCTIVE
                        )
                    }
                } else {
                    finishPlaylistDeletionResult(targetPlaylistName, deleteFiles, result)
                }
            }
        }

        DeletePlaylistConfirmDialog(
            playlistName = deletionPreviewPlan.playlistName,
            downloadedCount = downloadedCount,
            sharedKeptCount = deletionPreviewPlan.sharedDownloadedTracksKept.size,
            streamCount = deletionPreviewPlan.streamOnlyTracksToCheckOrphan.size,
            isDeleting = isDeletingPlaylist,
            onDeleteWithSongs = { executeDelete(deleteFiles = true) },
            onDeletePlaylistOnly = { executeDelete(deleteFiles = false) },
            onDismiss = {
                if (!isDeletingPlaylist) {
                    deleteTargetPlaylistName = null
                }
            }
        )
    }
}

@Composable
private fun DeletePlaylistConfirmDialog(
    playlistName: String,
    downloadedCount: Int,
    sharedKeptCount: Int,
    streamCount: Int,
    isDeleting: Boolean,
    onDeleteWithSongs: () -> Unit,
    onDeletePlaylistOnly: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = !isDeleting,
            dismissOnClickOutside = !isDeleting
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(DarkCardElevated)
                .border(0.9.dp, PanelBorderStrong, RoundedCornerShape(24.dp))
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Delete playlist",
                color = TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )

            if (downloadedCount > 0) {
                Text(
                    text = "\"$playlistName\" contains $downloadedCount downloaded ${if (downloadedCount == 1) "song" else "songs"}.",
                    color = TextSecondary,
                    fontSize = 14.sp
                )
                if (sharedKeptCount > 0) {
                    Text(
                        text = "$sharedKeptCount shared ${if (sharedKeptCount == 1) "song" else "songs"} referenced by other playlists will stay intact.",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Button(
                    onClick = onDeleteWithSongs,
                    enabled = !isDeleting,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CrimsonAlert,
                        contentColor = Color(0xFF1A0505)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(
                        text = if (isDeleting) "Deleting..." else "Delete playlist & downloaded songs",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                }

                OutlinedButton(
                    onClick = onDeletePlaylistOnly,
                    enabled = !isDeleting,
                    shape = CircleShape,
                    border = androidx.compose.foundation.BorderStroke(1.dp, PanelBorderSubtle),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(
                        text = "Delete playlist only",
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                }

                TextButton(
                    onClick = onDismiss,
                    enabled = !isDeleting,
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(
                        text = "Cancel",
                        color = TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            } else {
                Text(
                    text = "Delete \"$playlistName\"?",
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                )
                if (streamCount > 0) {
                    Text(
                        text = "$streamCount streamed ${if (streamCount == 1) "song" else "songs"} will be removed from this playlist.",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Button(
                    onClick = onDeletePlaylistOnly,
                    enabled = !isDeleting,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CrimsonAlert,
                        contentColor = Color(0xFF1A0505)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(
                        text = if (isDeleting) "Deleting..." else "Delete playlist",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedButton(
                    onClick = onDismiss,
                    enabled = !isDeleting,
                    shape = CircleShape,
                    border = androidx.compose.foundation.BorderStroke(1.dp, PanelBorderSubtle),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(
                        text = "Cancel",
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
fun PlaylistCard(
    name: String,
    tracks: List<TrackMetadata>,
    coverUrls: List<String> = emptyList(),
    onClick: () -> Unit,
    onDeleteClick: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val firstCover = remember(tracks, coverUrls) {
        coverUrls.firstOrNull { it.isNotBlank() } ?: tracks.firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl
    }
    val coverRequest = remember(firstCover, context) {
        firstCover?.let { ImageRequest.Builder(context).data(it).size(180).build() }
    }
    val interactionSource = remember { MutableInteractionSource() }
    val indication = LocalIndication.current
    var menuExpanded by remember { mutableStateOf(false) }

    DarkPanelSurface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = indication,
                role = Role.Button,
                onClick = onClick
            ),
        shape = RoundedCornerShape(18.dp),
        elevated = true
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
                if (coverRequest != null) {
                    AsyncImage(
                        model = coverRequest,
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
                val countText = when {
                    tracks.isEmpty() -> "Empty playlist"
                    tracks.size == 1 -> "1 track"
                    else -> "${tracks.size} tracks"
                }
                Text(
                    text = countText,
                    color = TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1
                )
            }

            if (onDeleteClick != null) {
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Playlist options for $name",
                            tint = TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    MaterialTheme(
                        colorScheme = MaterialTheme.colorScheme.copy(
                            surface = DarkCardElevated,
                            surfaceTint = Color.Transparent
                        )
                    ) {
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            modifier = Modifier
                                .background(DarkCardElevated)
                                .border(0.8.dp, PanelBorderStrong, RoundedCornerShape(12.dp))
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "Delete playlist",
                                        color = CrimsonAlert,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = null,
                                        tint = CrimsonAlert,
                                        modifier = Modifier.size(20.dp)
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onDeleteClick()
                                }
                            )
                        }
                    }
                }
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
    val indication = LocalIndication.current
    DarkPanelSurface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = indication,
                role = Role.Button,
                onClick = onClick
            ),
        shape = RoundedCornerShape(18.dp),
        tint = accent,
        elevated = true,
        borderBrush = Glassmorphism.glowBorder(accent, 0.55f)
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
    val context = LocalContext.current
    val validCovers = remember(tracks) {
        tracks.mapNotNull { it.coverUrl }.filter { it.isNotBlank() }.distinct().take(4)
    }
    val collageRequests = remember(validCovers, context) {
        val targetSize = if (validCovers.size >= 4) 96 else 180
        validCovers.map { url -> ImageRequest.Builder(context).data(url).size(targetSize).build() }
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
            collageRequests.size >= 4 -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(modifier = Modifier.weight(1f)) {
                        AsyncImage(model = collageRequests[0], contentDescription = null, modifier = Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Crop)
                        AsyncImage(model = collageRequests[1], contentDescription = null, modifier = Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Crop)
                    }
                    Row(modifier = Modifier.weight(1f)) {
                        AsyncImage(model = collageRequests[2], contentDescription = null, modifier = Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Crop)
                        AsyncImage(model = collageRequests[3], contentDescription = null, modifier = Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Crop)
                    }
                }
            }
            collageRequests.isNotEmpty() -> {
                AsyncImage(model = collageRequests.first(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            else -> {
                Icon(imageVector = Icons.Rounded.MusicNote, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(26.dp))
            }
        }
    }
}
