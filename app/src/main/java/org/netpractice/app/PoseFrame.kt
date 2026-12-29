package org.netpractice.app

/** COCO keypoints in upright, normalized image coordinates. */
internal data class Joint(val x: Float, val y: Float, val confidence: Float)
internal data class PoseFrame(val timeMs: Long, val joints: List<Joint>)

/** Side-on stride with one planted foot, torso lean and both gloves extending together.
 * Compare image-ordered feet because the pose model may swap left/right in profile. */
internal fun forwardStride(guard: PoseFrame, reach: PoseFrame, aspect: Float): Boolean {
    if (guard.joints.size != 17 || reach.joints.size != 17 || aspect !in .025f..40f) return false
    fun PoseFrame.points(i: Int, min: Float) = joints.slice(i..i+1).filter {
        it.confidence in min..1f && it.x in 0f..1f && it.y in 0f..1f
    }
    val feet = guard.points(15,.28f).sortedBy { it.x }
    val after = reach.points(15,.28f).sortedBy { it.x }
    val hips = guard.points(11,.32f)
    val end = reach.points(11,.32f)
    val shoulders = reach.points(5,.30f)
    val hands = reach.points(9,.15f)
    if (listOf(feet,after,hips,end,shoulders,hands).any { it.size != 2 }) return false
    if (hands.none { it.confidence >= .30f }) return false
    val leg = (feet.sumOf { it.y.toDouble() } - hips.sumOf { it.y.toDouble() }) / 2
    if (leg < .07) return false
    val scale = aspect / leg
    val dx = (end.sumOf { it.x.toDouble() } - hips.sumOf { it.x.toDouble() }) * scale / 2
    if (kotlin.math.abs(dx) !in .22..1.15) return false
    val front = if (dx > 0) 1 else 0
    val sign = if (front == 1) 1 else -1
    val back = 1-front
    val base = (feet[1].x - feet[0].x) * scale
    if (base !in .2..1.15 || (after[front].x-feet[front].x)*scale*sign < .42 ||
        kotlin.math.abs(after[back].x-feet[back].x)*scale > .34 ||
        feet.indices.any { kotlin.math.abs(after[it].y-feet[it].y) > leg*.32 }) return false
    val hip = (end[0].x+end[1].x)/2
    return shoulders.sumOf { (it.x-hip)*scale*sign } > .23 &&
        hands.all { (it.x-hip)*scale*sign > .28 && it.y < end[0].y+leg*.2 } &&
        kotlin.math.hypot((hands[0].x-hands[1].x)*scale,(hands[0].y-hands[1].y)/leg) < .52
}
