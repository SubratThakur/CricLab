package org.netpractice.app

/** COCO keypoints in upright, normalized image coordinates. */
internal data class Joint(val x: Float, val y: Float, val confidence: Float)
internal data class PoseFrame(val timeMs: Long, val joints: List<Joint>)

internal fun PoseFrame.visibleJoint(index: Int, threshold: Float): Joint? = joints.getOrNull(index)?.takeIf {
    it.confidence in threshold..1f && it.x in 0f..1f && it.y in 0f..1f
}

internal data class PelvisPosition(
    val offset: Double, val ankleSpan: Double, val torso: Double, val leg: Double
)

/** Take the midpoint of two hips and two ankles, independently of COCO side labels. */
internal fun PoseFrame.pelvisPosition(aspect: Double): PelvisPosition? {
    val a = visibleJoint(15, .48f) ?: return null
    val b = visibleJoint(16, .48f) ?: return null
    val h1 = visibleJoint(11, .46f) ?: return null
    val h2 = visibleJoint(12, .46f) ?: return null
    val s1 = visibleJoint(5, .40f) ?: return null
    val s2 = visibleJoint(6, .40f) ?: return null
    val hipY = (h1.y + h2.y) / 2.0
    val torso = hipY - (s1.y + s2.y) / 2.0
    val leg = (a.y + b.y) / 2.0 - hipY
    val span = kotlin.math.abs(a.x - b.x) * aspect
    val offset = (h1.x + h2.x - a.x - b.x) * aspect / 2.0
    if (torso < .025 || leg / torso !in .55..3.5 || minOf(a.y,b.y) <= maxOf(h1.y,h2.y) ||
        kotlin.math.abs(a.y-b.y) > leg * .38 || span < leg * .24 ||
        span > leg * 2.2 || kotlin.math.abs(offset) > leg * .95) return null
    return PelvisPosition(offset, span, torso, leg)
}

/** Draw a joint only when a nearby frame supports its location. Never fill a missing joint. */
internal fun overlayPose(frames: List<PoseFrame>, timeMs: Long, aspect: Double): PoseFrame? {
    val index = frames.indexOfLast { it.timeMs in (timeMs - 90)..timeMs }
    val frame = frames.getOrNull(index) ?: return null
    fun torso(pose: PoseFrame): Double? {
        val shoulders = (5..6).mapNotNull { pose.visibleJoint(it, .45f) }
        val hips = (11..12).mapNotNull { pose.visibleJoint(it, .45f) }
        if (shoulders.isEmpty() || hips.isEmpty()) return null
        return (hips.map { it.y }.average() - shoulders.map { it.y }.average()).takeIf { it >= .025 }
    }
    val scale = torso(frame) ?: return null
    val neighbors = listOfNotNull(frames.getOrNull(index - 1), frames.getOrNull(index + 1)).filter {
        kotlin.math.abs(frame.timeMs - it.timeMs) in 1L..115L &&
            torso(it)?.let { length -> length / scale in .65..1.5 } == true
    }
    if (neighbors.isEmpty()) return null
    val supported = frame.joints.mapIndexed { i, joint ->
        val point = frame.visibleJoint(i, .48f)
        val consistent = point != null && neighbors.any { neighbor ->
            val other = neighbor.visibleJoint(i, .44f) ?: return@any false
            val tolerance = if (i in 7..10) .85 else .40
            kotlin.math.hypot((point.x - other.x) * aspect, (point.y - other.y).toDouble()) <= scale * tolerance
        }
        if (consistent) joint else joint.copy(confidence = 0f)
    }
    return PoseFrame(frame.timeMs, supported)
}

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

internal data class BatterCrop(val left: Int, val top: Int, val side: Int)

internal fun batterCrop(poses: List<PoseFrame>, marker: Long, width: Int, height: Int, detail: Boolean = false): BatterCrop? {
    val centers = poses.mapNotNull { pose ->
        if (pose.timeMs - marker !in -900L..500L) return@mapNotNull null
        val hips = (11..12).mapNotNull { pose.visibleJoint(it, .35f) }
        val shoulders = (5..6).mapNotNull { pose.visibleJoint(it, .35f) }
        if (hips.isEmpty() || shoulders.isEmpty()) return@mapNotNull null
        val x = hips.map { it.x }.average()
        val y = hips.map { it.y }.average()
        val torso = y - shoulders.map { it.y }.average()
        if (torso !in .025.. .16 || x !in .18.. .82) return@mapNotNull null
        Triple(x, y, torso)
    }
    if (centers.size < 10) return null
    fun median(component: (Triple<Double,Double,Double>) -> Double) =
        centers.map(component).sorted()[centers.size/2]
    val x = median { it.first }
    val y = median { it.second }
    val torso = median { it.third }
    if (centers.count { kotlin.math.abs(it.first-x)*width < torso*height &&
            kotlin.math.abs(it.second-y) < torso && it.third/torso in .55..1.65 } < centers.size * .65) return null
    // Zoom a second time only for tiny, stable subjects. Otherwise return
    // to the uncropped view so extended wrists can re-enter the frame.
    if (detail && torso >= .04) return null
    val floor = if (detail) .26 else .38
    val side = (torso*height*6.5).toInt().coerceAtLeast(maxOf(96, (height*floor).toInt()))
    if (side >= maxOf(width,height)*.92) return null
    return BatterCrop((x*width - side*.5).toInt(), (y*height - side*.51).toInt(), side)
}

// Keep dense samples at the event, plus representative context inside the
// existing one-byte pose-count format. Full inference is independent of this budget.
internal fun reviewWindow(poses: List<PoseFrame>, event: Long): List<PoseFrame> {
    if (poses.size <= 255) return poses
    val core = poses.filter { it.timeMs - event in -850L..700L }
        .sortedBy { kotlin.math.abs(it.timeMs-event) }.take(200)
    val times = core.mapTo(mutableSetOf()) { it.timeMs }
    val rest = poses.filter { it.timeMs !in times }
    val count = minOf(255-core.size, rest.size)
    val context = List(count) { rest[it*(rest.size-1)/(count-1).coerceAtLeast(1)] }
    return (core + context).sortedBy { it.timeMs }
}
