package com.opentunes.app.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.opentunes.app.service.MusicPlayerManager
import com.opentunes.app.ui.theme.AmbientPaletteState
import com.opentunes.app.ui.theme.Glassmorphism
import com.opentunes.app.ui.theme.LiquidGlassSurface
import com.opentunes.app.ui.theme.LocalOpenTunesAccent
import com.opentunes.app.ui.theme.LocalReducedMotion
import com.opentunes.app.ui.theme.OpenTunesMotion
import com.opentunes.app.ui.theme.TextPrimary
import com.opentunes.app.ui.theme.TextSecondary
import com.opentunes.app.ui.theme.bouncyPress
import kotlinx.coroutines.launch
import kotlin.math.abs

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MiniPlayerBar(
    ambientPaletteState: AmbientPaletteState,
    modifier: Modifier = Modifier
) {
    val track by MusicPlayerManager.currentTrack.collectAsState()
    val isPlaying by MusicPlayerManager.isPlaying.collectAsState()

    val currentTrack = track ?: return
    val context = LocalContext.current
    val accent = LocalOpenTunesAccent.current
    val reducedMotion = LocalReducedMotion.current
    val scope = rememberCoroutineScope()

    val swipeOffsetX = remember { Animatable(0f) }
    val capsuleInteraction = remember { MutableInteractionSource() }
    val prevInteraction = remember { MutableInteractionSource() }
    val playInteraction = remember { MutableInteractionSource() }
    val nextInteraction = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        LiquidGlassSurface(
            modifier = Modifier
                .widthIn(max = 540.dp)
                .fillMaxWidth()
                .defaultMinSize(minHeight = 64.dp)
                .graphicsLayer {
                    translationX = swipeOffsetX.value
                }
                .bouncyPress(capsuleInteraction, pressedScale = 0.985f)
                .pointerInput(currentTrack.sourceUrl, reducedMotion) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var totalX = 0f
                        var totalY = 0f
                        var lockedAxis = 0
                        try {
                            val slop = awaitTouchSlopOrCancellation(down.id) { change, over ->
                                if (abs(over.x) > abs(over.y)) {
                                    lockedAxis = 1
                                    totalX = over.x
                                } else {
                                    lockedAxis = 2
                                    totalY = over.y
                                }
                                change.consume()
                            }
                            if (slop != null) {
                                val pointerId = slop.id
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val dragEvent = event.changes.firstOrNull { it.id == pointerId } ?: break
                                    if (!dragEvent.pressed) break
                                    val delta = dragEvent.positionChange()
                                    if (lockedAxis == 1) {
                                        dragEvent.consume()
                                        totalX += delta.x
                                        if (!reducedMotion) {
                                            scope.launch {
                                                swipeOffsetX.snapTo((totalX * 0.45f).coerceIn(-68f, 68f))
                                            }
                                        }
                                    } else if (lockedAxis == 2) {
                                        dragEvent.consume()
                                        totalY += delta.y
                                    }
                                }
                                if (lockedAxis == 1) {
                                    if (totalX < -95f) {
                                        MusicPlayerManager.skipNext()
                                    } else if (totalX > 95f) {
                                        MusicPlayerManager.skipPrevious()
                                    }
                                } else if (lockedAxis == 2 && totalY < -72f) {
                                    MusicPlayerManager.setFullScreenPlayerVisible(true)
                                }
                            }
                        } finally {
                            if (lockedAxis == 1) {
                                scope.launch {
                                    swipeOffsetX.animateTo(0f, OpenTunesMotion.SnappyTapSpring)
                                }
                            }
                        }
                    }
                }
                .semantics {
                    contentDescription = "Now playing ${currentTrack.title} by ${currentTrack.artistStr}. Tap to open player."
                    customActions = listOf(
                        CustomAccessibilityAction("Previous track") {
                            MusicPlayerManager.skipPrevious()
                            true
                        },
                        CustomAccessibilityAction("Next track") {
                            MusicPlayerManager.skipNext()
                            true
                        }
                    )
                }
                .clickable(
                    interactionSource = capsuleInteraction,
                    indication = null,
                    role = Role.Button,
                    onClickLabel = "Expand full player",
                    onClick = { MusicPlayerManager.setFullScreenPlayerVisible(true) }
                ),
            shape = CircleShape,
            tint = accent,
            tintState = ambientPaletteState.primaryState,
            elevated = true,
            shadowElevation = 22.dp,
            borderBrush = remember(accent) { Glassmorphism.applePerimeterRim(tint = accent, elevated = true) }
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                MiniPlayerProgressOverlay(
                    accent = accent,
                    reducedMotion = reducedMotion,
                    modifier = Modifier.matchParentSize()
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 64.dp)
                        .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    AnimatedContent(
                        targetState = currentTrack,
                        transitionSpec = {
                            if (reducedMotion) {
                                fadeIn(snap()) togetherWith fadeOut(snap())
                            } else {
                                fadeIn() togetherWith fadeOut()
                            }
                        },
                        modifier = Modifier.weight(1f),
                        label = "MiniPlayerTrackTransition"
                    ) { activeTrack ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF1F2635))
                                    .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                if (!activeTrack.coverUrl.isNullOrBlank()) {
                                    val coverRequest = remember(activeTrack.coverUrl, context) {
                                        ImageRequest.Builder(context)
                                            .data(activeTrack.coverUrl)
                                            .size(144)
                                            .build()
                                    }
                                    AsyncImage(
                                        model = coverRequest,
                                        contentDescription = "${activeTrack.title} artwork",
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.MusicNote,
                                        contentDescription = null,
                                        tint = TextSecondary,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(10.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeTrack.title,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = if (isPlaying && !reducedMotion) {
                                        Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                                    } else {
                                        Modifier
                                    }
                                )
                                Text(
                                    text = activeTrack.artistStr,
                                    color = TextSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .bouncyPress(prevInteraction, pressedScale = 0.88f)
                                .clickable(
                                    interactionSource = prevInteraction,
                                    indication = null,
                                    role = Role.Button,
                                    onClickLabel = "Previous track",
                                    onClick = { MusicPlayerManager.skipPrevious() }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipPrevious,
                                contentDescription = "Previous track",
                                tint = TextPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }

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
                                    onClick = { MusicPlayerManager.togglePlayPause() }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(accent.copy(alpha = 0.24f))
                                    .border(0.8.dp, accent.copy(alpha = 0.48f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                AnimatedContent(
                                    targetState = isPlaying,
                                    transitionSpec = {
                                        if (reducedMotion) {
                                            fadeIn(snap()) togetherWith fadeOut(snap())
                                        } else {
                                            (scaleIn(OpenTunesMotion.SnappyTapSpring, initialScale = 0.72f) + fadeIn()) togetherWith
                                                (scaleOut(targetScale = 0.72f) + fadeOut())
                                        }
                                    },
                                    label = "MiniPlayerPlayPauseIcon"
                                ) { playing ->
                                    Icon(
                                        imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = if (playing) "Pause" else "Play",
                                        tint = TextPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .bouncyPress(nextInteraction, pressedScale = 0.88f)
                                .clickable(
                                    interactionSource = nextInteraction,
                                    indication = null,
                                    role = Role.Button,
                                    onClickLabel = "Next track",
                                    onClick = { MusicPlayerManager.skipNext() }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipNext,
                                contentDescription = "Next track",
                                tint = TextPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Leaf Draw-phase progress track isolated from outer MiniPlayerBar recompositions.
 */
@Composable
private fun MiniPlayerProgressOverlay(
    accent: Color,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val position by MusicPlayerManager.currentPosition.collectAsState()
    val duration by MusicPlayerManager.duration.collectAsState()
    val rawProgress = if (duration > 0L) (position.toFloat() / duration.toFloat()).coerceIn(0f, 1f) else 0f
    val animatedProgress by animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = if (reducedMotion) snap() else spring(dampingRatio = 0.9f, stiffness = 200f),
        label = "MiniPlayerProgressLeaf"
    )

    Box(
        modifier = modifier.drawBehind {
            val insetX = 28.dp.toPx()
            val trackY = size.height - 2.dp.toPx()
            val usableWidth = (size.width - insetX * 2f).coerceAtLeast(0f)
            if (usableWidth > 0f) {
                drawLine(
                    color = Color.White.copy(alpha = 0.36f),
                    start = Offset(insetX, trackY),
                    end = Offset(insetX + usableWidth, trackY),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
                val activeEnd = insetX + usableWidth * animatedProgress
                if (animatedProgress > 0.002f) {
                    drawLine(
                        color = accent.copy(alpha = 0.32f),
                        start = Offset(insetX, trackY),
                        end = Offset(activeEnd, trackY),
                        strokeWidth = 4.5.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = accent,
                        start = Offset(insetX, trackY),
                        end = Offset(activeEnd, trackY),
                        strokeWidth = 2.2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    )
}
