package org.netpractice.app

import java.io.File

/** Replay one sequence of normalized, letterboxed MoveNet poses at different sampling offsets. */
fun main(args: Array<String>) {
    val frames = File(args[0]).useLines { lines ->
        lines.map { line ->
            val values = line.trim().split(" ")
            require(values.size == 52) { "Expected milliseconds and 17 x/y/confidence triples" }
            PoseFrame(values[0].toLong(), values.drop(1).map(String::toFloat).chunked(3).map {
                Joint(it[0], it[1], it[2])
            })
        }.toList()
    }
    require(frames.isNotEmpty() && frames.zipWithNext().all { (a,b) -> a.timeMs <= b.timeMs })
    val recorded = args.getOrNull(1) == "--recorded"
    val interval = if (recorded) 0 else args.getOrNull(1)?.toInt() ?: 125
    require(recorded || interval in 25..1000)
    // Preserve the historical schedule for the original benchmark. With recorded
    // cadence, replay every observation and estimate the same midpoint as StanceMonitor.
    val tolerance = if (recorded) 1000L else 500L
    val markers = args.drop(2).map(String::toLong)
    require(markers.zipWithNext().all { (a,b) -> b - a > 2 * tolerance }) { "Overlapping reference windows" }
    for (offset in 0 until maxOf(1,interval) step 25) {
        val matcher = StanceMatcher(true)
        val triggers = mutableListOf<Long>()
        var next = if (recorded) 1500L else 3000L + offset
        var lastGuard: Long? = null
        var previous = -1L
        for (frame in frames) {
            if (frame.timeMs < next) continue
            next += interval
            if (matcher.update(frame, frame.timeMs)) lastGuard = frame.timeMs
            if (matcher.swung) {
                if (!recorded) triggers.add(frame.timeMs)
                else lastGuard?.let { triggers.add((maxOf(it, previous) + frame.timeMs) / 2) }
            }
            previous = frame.timeMs
        }
        val remaining = triggers.toMutableList()
        val misses = markers.filterNot { marker ->
            val index = remaining.indexOfFirst { it in (marker-tolerance)..(marker+tolerance) }
            if (index >= 0) remaining.removeAt(index)
            index >= 0
        }
        val hits = markers.size - misses.size
        val score = if (markers.isEmpty()) "" else " hits=$hits/${markers.size} unpaired=$remaining" +
            if (recorded) " missed_ms=$misses" else ""
        println("offset_ms=$offset trigger_ms=$triggers$score")
    }
}
