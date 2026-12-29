package org.netpractice.app

import java.util.ArrayDeque

/** Match a release to a recent pose sample even if the batter has since swung. */
internal class DeliveryGate {
    private data class Observation(val time: Long, val ready: Boolean)
    class Mark internal constructor(val eventNanos: Long, val releaseNanos: Long?)

    private val history = ArrayDeque<Observation>()
    private val marks = ArrayDeque<Mark>()

    @Synchronized
    fun stanceChanged(timeNanos: Long, ready: Boolean) {
        if (history.peekLast()?.let { timeNanos < it.time } == true) return
        history.addLast(Observation(timeNanos, ready))
        while (history.size > 24) history.removeFirst()
    }

    @Synchronized
    fun inStanceAt(timeNanos: Long): Boolean {
        val observation = history.lastOrNull { it.time <= timeNanos } ?: return false
        return observation.ready && timeNanos - observation.time <= 750 * NANOS_PER_MS
    }

    /** Compare delivery timestamps so a late detector callback doesn't block the next ball. */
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
        return Mark(eventNanos, releaseNanos).also(marks::addLast)
    }

    fun release(mark: Mark) { marks.remove(mark) }
}
