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
    val interval = args.getOrNull(1)?.toInt() ?: 125
    require(interval in 25..1000)
    // Optional visual markers in milliseconds, one-to-one matching within half a second.
    val markers = args.drop(2).map(String::toLong)
    require(markers.zipWithNext().all { (a,b) -> b - a > 1000 }) { "Overlapping reference windows" }
    for (offset in 0 until interval step 25) {
        val matcher = StanceMatcher(true)
        val triggers = mutableListOf<Long>()
        var next = 3000L + offset
        for (frame in frames) {
            if (frame.timeMs < next) continue
            next += interval
            matcher.update(frame, frame.timeMs)
            if (matcher.swung) triggers.add(frame.timeMs)
        }
        val remaining = triggers.toMutableList()
        val hits = markers.count { marker ->
            val index = remaining.indexOfFirst { it in (marker-500)..(marker+500) }
            if (index >= 0) remaining.removeAt(index)
            index >= 0
        }
        val score = if (markers.isEmpty()) "" else " hits=$hits/${markers.size} unpaired=$remaining"
        println("offset_ms=$offset trigger_ms=$triggers$score")
    }
}
