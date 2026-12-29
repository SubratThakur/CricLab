package org.netpractice.app

import kotlin.math.roundToInt

/** Policy shared by the settings list and the live camera. All timings refer to recorded frames. */
internal object CaptureRates {
    val targets = listOf(120, 60, 30)

    fun regularRange(fps: Int, ranges: List<IntRange>, minDurationNs: Long): IntRange? {
        // A few cameras round 29.97/59.94 to nominal 30/60. Zero means no timing information.
        if (minDurationNs > 1_005_000_000L / fps) return null
        return ranges.filter { it.last == fps }.maxByOrNull { it.first }
    }

    // Camera2 dual-output constrained sessions require a fixed high-speed range.
    fun highSpeedRange(fps: Int, ranges: List<IntRange>): IntRange? =
        ranges.firstOrNull { it.first == fps && it.last == fps && fps >= 60 }

    fun historyBytes(fps: Int) = when {
        fps >= 120 -> 24
        fps >= 60 -> 16
        else -> 12
    } * 1024 * 1024
}

/** Count presentation intervals, independent of the preview cadence and codec callback batching. */
internal class EncodedFrameRate {
    private var startUs: Long? = null
    private var intervals = 0
    var fps: Int? = null
        private set

    fun add(timeUs: Long) {
        val start = startUs
        if (start == null) {
            startUs = timeUs
            return
        }
        intervals++
        val elapsedUs = timeUs - start
        if (elapsedUs >= 1_000_000L) {
            fps = (intervals * 1_000_000.0 / elapsedUs).roundToInt()
            startUs = timeUs
            intervals = 0
        }
    }
}
