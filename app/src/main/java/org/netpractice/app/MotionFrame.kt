package org.netpractice.app

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Image-space cues only. Neither ankle loading nor mechanical power is observable here. */
internal data class MotionFrame(
    val timeMs: Long, val hipPosition: HipPosition?, val swingPercent: Int?
)

internal enum class HipPosition(val chartPosition: Int, val description: String) {
    IMAGE_LEFT(20, "Toward the left of the picture"),
    CENTER(50, "Centered between feet"),
    IMAGE_RIGHT(80, "Toward the right of the picture"),
}

private fun hipPosition(frames: List<PoseFrame>, positions: List<PelvisPosition?>, i: Int): HipPosition? {
    val current = positions[i] ?: return null
    val neighbors = listOf(i - 1, i + 1).filter { index ->
        index in frames.indices && abs(frames[index].timeMs - frames[i].timeMs) <= 110
    }.mapNotNull { positions[it] }
    if (neighbors.isEmpty() || neighbors.any {
        it.torso / current.torso !in .75..1.33 || it.leg / current.leg !in .75..1.33 ||
            abs(it.ankleSpan - current.ankleSpan) > current.leg * .30 ||
            abs(it.offset - current.offset) > current.torso * .21
    }) return null
    val offsets = (neighbors + current).map { it.offset / it.ankleSpan }.sorted()
    val fraction = (offsets[(offsets.size - 1) / 2] + offsets[offsets.size / 2]) / 2
    return when {
        fraction < -.20 -> HipPosition.IMAGE_LEFT
        fraction > .20 -> HipPosition.IMAGE_RIGHT
        else -> HipPosition.CENTER
    }
}

// Measure the hands relative to the shoulder midpoint to suppress camera and body translation.
private data class Hands(val x: Float, val y: Float, val torso: Float)
private fun PoseFrame.hands(aspect: Float): Hands? {
    val a = visibleJoint(5,.30f) ?: return null
    val b = visibleJoint(6,.30f) ?: return null
    val l = visibleJoint(9,.18f) ?: return null
    val r = visibleJoint(10,.18f) ?: return null
    val torso = ((visibleJoint(11,.30f) ?: return null).y + (visibleJoint(12,.30f) ?: return null).y - a.y - b.y) / 2
    if (l.confidence+r.confidence < .5f || torso < .035f || hypot((l.x - r.x) * aspect, l.y - r.y) > torso) return null
    return Hands((l.x + r.x - a.x - b.x) * aspect / 2, (l.y + r.y - a.y - b.y) / 2, torso)
}

internal fun motionFrames(poses: List<PoseFrame>, aspect: Float): List<MotionFrame> {
    if (aspect !in .025f..40f) return emptyList()
    val frames = poses.filter { it.timeMs >= 0 && it.joints.size == 17 }.distinctBy { it.timeMs }.sortedBy { it.timeMs }
    val hands = frames.map { it.hands(aspect) }
    val hips = frames.map { it.pelvisPosition(aspect.toDouble()) }
    // Span several high-rate frames to limit keypoint jitter. Never cross a missing wrist.
    val speeds = frames.mapIndexed { i, frame ->
        if (hands[i] == null) return@mapIndexed null
        var start = i
        var end = i
        while (start > 0 && frame.timeMs - frames[start].timeMs < 32 &&
            frame.timeMs - frames[start-1].timeMs <= 100 && hands[start-1] != null) start--
        while (end < frames.lastIndex && frames[end].timeMs - frame.timeMs < 32 &&
            frames[end+1].timeMs - frame.timeMs <= 100 && hands[end+1] != null) end++
        val dt = frames[end].timeMs - frames[start].timeMs
        if (dt !in 30L..200L) return@mapIndexed null
        val a = checkNotNull(hands[start])
        val b = checkNotNull(hands[end])
        if (maxOf(a.torso,b.torso) > 1.5f * minOf(a.torso,b.torso)) return@mapIndexed null
        (hypot(b.x-a.x,b.y-a.y) * 2000 / (a.torso+b.torso) / dt).takeIf { it in 0f..30f }
    }
    val valid = speeds.filterNotNull()
    val peak = valid.maxOrNull()?.takeIf { valid.size >= 3 && valid.count { it >= 1f } >= 2 }
    return frames.mapIndexed { i, pose ->
        val swing = if (peak == null) null else speeds[i]?.let { (100 * it / peak).roundToInt() }
        MotionFrame(pose.timeMs, hipPosition(frames, hips, i), swing)
    }
}
