package com.opentunes.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.opentunes.app.core.models.TrackMetadata
import com.opentunes.app.ui.theme.Glassmorphism
import com.opentunes.app.ui.theme.HairlineDivider
import com.opentunes.app.ui.theme.LocalOpenTunesAccent
import com.opentunes.app.ui.theme.LocalReducedMotion
import com.opentunes.app.ui.theme.OpenTunesMotion
import com.opentunes.app.ui.theme.TabularSubtleStyle
import com.opentunes.app.ui.theme.TextPrimary
import com.opentunes.app.ui.theme.TextSecondary
import com.opentunes.app.ui.theme.TextTertiary
import com.opentunes.app.ui.theme.bouncyPress
import java.util.Locale

fun unifiedRowShape(index: Int, totalCount: Int): Shape {
    return when {
        totalCount <= 1 -> RoundedCornerShape(22.dp)
        index == 0 -> RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
        index == totalCount - 1 -> RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)
        else -> RectangleShape
    }
}

fun formatTrackDuration(seconds: Double): String {
    if (seconds <= 0.0) return ""
    val s = seconds.toInt()
    val m = s / 60
    val remS = s % 60
    return String.format(Locale.US, "%d:%02d", m, remS)
}

@Composable
fun UnifiedSongRow(
    track: TrackMetadata,
    index: Int,
    totalCount: Int,
    isCurrentPlaying: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onMenuClick: () -> Unit,
    modifier: Modifier = Modifier,
    isEditMode: Boolean = false,
    isDragging: Boolean = false,
    dragHandleModifier: Modifier = Modifier,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    trailingExtraContent: (@Composable () -> Unit)? = null
) {
    val accent = LocalOpenTunesAccent.current
    val reducedMotion = LocalReducedMotion.current
    val fontScale = LocalDensity.current.fontScale
    val rowInteraction = remember { MutableInteractionSource() }
    val menuInteraction = remember { MutableInteractionSource() }

    val rowShape = if (isDragging) RoundedCornerShape(18.dp) else unifiedRowShape(index, totalCount)
    val rowBg by animateColorAsState(
        targetValue = when {
            isDragging -> Color(0xE61C2434)
            isCurrentPlaying -> accent.copy(alpha = 0.14f)
            else -> Color(0x0DFFFFFF)
        },
        animationSpec = OpenTunesMotion.specOrSnap(reducedMotion, OpenTunesMotion.AmbientColorSpring),
        label = "UnifiedRowBg"
    )
    val durationLabel = remember(track.durationSeconds) { formatTrackDuration(track.durationSeconds) }

    val accessibilityActions = remember(isEditMode, onMoveUp, onMoveDown) {
        if (!isEditMode) emptyList()
        else buildList {
            if (onMoveUp != null) {
                add(CustomAccessibilityAction("Move up") { onMoveUp(); true })
            }
            if (onMoveDown != null) {
                add(CustomAccessibilityAction("Move down") { onMoveDown(); true })
            }
        }
    }

    val containerModifier = modifier
        .fillMaxWidth()
        .clip(rowShape)
        .background(rowBg, rowShape)
        .then(
            if (isDragging) {
                Modifier.border(1.dp, Glassmorphism.glowBorder(accent, 0.78f), rowShape)
            } else {
                Modifier
            }
        )
        .semantics {
            if (accessibilityActions.isNotEmpty()) {
                customActions = accessibilityActions
            }
        }
        .then(
            if (!isEditMode) {
                Modifier
                    .bouncyPress(rowInteraction, enabled = true, pressedScale = 0.985f)
                    .clickable(
                        interactionSource = rowInteraction,
                        indication = null,
                        role = Role.Button,
                        onClick = onClick
                    )
            } else {
                Modifier
            }
        )

    Column(modifier = containerModifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 68.dp)
                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF1D2230))
                    .border(
                        width = if (isCurrentPlaying) 1.dp else 0.5.dp,
                        color = if (isCurrentPlaying) accent.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp)
                    ),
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

                if (isCurrentPlaying) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.72f)),
                        contentAlignment = Alignment.Center
                    ) {
                        LivingEqualizer(
                            isPlaying = isPlaying,
                            color = accent,
                            maxHeight = 16.dp
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = if (isCurrentPlaying) accent else TextPrimary,
                    fontWeight = if (isCurrentPlaying) FontWeight.SemiBold else FontWeight.Medium,
                    fontSize = 15.sp,
                    maxLines = if (!isEditMode && fontScale >= 1.5f) 2 else 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(3.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = track.primaryArtist,
                        color = TextSecondary,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )

                    if (durationLabel.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = durationLabel,
                            style = TabularSubtleStyle,
                            color = TextTertiary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(4.dp))

            if (!isEditMode && trailingExtraContent != null) {
                trailingExtraContent()
                Spacer(modifier = Modifier.width(4.dp))
            }

            AnimatedContent(
                targetState = isEditMode,
                transitionSpec = {
                    if (reducedMotion) {
                        fadeIn(snap()) togetherWith fadeOut(snap())
                    } else {
                        (scaleIn(OpenTunesMotion.SnappyTapSpring, initialScale = 0.8f) + fadeIn()) togetherWith
                            (scaleOut(targetScale = 0.8f) + fadeOut())
                    }
                },
                label = "TrailingRowControl"
            ) { editing ->
                if (editing) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val upInteraction = remember { MutableInteractionSource() }
                        val downInteraction = remember { MutableInteractionSource() }

                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .bouncyPress(upInteraction, enabled = onMoveUp != null, pressedScale = 0.88f)
                                .clickable(
                                    interactionSource = upInteraction,
                                    indication = null,
                                    enabled = onMoveUp != null,
                                    role = Role.Button,
                                    onClickLabel = "Move ${track.title} up",
                                    onClick = { onMoveUp?.invoke() }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowUp,
                                contentDescription = "Move ${track.title} up",
                                tint = if (onMoveUp != null) TextPrimary else TextSecondary.copy(alpha = 0.36f),
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .bouncyPress(downInteraction, enabled = onMoveDown != null, pressedScale = 0.88f)
                                .clickable(
                                    interactionSource = downInteraction,
                                    indication = null,
                                    enabled = onMoveDown != null,
                                    role = Role.Button,
                                    onClickLabel = "Move ${track.title} down",
                                    onClick = { onMoveDown?.invoke() }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "Move ${track.title} down",
                                tint = if (onMoveDown != null) TextPrimary else TextSecondary.copy(alpha = 0.36f),
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        Box(
                            modifier = dragHandleModifier
                                .size(48.dp)
                                .clip(CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DragHandle,
                                contentDescription = "Reorder ${track.title}",
                                tint = TextSecondary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .bouncyPress(menuInteraction, pressedScale = 0.88f)
                            .clickable(
                                interactionSource = menuInteraction,
                                indication = null,
                                role = Role.Button,
                                onClickLabel = "Track options for ${track.title}",
                                onClick = onMenuClick
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Options for ${track.title}",
                            tint = TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        if (index < totalCount - 1 && !isDragging) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 76.dp, end = 16.dp)
                    .height(0.6.dp)
                    .background(HairlineDivider)
            )
        }
    }
}
