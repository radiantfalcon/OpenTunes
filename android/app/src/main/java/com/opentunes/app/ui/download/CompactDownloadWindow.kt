package com.opentunes.app.ui.download

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.opentunes.app.core.download.DownloadBatchSummary
import com.opentunes.app.core.download.DownloadManager
import com.opentunes.app.core.download.DownloadProgressAggregator
import com.opentunes.app.core.download.DownloadTaskSnapshot
import com.opentunes.app.core.models.DownloadTask
import com.opentunes.app.ui.theme.CrimsonAlert
import com.opentunes.app.ui.theme.DarkPanelSurface
import com.opentunes.app.ui.theme.LocalOpenTunesAccent
import com.opentunes.app.ui.theme.LocalReducedMotion
import com.opentunes.app.ui.theme.PanelBorderStrong
import com.opentunes.app.ui.theme.PanelBorderSubtle
import com.opentunes.app.ui.theme.SignalEmerald
import com.opentunes.app.ui.theme.TabularTelemetryStyle
import com.opentunes.app.ui.theme.TextPrimary
import com.opentunes.app.ui.theme.TextSecondary
import com.opentunes.app.ui.theme.bouncyPress
import kotlinx.coroutines.flow.combine
import kotlin.math.abs

@Composable
fun rememberDownloadBatchSummary(tasks: List<DownloadTask>): DownloadBatchSummary {
    val initialSummary = remember(tasks) {
        if (tasks.isEmpty()) {
            DownloadProgressAggregator.summarize(emptyList())
        } else {
            DownloadProgressAggregator.summarize(
                tasks.map { task ->
                    DownloadTaskSnapshot(
                        id = task.id,
                        title = task.track.title,
                        status = task.status.value,
                        progressPercent = task.progressPercent.value,
                        speedStr = task.speedStr.value,
                        playlistTitle = task.playlistTitle
                    )
                }
            )
        }
    }

    val summary by produceState(
        initialValue = initialSummary,
        key1 = tasks
    ) {
        if (tasks.isEmpty()) {
            value = DownloadProgressAggregator.summarize(emptyList())
            return@produceState
        }

        val perTaskFlows = tasks.map { task ->
            combine(task.status, task.progressPercent, task.speedStr) { status, pct, speed ->
                DownloadTaskSnapshot(
                    id = task.id,
                    title = task.track.title,
                    status = status,
                    progressPercent = pct,
                    speedStr = speed,
                    playlistTitle = task.playlistTitle
                )
            }
        }

        var stickyTaskId: String? = initialSummary.activeTaskId.takeIf { initialSummary.isActive }
        var prevSmoothedSpeedMb = initialSummary.speedMbPerSec

        combine(perTaskFlows) { snapshots ->
            val summarized = DownloadProgressAggregator.summarize(
                tasks = snapshots.toList(),
                preferredActiveTaskId = stickyTaskId,
                previousSmoothedSpeedMb = prevSmoothedSpeedMb
            )
            stickyTaskId = summarized.activeTaskId.takeIf { summarized.isActive }
            prevSmoothedSpeedMb = summarized.speedMbPerSec
            summarized
        }.collect { summarized ->
            value = summarized
        }
    }
    return summary
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CompactDownloadWindow(
    summary: DownloadBatchSummary,
    modifier: Modifier = Modifier
) {
    val accent = LocalOpenTunesAccent.current
    val reducedMotion = LocalReducedMotion.current
    val fontScale = LocalDensity.current.fontScale

    val animatedProgress by animateFloatAsState(
        targetValue = if (summary.isFinished) 1f else summary.overallProgress,
        animationSpec = if (reducedMotion) snap() else spring(dampingRatio = 0.88f, stiffness = 220f),
        label = "BatchDownloadProgress"
    )
    val statusTint = if (summary.isFinished) SignalEmerald else accent

    AnimatedVisibility(
        visible = summary.isVisible,
        modifier = modifier,
        enter = if (reducedMotion) fadeIn(snap()) else expandVertically() + fadeIn(),
        exit = if (reducedMotion) fadeOut(snap()) else shrinkVertically() + fadeOut()
    ) {
        val countText = if (summary.totalCount == 1) {
            "${summary.completedCount} / 1 song"
        } else {
            "${summary.completedCount} / ${summary.totalCount} songs"
        }

        DarkPanelSurface(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(summary.isFinished) {
                    if (!summary.isFinished) return@pointerInput
                    var dragX = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { dragX = 0f },
                        onHorizontalDrag = { _, delta -> dragX += delta },
                        onDragEnd = {
                            if (abs(dragX) > 96f) {
                                DownloadManager.clearCompleted()
                            }
                        }
                    )
                }
                .semantics(mergeDescendants = true) {
                    liveRegion = LiveRegionMode.Polite
                    stateDescription = "${summary.headerLabel}, $countText, ${summary.activeTrackTitle}"
                    if (summary.isFinished) {
                        customActions = listOf(
                            CustomAccessibilityAction("Clear completed downloads") {
                                DownloadManager.clearCompleted()
                                true
                            }
                        )
                    }
                },
            shape = RoundedCornerShape(22.dp),
            tint = statusTint,
            elevated = true,
            borderColor = statusTint.copy(alpha = 0.36f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header row: clear batch status header + song counter
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    maxItemsInEachRow = if (fontScale >= 1.5f) 1 else 2
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .then(if (fontScale < 1.5f) Modifier.weight(1f) else Modifier.fillMaxWidth())
                            .padding(end = if (fontScale < 1.5f) 12.dp else 0.dp)
                    ) {
                        Icon(
                            imageVector = when {
                                summary.isFinished -> Icons.Rounded.CheckCircle
                                summary.isPaused -> Icons.Rounded.Pause
                                else -> Icons.Rounded.Download
                            },
                            contentDescription = null,
                            tint = statusTint,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = summary.headerLabel,
                            color = statusTint,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Text(
                        text = countText,
                        style = TabularTelemetryStyle,
                        color = TextSecondary,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                // Active song title (sticky during active batch)
                if (summary.activeTrackTitle.isNotBlank() && !summary.isFinished) {
                    Text(
                        text = summary.activeTrackTitle,
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // GPU-composited progress bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.22f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = animatedProgress.coerceIn(0f, 1f)
                                transformOrigin = TransformOrigin(0f, 0.5f)
                            }
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        statusTint.copy(alpha = 0.85f),
                                        statusTint
                                    )
                                )
                            )
                    )
                }

                // Controls & live speed / completion action bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val telemetryText = when {
                        summary.isFinished -> "100% completed"
                        summary.isPaused -> "Paused"
                        else -> summary.formattedSpeed
                    }
                    Text(
                        text = telemetryText,
                        style = TabularTelemetryStyle.copy(fontSize = 12.sp),
                        color = if (summary.isActive) statusTint else TextSecondary,
                        maxLines = 1,
                        softWrap = false
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (summary.isActive || summary.isPaused) {
                            val pauseResumeInteraction = remember { MutableInteractionSource() }
                            val pauseLabel = if (summary.isPaused) "Resume" else "Pause"
                            DownloadControlChip(
                                label = pauseLabel,
                                icon = if (summary.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                contentTint = TextPrimary,
                                containerTint = Color(0xFF202838),
                                borderColor = PanelBorderStrong,
                                interactionSource = pauseResumeInteraction,
                                onClick = {
                                    if (summary.isPaused) {
                                        DownloadManager.resumeAll()
                                    } else {
                                        DownloadManager.pauseAll()
                                    }
                                }
                            )

                            val cancelInteraction = remember { MutableInteractionSource() }
                            DownloadControlChip(
                                label = "Cancel",
                                icon = Icons.Rounded.Close,
                                contentTint = CrimsonAlert,
                                containerTint = CrimsonAlert.copy(alpha = 0.14f),
                                borderColor = CrimsonAlert.copy(alpha = 0.35f),
                                interactionSource = cancelInteraction,
                                onClick = { DownloadManager.cancelAll() }
                            )
                        } else {
                            val clearInteraction = remember { MutableInteractionSource() }
                            DownloadControlChip(
                                label = "Clear",
                                icon = Icons.Rounded.DeleteSweep,
                                contentTint = SignalEmerald,
                                containerTint = SignalEmerald.copy(alpha = 0.14f),
                                borderColor = SignalEmerald.copy(alpha = 0.38f),
                                interactionSource = clearInteraction,
                                onClick = { DownloadManager.clearCompleted() }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadControlChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentTint: Color,
    containerTint: Color,
    borderColor: Color,
    interactionSource: MutableInteractionSource,
    onClick: () -> Unit
) {
    DarkPanelSurface(
        modifier = Modifier
            .defaultMinSize(minHeight = 48.dp)
            .bouncyPress(interactionSource, pressedScale = 0.94f)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClickLabel = label,
                onClick = onClick
            ),
        shape = CircleShape,
        tint = containerTint,
        borderColor = borderColor.takeIf { it.alpha > 0f } ?: PanelBorderSubtle
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentTint,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                color = contentTint,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
