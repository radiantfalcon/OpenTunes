package com.opentunes.app.core.youtube

import android.os.SystemClock
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * High-resolution click-to-audio latency tracer measuring T0..T4 stages per track tap.
 */
object StreamLatencyTracer {
    private const val TAG = "StreamLatency"
    private val attemptSeq = AtomicLong(0L)

    private class TraceAttempt(
        val id: Long,
        val trackTitle: String,
        val t0Nanos: Long
    ) {
        val loggedT1 = AtomicBoolean(false)
        val loggedT2 = AtomicBoolean(false)
        val loggedT3 = AtomicBoolean(false)
        val loggedT4 = AtomicBoolean(false)
        @Volatile
        var resolvedUrl: String? = null
    }

    private val currentAttempt = AtomicReference<TraceAttempt?>(null)

    fun markT0Click(title: String) {
        val attempt = TraceAttempt(
            id = attemptSeq.incrementAndGet(),
            trackTitle = title,
            t0Nanos = SystemClock.elapsedRealtimeNanos()
        )
        currentAttempt.set(attempt)
        Log.i(TAG, "T0_CLICK track=\"$title\" +0ms")
    }

    fun markT1EngineDispatch(trackTitle: String) {
        val attempt = currentAttempt.get() ?: return
        if (!attempt.loggedT1.compareAndSet(false, true)) return
        val dt = elapsedMs(attempt)
        Log.i(TAG, "T1_ENGINE_DISPATCH track=\"$trackTitle\" +${dt}ms")
    }

    fun markT2StreamResolved(trackTitle: String, detail: String, streamUrl: String? = null) {
        val attempt = currentAttempt.get() ?: return
        if (!streamUrl.isNullOrBlank()) {
            attempt.resolvedUrl = streamUrl
        }
        if (!attempt.loggedT2.compareAndSet(false, true)) return
        val dt = elapsedMs(attempt)
        Log.i(TAG, "T2_URL_RESOLVED track=\"$trackTitle\" +${dt}ms ($detail)")
    }

    fun markT3FirstByte(url: String, bytes: Int) {
        val attempt = currentAttempt.get() ?: return
        if (!url.contains("googlevideo.com") && !url.startsWith("http")) return
        val expected = attempt.resolvedUrl
        if (!expected.isNullOrBlank() && expected != url) return
        if (!attempt.loggedT3.compareAndSet(false, true)) return
        val dt = elapsedMs(attempt)
        Log.i(TAG, "T3_FIRST_BYTE track=\"${attempt.trackTitle}\" +${dt}ms (bytes=$bytes)")
    }

    fun markT4FirstAudibleFrame(reason: String) {
        val attempt = currentAttempt.get() ?: return
        if (!attempt.loggedT4.compareAndSet(false, true)) return
        val dt = elapsedMs(attempt)
        Log.i(TAG, "T4_AUDIBLE_READY track=\"${attempt.trackTitle}\" +${dt}ms ($reason)")
    }

    private fun elapsedMs(attempt: TraceAttempt): Long {
        if (attempt.t0Nanos <= 0L) return -1L
        return (SystemClock.elapsedRealtimeNanos() - attempt.t0Nanos) / 1_000_000L
    }
}
