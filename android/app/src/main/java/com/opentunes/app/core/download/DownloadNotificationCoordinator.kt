package com.opentunes.app.core.download

data class NotificationDecision(
    val summary: DownloadBatchSummary,
    val activeTaskId: String,
    val isUrgentTransition: Boolean
)

/**
 * Coordinates persistent download notifications around a single pinned task title and throttled
 * cadence so concurrent downloads never flicker song names or spam the notification shade.
 */
class DownloadNotificationCoordinator(
    private val minUpdateIntervalMs: Long = 650L
) {
    private var stickyTaskId: String? = null
    private var prevSmoothedSpeedMb: Double = 0.0
    private var lastEmittedAtMs: Long = -1L
    private var lastEmittedActiveId: String = ""
    private var lastEmittedCompletedCount: Int = -1
    private var lastEmittedTotalCount: Int = -1
    private var lastEmittedHeader: String = ""
    private var lastEmittedPaused: Boolean = false
    private var lastEmittedFinished: Boolean = false

    fun evaluate(
        snapshots: List<DownloadTaskSnapshot>,
        nowMs: Long = System.currentTimeMillis()
    ): NotificationDecision? {
        val summary = DownloadProgressAggregator.summarize(
            tasks = snapshots,
            preferredActiveTaskId = stickyTaskId,
            previousSmoothedSpeedMb = prevSmoothedSpeedMb
        )

        stickyTaskId = summary.activeTaskId.takeIf { summary.isActive }
        prevSmoothedSpeedMb = summary.speedMbPerSec

        if (!summary.isVisible) {
            resetTracking()
            return null
        }

        val urgent = lastEmittedAtMs < 0L ||
            summary.activeTaskId != lastEmittedActiveId ||
            summary.completedCount != lastEmittedCompletedCount ||
            summary.totalCount != lastEmittedTotalCount ||
            summary.headerLabel != lastEmittedHeader ||
            summary.isPaused != lastEmittedPaused ||
            summary.isFinished != lastEmittedFinished

        val withinThrottle = lastEmittedAtMs >= 0L && (nowMs - lastEmittedAtMs) < minUpdateIntervalMs
        if (!urgent && withinThrottle) {
            return null
        }

        lastEmittedAtMs = nowMs
        lastEmittedActiveId = summary.activeTaskId
        lastEmittedCompletedCount = summary.completedCount
        lastEmittedTotalCount = summary.totalCount
        lastEmittedHeader = summary.headerLabel
        lastEmittedPaused = summary.isPaused
        lastEmittedFinished = summary.isFinished

        return NotificationDecision(
            summary = summary,
            activeTaskId = summary.activeTaskId,
            isUrgentTransition = urgent
        )
    }

    fun reset() {
        stickyTaskId = null
        prevSmoothedSpeedMb = 0.0
        resetTracking()
    }

    private fun resetTracking() {
        lastEmittedAtMs = -1L
        lastEmittedActiveId = ""
        lastEmittedCompletedCount = -1
        lastEmittedTotalCount = -1
        lastEmittedHeader = ""
        lastEmittedPaused = false
        lastEmittedFinished = false
    }
}
