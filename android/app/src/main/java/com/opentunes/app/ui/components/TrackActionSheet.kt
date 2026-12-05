package com.opentunes.app.ui.components

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistAddCheck
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlaylistRemove
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.opentunes.app.core.download.DownloadManager
import com.opentunes.app.core.library.LibraryRepository
import com.opentunes.app.core.library.PlaylistCatalogLogic
import com.opentunes.app.core.library.PlaylistSongMenuAction
import com.opentunes.app.core.library.PlaylistTrackMenuInput
import com.opentunes.app.core.library.PlaylistTrackMenuLogic
import com.opentunes.app.core.library.PlaylistTrackOps
import com.opentunes.app.core.library.ResolvedPlaylist
import com.opentunes.app.core.library.UserPlaylistStore
import com.opentunes.app.core.models.TrackMetadata
import com.opentunes.app.service.MusicPlayerManager
import com.opentunes.app.ui.theme.CrimsonAlert
import com.opentunes.app.ui.theme.DarkCardElevated
import com.opentunes.app.ui.theme.HairlineDivider
import com.opentunes.app.ui.theme.LocalOpenTunesAccent
import com.opentunes.app.ui.theme.LocalReducedMotion
import com.opentunes.app.ui.theme.OnAccent
import com.opentunes.app.ui.theme.PanelBorderStrong
import com.opentunes.app.ui.theme.PanelBorderSubtle
import com.opentunes.app.ui.theme.TextPrimary
import com.opentunes.app.ui.theme.TextSecondary
import com.opentunes.app.ui.theme.TextTertiary
import com.opentunes.app.ui.theme.bouncyPress
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.io.File

private data class PendingSystemTrackDelete(
    val targetTrack: TrackMetadata,
    val displayTitle: String,
    val pendingPaths: Set<String>
)

enum class PlaylistPickerMode {
    ADD_ONLY,
    ADD_AND_DOWNLOAD
}

@Composable
fun TrackActionSheet(
    track: TrackMetadata,
    playlistName: String?,
    onDismiss: () -> Unit,
    onPlaylistMutated: (() -> Unit)? = null,
    allowDelete: Boolean = true
) {
    val context = LocalContext.current
    val accent = LocalOpenTunesAccent.current
    val reducedMotion = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var confirmDelete by remember(track.sourceUrl, track.sourceId) { mutableStateOf(false) }
    var isProcessingDelete by remember { mutableStateOf(false) }
    var pendingSystemTrackDelete by remember { mutableStateOf<PendingSystemTrackDelete?>(null) }

    val systemTrackDeleteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { activityResult ->
        val pending = pendingSystemTrackDelete
        pendingSystemTrackDelete = null
        if (pending == null) {
            isProcessingDelete = false
            return@rememberLauncherForActivityResult
        }
        if (activityResult.resultCode == Activity.RESULT_OK) {
            scope.launch {
                val res = LibraryRepository.deleteTrack(
                    track = pending.targetTrack,
                    confirmedSystemDeletedPaths = pending.pendingPaths
                )
                isProcessingDelete = false
                if (res.deleted) {
                    onPlaylistMutated?.invoke()
                    LiquidFeedbackManager.show("Deleted \"${pending.displayTitle}\"", FeedbackTone.DESTRUCTIVE)
                    onDismiss()
                } else {
                    LiquidFeedbackManager.show("Could not delete file", FeedbackTone.DESTRUCTIVE)
                    onDismiss()
                }
            }
        } else {
            isProcessingDelete = false
            confirmDelete = false
            LiquidFeedbackManager.show("Deletion cancelled", FeedbackTone.INFO)
        }
    }

    val cleanPlaylistName = remember(playlistName) {
        playlistName?.trim()?.takeIf { it.isNotEmpty() }
    }
    val downloadTasks by DownloadManager.tasks.collectAsState()
    val downloadedTracks by LibraryRepository.tracks.collectAsState()

    val isLocalFile = remember(track.sourceUrl) {
        val src = track.sourceUrl?.trim()
        !src.isNullOrBlank() &&
            !src.startsWith("http://", ignoreCase = true) &&
            !src.startsWith("https://", ignoreCase = true) &&
            File(src).let { it.exists() && it.isFile }
    }
    val localMatch = remember(track, downloadedTracks) {
        PlaylistCatalogLogic.findLocalOfflineMatch(track, downloadedTracks)
    }
    val isDownloaded = isLocalFile || localMatch != null
    val resolvedTrack = localMatch ?: track

    LaunchedEffect(isDownloaded) {
        confirmDelete = false
    }

    val isDownloading by remember(track, downloadTasks) {
        val matching = downloadTasks.filter { PlaylistCatalogLogic.sameTrackIdentity(it.track, track) }
        if (matching.isEmpty()) {
            flowOf(false)
        } else {
            combine(matching.map { it.status }) { statuses ->
                statuses.any { PlaylistTrackOps.isActiveDownloadStatus(it) }
            }
        }
    }.collectAsState(initial = PlaylistTrackOps.isTrackDownloading(track, downloadTasks))

    // allowDelete gates deletion on non-playlist feeds; playlist context always exposes Delete
    // even for non-downloaded songs (callers like LibraryScreen pass allowDelete = File.exists()).
    val menuItems = remember(
        cleanPlaylistName,
        isDownloaded,
        isDownloading,
        allowDelete
    ) {
        PlaylistTrackMenuLogic.resolveMenuItems(
            PlaylistTrackMenuInput(
                inPlaylistContext = cleanPlaylistName != null,
                isDownloaded = isDownloaded,
                isDownloadActive = isDownloading,
                allowDeleteOutsidePlaylist = allowDelete
            )
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .navigationBarsPadding()
                .padding(bottom = 12.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(DarkCardElevated)
                .border(
                    width = 0.9.dp,
                    color = PanelBorderStrong,
                    shape = RoundedCornerShape(28.dp)
                )
                .padding(top = 10.dp, bottom = 10.dp)
        ) {
            // Pill drag handle
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.28f))
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Track header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF1D2230))
                        .border(0.8.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (!track.coverUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = track.coverUrl,
                            contentDescription = "${track.title} artwork",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = track.artistStr,
                        color = TextSecondary,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(0.6.dp)
                    .background(HairlineDivider)
            )

            Spacer(modifier = Modifier.height(6.dp))

            menuItems.forEach { item ->
                when (item.action) {
                    PlaylistSongMenuAction.PLAY_NEXT -> {
                        ActionSheetRow(
                            icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                            label = "Play next",
                            tint = accent,
                            enabled = !isProcessingDelete,
                            onClick = {
                                MusicPlayerManager.resolveAndPlayNext(context, resolvedTrack)
                                onDismiss()
                            }
                        )
                    }

                    PlaylistSongMenuAction.ADD_TO_QUEUE -> {
                        ActionSheetRow(
                            icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                            label = "Add to queue",
                            tint = TextPrimary,
                            enabled = !isProcessingDelete,
                            onClick = {
                                MusicPlayerManager.resolveAndAddToQueue(context, resolvedTrack)
                                onDismiss()
                            }
                        )
                    }

                    PlaylistSongMenuAction.DOWNLOAD -> {
                        val isActiveDownload = item.isInProgress || !item.enabled
                        ActionSheetRow(
                            icon = Icons.Rounded.Download,
                            label = if (isActiveDownload) "Downloading..." else "Download",
                            tint = if (isActiveDownload) TextTertiary else accent,
                            enabled = !isProcessingDelete && item.enabled,
                            onClick = {
                                val started = PlaylistTrackOps.downloadPlaylistTrack(track, cleanPlaylistName)
                                if (started) {
                                    LiquidFeedbackManager.show(
                                        "Downloading \"${track.title}\"",
                                        FeedbackTone.SUCCESS
                                    )
                                } else {
                                    LiquidFeedbackManager.show(
                                        "Already downloaded or downloading",
                                        FeedbackTone.INFO
                                    )
                                }
                                onDismiss()
                            }
                        )
                    }

                    PlaylistSongMenuAction.REMOVE_FROM_PLAYLIST -> {
                        val targetPlaylist = cleanPlaylistName ?: return@forEach
                        ActionSheetRow(
                            icon = Icons.Rounded.PlaylistRemove,
                            label = "Remove from playlist",
                            tint = TextPrimary,
                            enabled = !isProcessingDelete,
                            onClick = {
                                scope.launch {
                                    val removed = LibraryRepository.removeTrackFromPlaylist(targetPlaylist, resolvedTrack)
                                    if (removed) {
                                        onPlaylistMutated?.invoke()
                                        LiquidFeedbackManager.show("Removed from $targetPlaylist", FeedbackTone.INFO)
                                    } else {
                                        LiquidFeedbackManager.show("Could not remove track", FeedbackTone.DESTRUCTIVE)
                                    }
                                    onDismiss()
                                }
                            }
                        )
                    }

                    PlaylistSongMenuAction.DELETE -> {
                        AnimatedContent(
                            targetState = confirmDelete,
                            transitionSpec = {
                                if (reducedMotion) {
                                    fadeIn(snap()) togetherWith fadeOut(snap())
                                } else {
                                    fadeIn() togetherWith fadeOut()
                                }
                            },
                            label = "DeleteConfirmTransition"
                        ) { confirming ->
                            if (!confirming) {
                                ActionSheetRow(
                                    icon = Icons.Rounded.DeleteOutline,
                                    label = "Delete",
                                    tint = CrimsonAlert,
                                    enabled = !isProcessingDelete,
                                    onClick = { confirmDelete = true }
                                )
                            } else {
                                val keepFocusRequester = remember { FocusRequester() }
                                LaunchedEffect(confirming) {
                                    if (confirming) {
                                        keepFocusRequester.requestFocus()
                                    }
                                }

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 6.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(CrimsonAlert.copy(alpha = 0.14f))
                                        .border(0.9.dp, CrimsonAlert.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = if (isDownloaded) {
                                            "Delete file permanently?"
                                        } else {
                                            "Remove & delete from playlist?"
                                        },
                                        color = TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.semantics {
                                            liveRegion = LiveRegionMode.Polite
                                        }
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val cancelInteraction = remember { MutableInteractionSource() }
                                        val confirmInteraction = remember { MutableInteractionSource() }

                                        Box(
                                            modifier = Modifier
                                                .defaultMinSize(minWidth = 72.dp, minHeight = 48.dp)
                                                .clip(CircleShape)
                                                .background(Color.White.copy(alpha = 0.12f))
                                                .focusRequester(keepFocusRequester)
                                                .bouncyPress(cancelInteraction, enabled = !isProcessingDelete)
                                                .clickable(
                                                    interactionSource = cancelInteraction,
                                                    indication = null,
                                                    enabled = !isProcessingDelete,
                                                    role = Role.Button,
                                                    onClick = { confirmDelete = false }
                                                )
                                                .padding(horizontal = 16.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "Keep",
                                                color = TextPrimary,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }

                                        Box(
                                            modifier = Modifier
                                                .defaultMinSize(minWidth = 84.dp, minHeight = 48.dp)
                                                .clip(CircleShape)
                                                .background(CrimsonAlert)
                                                .bouncyPress(confirmInteraction, enabled = !isProcessingDelete)
                                                .clickable(
                                                    interactionSource = confirmInteraction,
                                                    indication = null,
                                                    enabled = !isProcessingDelete,
                                                    role = Role.Button,
                                                    onClick = {
                                                        isProcessingDelete = true
                                                        scope.launch {
                                                            if (isDownloaded) {
                                                                val res = LibraryRepository.deleteTrack(resolvedTrack)
                                                                val sender = res.pendingDeleteIntentSender
                                                                if (sender != null) {
                                                                    pendingSystemTrackDelete = PendingSystemTrackDelete(
                                                                        targetTrack = resolvedTrack,
                                                                        displayTitle = track.title,
                                                                        pendingPaths = res.pendingDeletePaths
                                                                    )
                                                                    runCatching {
                                                                        systemTrackDeleteLauncher.launch(
                                                                            IntentSenderRequest.Builder(sender).build()
                                                                        )
                                                                    }.onFailure {
                                                                        pendingSystemTrackDelete = null
                                                                        isProcessingDelete = false
                                                                        LiquidFeedbackManager.show(
                                                                            "Could not delete file",
                                                                            FeedbackTone.DESTRUCTIVE
                                                                        )
                                                                        onDismiss()
                                                                    }
                                                                } else {
                                                                    isProcessingDelete = false
                                                                    if (res.deleted) {
                                                                        onPlaylistMutated?.invoke()
                                                                        LiquidFeedbackManager.show(
                                                                            "Deleted \"${track.title}\"",
                                                                            FeedbackTone.DESTRUCTIVE
                                                                        )
                                                                    } else {
                                                                        LiquidFeedbackManager.show(
                                                                            "Could not delete file",
                                                                            FeedbackTone.DESTRUCTIVE
                                                                        )
                                                                    }
                                                                    onDismiss()
                                                                }
                                                            } else {
                                                                val deleted = if (cleanPlaylistName != null) {
                                                                    PlaylistTrackOps.deleteNonDownloadedTrackFromPlaylist(
                                                                        cleanPlaylistName,
                                                                        track
                                                                    )
                                                                } else {
                                                                    false
                                                                }
                                                                isProcessingDelete = false
                                                                if (deleted) {
                                                                    onPlaylistMutated?.invoke()
                                                                    LiquidFeedbackManager.show(
                                                                        "Deleted \"${track.title}\"",
                                                                        FeedbackTone.DESTRUCTIVE
                                                                    )
                                                                } else {
                                                                    LiquidFeedbackManager.show(
                                                                        "Could not delete track",
                                                                        FeedbackTone.DESTRUCTIVE
                                                                    )
                                                                }
                                                                onDismiss()
                                                            }
                                                        }
                                                    }
                                                )
                                                .padding(horizontal = 16.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = if (isProcessingDelete) "Deleting" else "Delete",
                                                color = Color(0xFF1A0505),
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionSheetRow(
    icon: ImageVector,
    label: String,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val resolvedIconTint = if (enabled) tint else TextTertiary
    val resolvedLabelColor = when {
        !enabled -> TextTertiary
        tint == CrimsonAlert -> CrimsonAlert
        else -> TextPrimary
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 54.dp)
            .padding(horizontal = 10.dp)
            .clip(RoundedCornerShape(16.dp))
            .bouncyPress(interactionSource, enabled = enabled, pressedScale = 0.98f)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = resolvedIconTint,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = label,
            color = resolvedLabelColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

/**
 * Crisp solid dark 3-dot sheet strictly for searched single songs:
 * Download | Add to playlist | Add to playlist and download (NO Liquid Glass).
 */
@Composable
fun SearchTrackActionSheet(
    track: TrackMetadata,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onAddToPlaylistAndDownload: () -> Unit
) {
    val context = LocalContext.current
    val accent = LocalOpenTunesAccent.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coverReq = remember(track.coverUrl, context) {
        track.coverUrl?.takeIf { it.isNotBlank() }?.let {
            ImageRequest.Builder(context).data(it).size(160).build()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .navigationBarsPadding()
                .padding(bottom = 12.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(DarkCardElevated)
                .border(0.9.dp, PanelBorderStrong, RoundedCornerShape(28.dp))
                .padding(top = 10.dp, bottom = 10.dp)
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.28f))
            )

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF1D2230))
                        .border(0.8.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (coverReq != null) {
                        AsyncImage(
                            model = coverReq,
                            contentDescription = "${track.title} artwork",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = track.artistStr,
                        color = TextSecondary,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(0.6.dp)
                    .background(HairlineDivider)
            )

            Spacer(modifier = Modifier.height(6.dp))

            ActionSheetRow(
                icon = Icons.Rounded.Download,
                label = "Download",
                tint = accent,
                onClick = onDownload
            )
            ActionSheetRow(
                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                label = "Add to playlist",
                tint = TextPrimary,
                onClick = onAddToPlaylist
            )
            ActionSheetRow(
                icon = Icons.AutoMirrored.Rounded.PlaylistAddCheck,
                label = "Add to playlist and download",
                tint = accent,
                onClick = onAddToPlaylistAndDownload
            )
        }
    }
}

/**
 * Clean solid dark Playlist Picker supporting multi-select playlists, inline playlist creation,
 * and automatic fallback to All Downloaded Songs when no playlist is picked in ADD_AND_DOWNLOAD mode.
 */
@Composable
fun PlaylistPickerSheet(
    track: TrackMetadata,
    mode: PlaylistPickerMode,
    playlists: List<ResolvedPlaylist>,
    onCreatePlaylist: (String) -> String?,
    onConfirm: (selectedPlaylists: List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val accent = LocalOpenTunesAccent.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val selectedNames = remember { mutableStateListOf<String>() }
    var showCreateInline by remember { mutableStateOf(false) }
    var newTitle by remember { mutableStateOf("") }
    var createError by remember { mutableStateOf<String?>(null) }

    val existingNames = remember(playlists) { playlists.map { it.name } }

    fun submitCreateInline() {
        val validated = PlaylistCatalogLogic.validatePlaylistTitle(newTitle, existingNames)
        if (validated == null) {
            createError = if (newTitle.trim().isEmpty()) {
                "Enter a playlist name"
            } else {
                "Playlist already exists"
            }
            return
        }
        val createdName = onCreatePlaylist(validated)
        if (createdName != null) {
            if (selectedNames.none { it.equals(createdName, ignoreCase = true) }) {
                selectedNames.add(createdName)
            }
            newTitle = ""
            createError = null
            showCreateInline = false
        } else {
            createError = "Could not create playlist"
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .navigationBarsPadding()
                .padding(bottom = 12.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(DarkCardElevated)
                .border(0.9.dp, PanelBorderStrong, RoundedCornerShape(28.dp))
                .padding(top = 10.dp, bottom = 14.dp)
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.28f))
            )

            Spacer(modifier = Modifier.height(14.dp))

            Column(modifier = Modifier.padding(horizontal = 18.dp)) {
                Text(
                    text = if (mode == PlaylistPickerMode.ADD_AND_DOWNLOAD) {
                        "Add to playlist & download"
                    } else {
                        "Add to playlist"
                    },
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (mode == PlaylistPickerMode.ADD_AND_DOWNLOAD) {
                        "${track.title} — pick playlists, or skip to save to All downloaded songs."
                    } else {
                        "${track.title} — streamable inside selected playlists without downloading."
                    },
                    color = TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Inline + Create new playlist row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = LocalIndication.current,
                        role = Role.Button,
                        onClick = { showCreateInline = !showCreateInline }
                    )
                    .padding(horizontal = 10.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "Create new playlist",
                    color = accent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (showCreateInline) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = newTitle,
                            onValueChange = {
                                newTitle = it
                                createError = null
                            },
                            placeholder = {
                                Text("Playlist name", color = TextTertiary, fontSize = 14.sp)
                            },
                            singleLine = true,
                            isError = createError != null,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = accent,
                                unfocusedBorderColor = PanelBorderSubtle,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                                cursorColor = accent
                            ),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { submitCreateInline() })
                        )
                        Button(
                            onClick = { submitCreateInline() },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = accent,
                                contentColor = OnAccent
                            ),
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text("Create", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                    if (createError != null) {
                        Text(
                            text = createError!!,
                            color = CrimsonAlert,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .height(0.6.dp)
                    .background(HairlineDivider)
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
            ) {
                if (mode == PlaylistPickerMode.ADD_AND_DOWNLOAD) {
                    item(key = "__none_all_songs__") {
                        val noPlaylistSelected = selectedNames.isEmpty()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 52.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = LocalIndication.current,
                                    role = Role.Button,
                                    onClick = { selectedNames.clear() }
                                )
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF1F2737)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = null,
                                    tint = if (noPlaylistSelected) accent else TextSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "None (All Downloaded Songs)",
                                    color = TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Download straight into All songs",
                                    color = TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                            Icon(
                                imageVector = if (noPlaylistSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = null,
                                tint = if (noPlaylistSelected) accent else TextSecondary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                if (playlists.isEmpty() && mode == PlaylistPickerMode.ADD_ONLY) {
                    item(key = "__empty_playlists__") {
                        Text(
                            text = "No playlists yet. Tap Create new playlist above.",
                            color = TextSecondary,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 18.dp)
                        )
                    }
                } else {
                    items(playlists, key = { it.name }) { pl ->
                        val isSelected = selectedNames.any { it.equals(pl.name, ignoreCase = true) }
                        val firstCover = pl.coverUrls.firstOrNull()
                        val coverRequest = remember(firstCover, context) {
                            firstCover?.let { ImageRequest.Builder(context).data(it).size(120).build() }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 54.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = LocalIndication.current,
                                    role = Role.Checkbox,
                                    onClick = {
                                        val existingIdx = selectedNames.indexOfFirst { it.equals(pl.name, ignoreCase = true) }
                                        if (existingIdx >= 0) {
                                            selectedNames.removeAt(existingIdx)
                                        } else {
                                            selectedNames.add(pl.name)
                                        }
                                    }
                                )
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF1E2432)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (coverRequest != null) {
                                    AsyncImage(
                                        model = coverRequest,
                                        contentDescription = null,
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                        contentDescription = null,
                                        tint = TextSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = pl.name,
                                    color = TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (pl.tracks.size == 1) "1 track" else "${pl.tracks.size} tracks",
                                    color = TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                            Icon(
                                imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = if (isSelected) "Selected" else "Not selected",
                                tint = if (isSelected) accent else TextSecondary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = CircleShape,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Cancel", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }

                val canConfirm = mode == PlaylistPickerMode.ADD_AND_DOWNLOAD || selectedNames.isNotEmpty()
                val ctaLabel = when {
                    mode == PlaylistPickerMode.ADD_AND_DOWNLOAD && selectedNames.isEmpty() -> "Download to All Songs"
                    mode == PlaylistPickerMode.ADD_AND_DOWNLOAD -> "Download & Add (${selectedNames.size})"
                    selectedNames.isEmpty() -> "Select Playlist"
                    else -> "Add (${selectedNames.size})"
                }
                Button(
                    onClick = { onConfirm(selectedNames.toList()) },
                    enabled = canConfirm,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = OnAccent
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(ctaLabel, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/**
 * Clean solid dark modal sheet for creating a playlist directly from the Library tab.
 */
@Composable
fun CreatePlaylistSheet(
    existingNames: Collection<String>,
    onCreate: (String) -> Boolean,
    onDismiss: () -> Unit
) {
    val accent = LocalOpenTunesAccent.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var title by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun submit() {
        val validated = PlaylistCatalogLogic.validatePlaylistTitle(title, existingNames)
        if (validated == null) {
            errorMsg = if (title.trim().isEmpty()) "Enter a playlist name" else "A playlist with this name already exists"
            return
        }
        if (onCreate(validated)) {
            onDismiss()
        } else {
            errorMsg = "Could not create playlist"
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .navigationBarsPadding()
                .padding(bottom = 12.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(DarkCardElevated)
                .border(0.9.dp, PanelBorderStrong, RoundedCornerShape(28.dp))
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.28f))
            )

            Text(
                text = "New playlist",
                color = TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )

            OutlinedTextField(
                value = title,
                onValueChange = {
                    title = it
                    errorMsg = null
                },
                placeholder = { Text("Playlist title", color = TextTertiary, fontSize = 14.sp) },
                singleLine = true,
                isError = errorMsg != null,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accent,
                    unfocusedBorderColor = PanelBorderSubtle,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    cursorColor = accent
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() })
            )

            if (errorMsg != null) {
                Text(text = errorMsg!!, color = CrimsonAlert, fontSize = 12.sp)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = CircleShape,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Cancel", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = { submit() },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = OnAccent),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Create playlist", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
