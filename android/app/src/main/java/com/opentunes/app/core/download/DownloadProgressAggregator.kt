package com.opentunes.app.core.download

import com.opentunes.app.core.models.TrackStatus
import java.util.Locale

data class DownloadTaskSnapshot(
    val id: String,
    val title: String,
    val status: TrackStatus,
    val progressPercent: Float,
    val speedStr: String
)

data class DownloadBatchSummary(
    val completedCount: Int,
    val totalCount: Int,
    val overallProgress: Float,
    val activeTrackTitle: String,
    val formattedSpeed: String,
    val isActive: Boolean,
    val isVisible: Boolean
)

object DownloadProgressAggregator {
    private val ACTIVE_STATUSES = setOf(
        TrackStatus.QUEUED,
        TrackStatus.MATCHING,
        TrackStatus.DOWNLOADING,
        TrackStatus.CONVERTING,
        TrackStatus.TAGGING
    )

    private val PENDING_OR_ACTIVE = ACTIVE_STATUSES + TrackStatus.PAUSED

    fun summarize(tasks: List<DownloadTaskSnapshot>): DownloadBatchSummary {
        val visibleTasks = tasks.filter { it.status != TrackStatus.CANCELLED }
        if (visibleTasks.isEmpty()) {
            return DownloadBatchSummary(
                completedCount = 0,
                totalCount = 0,
                overallProgress = 0f,
                activeTrackTitle = "",
                formattedSpeed = "0.0 MB/s",
                isActive = false,
                isVisible = false
            )
        }

        val completedCount = visibleTasks.count {
            it.status == TrackStatus.COMPLETED || it.status == TrackStatus.SKIPPED
        }
        val totalCount = visibleTasks.size
        val isActive = visibleTasks.any { it.status in ACTIVE_STATUSES }

        var progressSum = 0f
        var speedSumMb = 0.0

        for (task in visibleTasks) {
            progressSum += when (task.status) {
                TrackStatus.COMPLETED, TrackStatus.SKIPPED -> 1f
                TrackStatus.DOWNLOADING -> (task.progressPercent.coerceIn(0f, 100f) / 100f) * 0.90f
                TrackStatus.CONVERTING, TrackStatus.TAGGING -> 0.94f
                TrackStatus.MATCHING -> 0.05f
                TrackStatus.QUEUED, TrackStatus.PAUSED -> (task.progressPercent.coerceIn(0f, 100f) / 100f) * 0.90f
                TrackStatus.FAILED, TrackStatus.CANCELLED -> 0f
            }
            if (task.status == TrackStatus.DOWNLOADING) {
                speedSumMb += parseSpeedMbPerSec(task.speedStr)
            }
        }

        val overallProgress = (progressSum / totalCount.toFloat()).coerceIn(0f, 1f)

        val activeTask = visibleTasks.firstOrNull { it.status == TrackStatus.DOWNLOADING }
            ?: visibleTasks.firstOrNull { it.status == TrackStatus.CONVERTING || it.status == TrackStatus.TAGGING }
            ?: visibleTasks.firstOrNull { it.status == TrackStatus.MATCHING }
            ?: visibleTasks.firstOrNull { it.status in PENDING_OR_ACTIVE }
            ?: visibleTasks.lastOrNull { it.status == TrackStatus.COMPLETED || it.status == TrackStatus.SKIPPED }
            ?: visibleTasks.last()

        val formattedSpeed = String.format(Locale.US, "%.1f MB/s", speedSumMb.coerceAtLeast(0.0))

        return DownloadBatchSummary(
            completedCount = completedCount,
            totalCount = totalCount,
            overallProgress = overallProgress,
            activeTrackTitle = activeTask.title,
            formattedSpeed = formattedSpeed,
            isActive = isActive,
            isVisible = true
        )
    }

    fun parseSpeedMbPerSec(speedStr: String): Double {
        val clean = speedStr.trim().replace(',', '.').uppercase(Locale.US)
        if (clean.isEmpty()) return 0.0
        val match = Regex("([0-9]+(?:\\.[0-9]+)?)").find(clean) ?: return 0.0
        val value = match.groupValues[1].toDoubleOrNull() ?: return 0.0
        return when {
            clean.contains("GB/S") -> value * 1024.0
            clean.contains("MB/S") -> value
            clean.contains("KB/S") -> value / 1024.0
            clean.contains("B/S") -> value / (1024.0 * 1024.0)
            else -> value
        }
    }
}
