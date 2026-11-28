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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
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
import com.opentunes.app.ui.theme.Glassmorphism
import com.opentunes.app.ui.theme.LiquidGlassSurface
import com.opentunes.app.ui.theme.LocalOpenTunesAccent
import com.opentunes.app.ui.theme.LocalReducedMotion
import com.opentunes.app.ui.theme.SignalEmerald
import com.opentunes.app.ui.theme.TabularTelemetryStyle
import com.opentunes.app.ui.theme.TextPrimary
import com.opentunes.app.ui.theme.TextSecondary
import com.opentunes.app.ui.theme.bouncyPress
import kotlinx.coroutines.flow.combine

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
                        speedStr = task.speedStr.value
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
                    speedStr = speed
                )
            }
        }

        combine(perTaskFlows) { snapshots ->
            DownloadProgressAggregator.summarize(snapshots.toList())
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
        targetValue = summary.overallProgress,
        animationSpec = if (reducedMotion) snap() else spring(dampingRatio = 0.88f, stiffness = 200f),
        label = "BatchDownloadProgress"
    )
    val barTint = if (!summary.isActive && summary.completedCount == summary.totalCount && summary.totalCount > 0) {
        SignalEmerald
    } else {
        accent
    }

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

        LiquidGlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(summary.isActive) {
                    if (summary.isActive) return@pointerInput
                    var dragX = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { dragX = 0f },
                        onHorizontalDrag = { _, delta -> dragX += delta },
                        onDragEnd = {
                            if (kotlin.math.abs(dragX) > 96f) {
                                DownloadManager.clearCompleted()
                            }
                        }
                    )
                }
                .semantics(mergeDescendants = true) {
                    liveRegion = LiveRegionMode.Polite
                    stateDescription = "$countText, ${summary.activeTrackTitle}, ${summary.formattedSpeed}"
                    if (!summary.isActive) {
                        customActions = listOf(
                            CustomAccessibilityAction("Clear completed downloads") {
                                DownloadManager.clearCompleted()
                                true
                            }
                        )
                    }
                },
            shape = RoundedCornerShape(22.dp),
            tint = barTint,
            elevated = true,
            shadowElevation = 14.dp,
            borderBrush = Glassmorphism.glowBorder(barTint, alpha = 0.45f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Row 1: Currently downloading song name + Total song count (wraps on large font scales)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    maxItemsInEachRow = if (fontScale >= 1.5f) 1 else 2
                ) {
                    Text(
                        text = summary.activeTrackTitle.ifBlank { "Preparing download" },
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .then(if (fontScale < 1.5f) Modifier.weight(1f) else Modifier.fillMaxWidth())
                            .padding(end = if (fontScale < 1.5f) 12.dp else 0.dp)
                    )

                    Text(
                        text = countText,
                        style = TabularTelemetryStyle,
                        color = TextSecondary,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                // Row 2: Overall batch progress bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.40f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(animatedProgress.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        barTint.copy(alpha = 0.85f),
                                        barTint
                                    )
                                )
                            )
                    )
                }

                // Row 3: Live download speed (tabular-nums) + accessible clear action once batch finishes
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!summary.isActive) {
                        val clearInteraction = remember { MutableInteractionSource() }
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .bouncyPress(clearInteraction, pressedScale = 0.88f)
                                .clickable(
                                    interactionSource = clearInteraction,
                                    indication = null,
                                    role = Role.Button,
                                    onClickLabel = "Clear completed downloads",
                                    onClick = { DownloadManager.clearCompleted() }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear completed downloads",
                                tint = TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                    } else {
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(
                        text = summary.formattedSpeed,
                        style = TabularTelemetryStyle.copy(fontSize = 12.sp),
                        color = barTint,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}
