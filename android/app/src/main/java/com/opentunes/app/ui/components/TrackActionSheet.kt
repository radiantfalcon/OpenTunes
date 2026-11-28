package com.opentunes.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlaylistRemove
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.opentunes.app.core.library.LibraryRepository
import com.opentunes.app.core.models.TrackMetadata
import com.opentunes.app.service.MusicPlayerManager
import com.opentunes.app.ui.theme.CrimsonAlert
import com.opentunes.app.ui.theme.GlassSurfaceElevated
import com.opentunes.app.ui.theme.Glassmorphism
import com.opentunes.app.ui.theme.HairlineDivider
import com.opentunes.app.ui.theme.LocalOpenTunesAccent
import com.opentunes.app.ui.theme.LocalReducedMotion
import com.opentunes.app.ui.theme.TextPrimary
import com.opentunes.app.ui.theme.TextSecondary
import com.opentunes.app.ui.theme.bouncyPress
import kotlinx.coroutines.launch
import java.io.File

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
    val isLocalFile = remember(track.sourceUrl) {
        val src = track.sourceUrl
        !src.isNullOrBlank() && File(src).exists()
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
                .background(GlassSurfaceElevated)
                .border(
                    width = 1.dp,
                    brush = Glassmorphism.specularBorder(0.42f, 0.10f),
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

            // 1. Play next
            ActionSheetRow(
                icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                label = "Play next",
                tint = accent,
                enabled = !isProcessingDelete,
                onClick = {
                    MusicPlayerManager.resolveAndPlayNext(context, track)
                    onDismiss()
                }
            )

            // 2. Add to queue
            ActionSheetRow(
                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                label = "Add to queue",
                tint = TextPrimary,
                enabled = !isProcessingDelete,
                onClick = {
                    MusicPlayerManager.resolveAndAddToQueue(context, track)
                    onDismiss()
                }
            )

            // 3. Remove from playlist (shown strictly when inside a playlist context)
            if (!playlistName.isNullOrBlank()) {
                ActionSheetRow(
                    icon = Icons.Rounded.PlaylistRemove,
                    label = "Remove from playlist",
                    tint = TextPrimary,
                    enabled = !isProcessingDelete,
                    onClick = {
                        scope.launch {
                            val removed = LibraryRepository.removeTrackFromPlaylist(playlistName, track)
                            if (removed) {
                                onPlaylistMutated?.invoke()
                                LiquidFeedbackManager.show("Removed from $playlistName", FeedbackTone.INFO)
                            } else {
                                LiquidFeedbackManager.show("Could not remove track", FeedbackTone.DESTRUCTIVE)
                            }
                            onDismiss()
                        }
                    }
                )
            }

            // 4. Delete with fast non-intrusive inline confirmation
            if (allowDelete && isLocalFile) {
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
                                text = "Delete file permanently?",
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
                                                    val deleted = LibraryRepository.deleteTrack(track)
                                                    if (deleted) {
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

@Composable
private fun ActionSheetRow(
    icon: ImageVector,
    label: String,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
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
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = label,
            color = if (tint == CrimsonAlert) CrimsonAlert else TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
