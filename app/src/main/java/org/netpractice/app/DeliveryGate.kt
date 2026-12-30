package org.netpractice.app

import java.util.ArrayDeque

/** Match a release to a recent pose sample even if the batter has since swung. */
internal class DeliveryGate {
    private data class Observation(val time: Long, val ready: Boolean)
    class Mark internal constructor(val eventNanos: Long, val releaseNanos: Long?, val leadInUs: Long)

    private val history = ArrayDeque<Observation>()
    private val marks = ArrayDeque<Mark>()

    @Synchronized
    fun stanceChanged(timeNanos: Long, ready: Boolean) {
        if (history.peekLast()?.let { timeNanos < it.time } == true) return
        history.addLast(Observation(timeNanos, ready))
        // Five seconds of pose samples plus room for a delayed trigger at ~16 Hz.
        while (history.size > 128) history.removeFirst()
    }

    @Synchronized
    fun inStanceAt(timeNanos: Long): Boolean {
        val observation = history.lastOrNull { it.time <= timeNanos } ?: return false
        return observation.ready && timeNanos - observation.time <= 750 * NANOS_PER_MS
    }

    // A brief glove occlusion can split one stance into several ready intervals.
    // Bridge them only for framing, after the strict release check has succeeded.
    private fun leadInUs(eventNanos: Long, releaseNanos: Long?): Long {
        if (releaseNanos == null) return ClipTiming.LEAD_US
        val previousBall = marks.maxOfOrNull { it.eventNanos } ?: Long.MIN_VALUE
        var start: Long = releaseNanos
        val observations = history.descendingIterator()
        while (observations.hasNext()) {
            val sample = observations.next()
            if (sample.time > releaseNanos) continue
            if (sample.time <= previousBall || start - sample.time > 1_250 * NANOS_PER_MS) break
            if (sample.ready) start = sample.time
        }
        // Include half a second of settling before the first confirmed guard.
        return ((eventNanos - start) / 1_000L + 500_000L)
            .coerceIn(ClipTiming.LEAD_US, ClipTiming.MAX_LEAD_US)
    }

    /** Compare delivery timestamps so a late detector callback doesn't block the next ball. */
    @Synchronized
    fun reserve(nowNanos: Long, eventNanos: Long, releaseNanos: Long?): Mark? {
        if (releaseNanos != null && !inStanceAt(releaseNanos)) return null
        marks.removeAll { nowNanos - it.eventNanos > 6_000 * NANOS_PER_MS }
        if (marks.any { earlier ->
                val priorRelease = earlier.releaseNanos
                when {
                    priorRelease != null && releaseNanos != null ->
                        kotlin.math.abs(priorRelease - releaseNanos) < 250 * NANOS_PER_MS
                    // A backup tap and a volume key can be dispatched hundreds of ms apart.
                    else -> kotlin.math.abs(earlier.eventNanos - eventNanos) < 1_250 * NANOS_PER_MS
                }
            }) return null
        return Mark(eventNanos, releaseNanos, leadInUs(eventNanos, releaseNanos)).also(marks::addLast)
    }

    @Synchronized
    fun release(mark: Mark) { marks.remove(mark) }
}
