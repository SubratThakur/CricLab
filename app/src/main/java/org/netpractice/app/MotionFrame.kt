package org.netpractice.app

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Image-space cues only. Neither ankle loading nor mechanical power is observable here. */
internal data class MotionFrame(
    val timeMs: Long, val leftPercent: Int?, val swingPercent: Int?, val pose: PoseFrame
)

private fun PoseFrame.visible(index: Int, threshold: Float = .4f) = joints[index].takeIf {
    it.confidence in threshold..1f && it.x in 0f..1f && it.y in 0f..1f
}

private fun PoseFrame.balance(aspect: Float): Int? {
    val left = visible(15) ?: return null
    val right = visible(16) ?: return null
    val hipL = visible(11) ?: return null
    val hipR = visible(12) ?: return null
    val leg = (left.y + right.y - hipL.y - hipR.y) / 2
    val base = left.x - right.x
    if (leg < .04f || abs(base) * aspect < leg * .25f || abs(left.y - right.y) > leg * .3f) return null
    val fraction = ((hipL.x + hipR.x) / 2 - right.x) / base
    if (fraction !in 0f..1f) return null
    return (fraction * 100).roundToInt()
}

// Measure the hands relative to the shoulder midpoint to suppress camera and body translation.
private data class Hands(val x: Float, val y: Float, val torso: Float)
private fun PoseFrame.hands(aspect: Float): Hands? {
    val a = visible(5,.30f) ?: return null
    val b = visible(6,.30f) ?: return null
    val l = visible(9,.18f) ?: return null
    val r = visible(10,.18f) ?: return null
    val torso = ((visible(11,.30f) ?: return null).y + (visible(12,.30f) ?: return null).y - a.y - b.y) / 2
    if (l.confidence+r.confidence < .5f || torso < .035f || hypot((l.x - r.x) * aspect, l.y - r.y) > torso) return null
    return Hands((l.x + r.x - a.x - b.x) * aspect / 2, (l.y + r.y - a.y - b.y) / 2, torso)
}

internal fun motionFrames(poses: List<PoseFrame>, aspect: Float): List<MotionFrame> {
    if (!aspect.isFinite() || aspect <= 0) return emptyList()
    val frames = poses.filter { it.timeMs >= 0 && it.joints.size == 17 }.distinctBy { it.timeMs }.sortedBy { it.timeMs }
    val hands = frames.map { it.hands(aspect) }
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
        MotionFrame(pose.timeMs, pose.balance(aspect), swing, pose)
    }
}
