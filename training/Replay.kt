package org.netpractice.app

import java.io.File

/** Standalone benchmark. Feed poses from replay.py, without network access or a device. */
fun main(args: Array<String>) {
    println("split,source,marker_ms,reference,pose_label")
    File(args.single()).useLines { lines ->
        var frames = mutableListOf<PoseFrame>()
        for (line in lines) {
            if (line.startsWith("@")) {
                val (split, source, time, label) = line.drop(1).split(" ")
                val marker = time.toLong()
                require(frames.any { kotlin.math.abs(it.timeMs - marker) <= 100 }) { "Missing frames for $source" }
                // Mirror the decoder: keep dense review poses and sample coaching at 60 ms.
                val review = frames.filter { it.timeMs in maxOf(0, marker - 1200)..marker + 800 }
                    .sortedBy { it.timeMs }.distinctBy { it.timeMs }.take(255)
                val coaching = mutableListOf<PoseFrame>()
                for (pose in review) {
                    if (coaching.isEmpty() || pose.timeMs - coaching.last().timeMs >= 60) coaching.add(pose)
                }
                val report = analyzeTechnique(coaching, ClipAnalysis(), null, marker, reviewPoses = review)
                println("$split,$source,$time,$label,${report.posePattern ?: "abstain"}")
            } else if (line == "-") {
                frames = mutableListOf()
            } else {
                val row = line.split(" ")
                require(row.size == 52)
                frames += PoseFrame(row[0].toLong(), row.drop(1).map(String::toFloat).chunked(3).map {
                    Joint(it[0], it[1], it[2])
                })
            }
        }
    }
}
