package org.netpractice.app

import kotlin.math.abs
import kotlin.math.hypot

/** Learns a personal reference from stable, visible joints at the crease. */
internal class StanceMatcher(private val detectSwing: Boolean = false) {
    private data class Pose(val joints: List<Joint>, val hip: Joint, val scale: Double)
    private data class Sample(val timeMs: Long, val pose: Pose)
    private data class Motion(val x: Double, val y: Double) {
        val length: Double get() = hypot(x, y)
    }

    private val stroke = CompactStroke()
    private val crouched = CrouchedStroke()
    private val block = PlantedBlock()
    private var lastSwing: Long? = null
    private val lift = PairedLift()
    private val sweep = HandSweep()
    private var reference: Pose? = null
    private var candidate: Pose? = null
    private var consecutive = 0
    private var lastSampleMs: Long? = null
    private var lastMatchMs: Long = 0
    private var strideGuard: Sample? = null
    private var lastReady: Sample? = null
    private var lastVisible: Sample? = null

    var swung = false
        private set

    val learned: Boolean get() = reference != null

    fun update(frame: PoseFrame?, timeMs: Long): Boolean {
        swung = false
        val previous = lastSampleMs
        if (previous != null && timeMs <= previous) return false
        lastSampleMs = timeMs
        if (previous != null && timeMs - previous > MAX_FRAME_GAP_MS) {
            candidate = null
            consecutive = 0
            lastReady = null
            lastVisible = null
            strideGuard = null
            lift.clear()
            sweep.clear()
            stroke.clear()
            crouched.clear()
            block.clear()
        }
        if (!detectSwing) return updateGuard(frame, timeMs)
        val sinceSwing = lastSwing?.let { timeMs - it } ?: Long.MAX_VALUE
        // Keep sampling while the previous clip is saving. Rebuild the guard from
        // fresh poses after the initial follow-through, before a new mark is allowed.
        if (sinceSwing < 500L) return false
        val specialized = stroke.update(frame, timeMs) || crouched.update(frame, timeMs) ||
            lift.update(frame, timeMs) || sweep.update(frame, timeMs) || block.update(frame, timeMs)
        val guard = !specialized && updateGuard(frame, timeMs)
        if (!specialized && !swung)
            return guard || stroke.ready || crouched.ready || lift.ready || sweep.ready || block.ready
        // Consume a second gesture inside the same follow-through without extending
        // the lockout or carrying its armed detectors into the next delivery.
        swung = sinceSwing >= 1_250L
        if (swung) lastSwing = timeMs
        candidate = null
        consecutive = 0
        lastVisible = null
        stroke.clear()
        crouched.clear()
        block.clear()
        lift.clear()
        sweep.clear()
        lastReady = null
        strideGuard = null
        return false
    }

    private fun updateGuard(frame: PoseFrame?, timeMs: Long): Boolean {
        val current = frame?.let(::describe)
        if (current == null) {
            candidate = null
            consecutive = 0
            return false
        }
        val priorVisible = lastVisible
        if (detectSwing && hasWrist(current.joints, .26f)) lastVisible = Sample(timeMs, current)

        val baseline = reference
        val newScaleAtCrease = baseline != null && timeMs - lastMatchMs >= RELEARN_MS &&
            current.scale / baseline.scale !in .67..1.50 &&
            abs(current.hip.x - baseline.hip.x) <= maxOf(current.scale, baseline.scale) * .55
        if (baseline == null || newScaleAtCrease) {
            val prior = candidate
            if (detectSwing && !canSetGuard(current)) {
                candidate = null
                consecutive = 0
                return false
            }
            if (prior == null || !matches(prior, current, if (detectSwing) .27 else .22)) {
                candidate = current
                consecutive = 1
                return false
            }
            consecutive++
            if (consecutive < LEARN_FRAMES) return false
            reference = current
            candidate = null
            lastMatchMs = timeMs
            if (detectSwing) {
                lastReady = Sample(timeMs, current)
                strideGuard = lastReady
            }
            return true
        }

        if (candidate != null) consecutive = 0
        candidate = null
        if (matches(baseline, current, .36)) {
            consecutive = minOf(consecutive + 1, READY_FRAMES)
            lastMatchMs = timeMs
        } else {
            consecutive = 0
        }
        val ready = consecutive >= READY_FRAMES
        if (detectSwing) {
            if (ready) {
                lastReady = Sample(timeMs, current)
                if ((15..16).all { visible(current.joints[it], .28f) }) strideGuard = lastReady
            } else {
                val guard = strideGuard
                if (guard != null && timeMs - guard.timeMs in 125L..1500L &&
                    forwardStride(PoseFrame(guard.timeMs,guard.pose.joints),frame,1f)) {
                    lastReady = null
                    strideGuard = null
                    lift.clear()
                    swung = true
                    return false
                }
                val before = lastReady
                if (before != null) {
                    if (timeMs - before.timeMs > MAX_SWING_GAP_MS || !sameBatter(before.pose, current, 1.55)) {
                        lastReady = null
                    } else if (priorVisible != null && timeMs - priorVisible.timeMs <= MAX_MOTION_GAP_MS &&
                        swingMotion(before, priorVisible.pose, current, timeMs)) {
                        lastReady = null
                        strideGuard = null
                        lift.clear()
                        swung = true
                    }
                }
            }
        }
        return ready
    }

    private fun describe(frame: PoseFrame): Pose? {
        val joints = frame.joints
        if (joints.size != 17) return null
        val shoulders = midpoint(joints[5], joints[6]) ?: return null
        val hips = midpoint(joints[11], joints[12]) ?: return null
        if (!detectSwing) {
            // Machine calibration retains a full visible leg before accepting a release.
            val visibleLeg = visible(joints[13]) && visible(joints[15]) ||
                visible(joints[14]) && visible(joints[16])
            if (!visibleLeg || !hasWrist(joints)) return null
            if (COMPARE_JOINTS.count { visible(joints[it]) } < 7) return null
        } else {
            // A side-on pose can show only two torso points and a single leg.
            val torsoPoints = TORSO_JOINTS.count { visible(joints[it]) }
            val legPoints = (13..16).count { visible(joints[it]) }
            if (torsoPoints < 3 && legPoints < 2) return null
        }
        val scale = distance(shoulders, hips)
        // Stay scale-relative once the crop has enough model pixels to separate shoulders and hips.
        val torsoHeight = hips.y - shoulders.y
        if (scale !in MIN_TORSO..0.45 || torsoHeight < MIN_TORSO || torsoHeight < scale * .40) return null
        if (!frame.hasLowerBody(hips.y, torsoHeight, .35f)) return null
        return Pose(joints, hips, scale)
    }

    private fun canSetGuard(pose: Pose): Boolean = (9..10).any { index ->
        val wrist = pose.joints[index]
        visible(wrist, .30f) && abs(wrist.x - pose.hip.x) <= pose.scale * 1.35 &&
            (wrist.y - pose.hip.y) / pose.scale in -.95..1.0
    }

    private fun hasWrist(joints: List<Joint>, confidence: Float = .35f): Boolean =
        visible(joints[9], confidence) || visible(joints[10], confidence)

    private fun matches(expected: Pose, actual: Pose, tolerance: Double): Boolean {
        if (distance(expected.hip, actual.hip) > expected.scale * tolerance) return false
        if (abs(expected.scale - actual.scale) > expected.scale * tolerance) return false
        val shared = COMPARE_JOINTS.filter {
            val confidence = if (detectSwing && it in 9..10) .30f else .35f
            visible(expected.joints[it], confidence) && visible(actual.joints[it], confidence)
        }
        val stanceJoints = if (detectSwing) 13..16 else 15..16
        val minimumJoints = if (detectSwing) 5 else 6
        val usableWrist = if (detectSwing) hasWrist(actual.joints, .30f) else shared.any { it in 9..10 }
        if (shared.size < minimumJoints || !usableWrist ||
            shared.none { it in stanceJoints }) return false
        var errors = 0.0
        for (index in shared) {
            val first = expected.joints[index]
            val second = actual.joints[index]
            val dx = (first.x - expected.hip.x) / expected.scale - (second.x - actual.hip.x) / actual.scale
            val dy = (first.y - expected.hip.y) / expected.scale - (second.y - actual.hip.y) / actual.scale
            val error = hypot(dx, dy)
            if ((index in 9..10 || index in stanceJoints) && error > tolerance * 1.7) return false
            errors += error
        }
        return errors / shared.size <= tolerance
    }

    private fun sameBatter(first: Pose, second: Pose, shift: Double = .85): Boolean =
        distance(first.hip, second.hip) <= first.scale * shift &&
            second.scale / first.scale in .65..1.40

    private fun motion(first: Pose, second: Pose, index: Int, confidence: Float = .35f): Motion? {
        val start = first.joints[index]
        val end = second.joints[index]
        if (!visible(start, confidence) || !visible(end, confidence)) return null
        return Motion(
            ((end.x - second.hip.x) - (start.x - first.hip.x)) / first.scale,
            ((end.y - second.hip.y) - (start.y - first.hip.y)) / first.scale,
        )
    }

    private fun swingMotion(sample: Sample, previous: Pose, current: Pose, timeMs: Long): Boolean {
        val guard = sample.pose
        if (!sameBatter(previous, current)) return false
        if (steppingSwing(guard, previous, current)) return true
        if (timeMs - sample.timeMs > MAX_FRAME_GAP_MS || !sameBatter(guard, current)) return false
        val left = motion(guard, current, 9)
        val right = motion(guard, current, 10)
        if (left != null && right != null) {
            // A swing moves both hands in roughly the same direction. Vertical bat lifts are common.
            if (left.length < .28 || right.length < .28 ||
                left.x * right.x + left.y * right.y <= 0.0) return false
            return (9..10).any { index ->
                val fromGuard = if (index == 9) left else right
                val recent = motion(previous, current, index) ?: return@any false
                recent.length >= .33 &&
                    (abs(fromGuard.x) >= .65 || abs(fromGuard.x) >= .35 && abs(fromGuard.y) >= .8)
            }
        }

        // From a side-on view, the visible wrist must travel with its elbow.
        val wrist = if (left != null) 9 else if (right != null) 10 else return false
        val full = motion(guard, current, wrist, .45f) ?: return false
        val recent = motion(previous, current, wrist, .45f) ?: return false
        val elbow = motion(previous, current, wrist - 2) ?: return false
        return abs(full.x) >= .7 && abs(recent.x) >= .4 && abs(elbow.x) >= .22 &&
            recent.x * elbow.x > 0.0
    }

    private fun steppingSwing(guard: Pose, previous: Pose, current: Pose): Boolean {
        // A drive can move the hips out of guard. Keep the rear foot as an anchor until contact.
        val stepped = distance(guard.hip, current.hip) >= guard.scale * .55
        val anchored = (15..16).any { index ->
            val start = guard.joints[index]
            val end = previous.joints[index]
            visible(start) && visible(end) && distance(start, end) <= guard.scale * .25
        }
        if (!stepped || !anchored || distance(current.joints[9], current.joints[10]) > current.scale * .55) {
            return false
        }
        val left = motion(guard, current, 9, .27f) ?: return false
        val right = motion(guard, current, 10, .27f) ?: return false
        if (abs(left.x) < .55 || abs(right.x) < .55 || left.x * right.x <= 0.0) return false
        return (9..10).any { index ->
            val recent = motion(previous, current, index, .26f) ?: return@any false
            abs(recent.x) >= .35 && recent.x * left.x > 0.0
        }
    }

    private fun midpoint(first: Joint, second: Joint): Joint? = when {
        visible(first) && visible(second) ->
            Joint((first.x + second.x) / 2f, (first.y + second.y) / 2f, minOf(first.confidence, second.confidence))
        visible(first) -> first
        visible(second) -> second
        else -> null
    }

    private fun visible(joint: Joint, confidence: Float = .35f): Boolean =
        joint.confidence in confidence..1f && joint.x in 0f..1f && joint.y in 0f..1f

    private fun distance(first: Joint, second: Joint): Double =
        hypot((first.x - second.x).toDouble(), (first.y - second.y).toDouble())

    private companion object {
        val COMPARE_JOINTS = (5..16).toList()
        val TORSO_JOINTS = listOf(5, 6, 11, 12)
        const val LEARN_FRAMES = 3
        const val READY_FRAMES = 2
        const val MAX_FRAME_GAP_MS = 750L
        const val MAX_SWING_GAP_MS = 1_100L
        const val MAX_MOTION_GAP_MS = 550L
        const val RELEARN_MS = 1_600L
    }
}

/** A distant batter's gloves can overlap. Require a sequence of stable low hands
 * and a rapid paired lift with either lateral travel or a rising torso. */
private class PairedLift {
    private data class Sample(val t: Long, val x: Float, val y: Float, val scale: Float,
                              val handX: Float, val handY: Float)
    private val guard = java.util.ArrayDeque<Sample>()
    private var armed: Sample? = null
    var ready = false
        private set

    fun clear() { guard.clear(); armed = null; ready = false }

    fun update(frame: PoseFrame?, now: Long): Boolean {
        ready = false
        val j = frame?.joints ?: return false
        if (j.size != 17) return false
        fun valid(i: Int, threshold: Float) = j[i].confidence in threshold..1f &&
            j[i].x in 0f..1f && j[i].y in 0f..1f
        if (!listOf(5,6,9,10,11,12).all { valid(it,.15f) } ||
            j[9].confidence + j[10].confidence < .4f) return false
        val x = (j[11].x+j[12].x)/2
        val y = (j[11].y+j[12].y)/2
        val scale = y-(j[5].y+j[6].y)/2
        if (scale.toDouble() !in MIN_TORSO.. .32) return false
        val hx = (j[9].x+j[10].x)/2-x
        val hy = (j[9].y+j[10].y)/2-y
        val start = armed
        if (start != null) {
            if (now-start.t > 700 || hypot(x-start.x,y-start.y) > start.scale*.9f) clear()
            else if (scale/start.scale in .8f..1.95f && hy < -.68f*scale &&
                hypot(j[9].x-j[10].x,j[9].y-j[10].y) < scale*.7f &&
                start.handY-hy > .72f*start.scale &&
                (abs(hx-start.handX) > .55f*start.scale ||
                    (start.y-y > .32f*start.scale && hy < -scale))) {
                clear()
                return true
            }
        }
        if (hy/scale !in -.28f.. .45f || abs(hx)>scale*.75f ||
            !listOf(5,6,11,12).all { valid(it,.27f) } || !frame.hasLowerBody(y, scale, .30f)) return false
        while (guard.isNotEmpty() && now-guard.first.t > 600) guard.removeFirst()
        if (guard.any { abs(it.handX-hx) > .55f*scale }) guard.clear()
        if (guard.any { hypot(x-it.x,y-it.y) > .4f*scale || it.scale/scale !in .70f..1.45f }) guard.clear()
        val sample = Sample(now,x,y,scale,hx,hy)
        guard.addLast(sample)
        if (guard.size >= 3 && now-guard.first.t >= 200) {
            armed = sample
            ready = true
        }
        return false
    }
}

/** A cross-bat stroke can start at chest height. Require a steady side guard
 * followed by both gloves travelling across a stationary torso. */
private class HandSweep {
    private data class Hold(val t: Long, val x: Float, val y: Float, val scale: Float, val offset: Float)
    private var hold: Hold? = null
    private var armed: Hold? = null
    var ready = false
        private set

    fun clear() { hold = null; armed = null; ready = false }

    fun update(frame: PoseFrame?, now: Long): Boolean {
        ready = false
        val j = frame?.joints ?: return false
        if (j.size != 17) return false
        fun valid(i: Int, threshold: Float) = j[i].confidence in threshold..1f &&
            j[i].x in 0f..1f && j[i].y in 0f..1f
        if (!listOf(5,6,11,12).all { valid(it,.24f) } ||
            !valid(9,.17f) || !valid(10,.17f) || j[9].confidence+j[10].confidence < .46f) return false
        val x = (j[11].x+j[12].x)/2
        val y = (j[11].y+j[12].y)/2
        val scale = y-(j[5].y+j[6].y)/2
        if (scale.toDouble() !in MIN_TORSO.. .32 || !frame.hasLowerBody(y, scale, .30f)) return false
        val offset = ((j[9].x+j[10].x)/2-x)/scale
        val height = (y-(j[9].y+j[10].y)/2)/scale
        val separation = hypot(j[9].x-j[10].x,j[9].y-j[10].y)/scale
        fun stable(start: Hold) = hypot(x-start.x,y-start.y) < .55f*start.scale &&
            scale/start.scale in .70f..1.45f
        val start = armed
        if (start != null && now-start.t <= 625 && stable(start) && offset*start.offset < 0 &&
            abs(offset) > .41f && abs(start.offset-offset) >= 1.0f &&
            height in .20f..1.25f && separation <= .55f && j[9].confidence+j[10].confidence >= .54f) return true
        if (abs(offset) !in .35f..1.2f || height !in .08f..1.15f || separation > .70f) return false
        val prior = hold
        val current = Hold(now,x,y,scale,offset)
        hold = current
        if (prior != null && now-prior.t in 85..375 && stable(prior) && abs(prior.offset-offset) < .40f) {
            armed = current
            ready = true
        }
        return false
    }
}

private const val MIN_TORSO = .030

private fun PoseFrame.hasLowerBody(hipY: Float, torsoHeight: Float, confidence: Float): Boolean =
    (13..16).any { index -> visibleJoint(index, confidence)?.let { it.y - hipY >= torsoHeight * .20f } == true }

/** A crouched batter can start with both hands well below the hips. Use the
 * full torso length, since vertical shoulder-to-hip distance changes abruptly
 * as the player straightens. Require sustained, coordinated arm motion. */
private class CrouchedStroke {
    private data class Sample(
        val time: Long, val x: Float, val y: Float, val scale: Float,
        val lean: Float, val hands: Float, val elbows: Float, val wristX: Float, val elbowX: Float,
    )
    private val guard = java.util.ArrayDeque<Sample>()
    private var rise: Sample? = null
    var ready = false
        private set

    fun clear() { guard.clear(); rise = null; ready = false }

    fun update(frame: PoseFrame?, time: Long): Boolean {
        ready = false
        while (guard.isNotEmpty() && time - guard.first.time > 1_100) guard.removeFirst()
        val j = frame?.joints ?: return false
        if (j.size != 17 || !listOf(5, 6, 11, 12).all { frame.visibleJoint(it, .21f) != null } ||
            !(7..10).all { frame.visibleJoint(it, .13f) != null } ||
            j[7].confidence + j[8].confidence < .43f || j[9].confidence + j[10].confidence < .30f) return false
        val x = (j[11].x + j[12].x) / 2
        val y = (j[11].y + j[12].y) / 2
        val dx = (j[5].x + j[6].x) / 2 - x
        val dy = y - (j[5].y + j[6].y) / 2
        val scale = hypot(dx, dy)
        if (dy < .03f || scale !in .045f.. .32f || !frame.hasLowerBody(y, dy, .28f)) return false
        val hands = y - (j[9].y + j[10].y) / 2
        val elbows = y - (j[7].y + j[8].y) / 2
        val span = hypot(j[9].x - j[10].x, j[9].y - j[10].y)
        val wristX = (j[9].x + j[10].x) / 2 - x
        val elbowX = (j[7].x + j[8].x) / 2 - x
        val sample = Sample(time, x, y, scale, dx / scale, hands, elbows, wristX, elbowX)
        val anchor = guard.elementAtOrNull(guard.size / 2)
        if (anchor != null && guard.size >= 3 && guard.last.time - guard.first.time >= 180 &&
            time - guard.last.time <= 700 && scale / anchor.scale in .68f..1.85f &&
            hypot(x - anchor.x, y - anchor.y) < anchor.scale * 1.1f) {
            val high = span < .80f * scale && hands > .40f * scale && elbows > .52f * scale &&
                hands - anchor.hands > .68f * anchor.scale && elbows - anchor.elbows > .35f * anchor.scale &&
                (abs(sample.lean - anchor.lean) > .20f || abs(y - anchor.y) > .25f * anchor.scale)
            // In a checked block the gloves meet in front of the leaning torso,
            // then stop near belt height. Look for the same extension on two frames.
            val checked = span < .27f * scale && hands > .02f * scale && elbows > .25f * scale &&
                hands - anchor.hands > .30f * anchor.scale && elbows - anchor.elbows > .10f * anchor.scale &&
                scale > 1.18f * anchor.scale && sample.lean * anchor.lean > 0 &&
                abs(y - anchor.y) < .42f * anchor.scale
            val across = span < .38f * scale && abs(wristX) < .20f * scale &&
                abs(wristX - anchor.wristX) > .35f * anchor.scale &&
                abs(elbowX - anchor.elbowX) > .25f * anchor.scale &&
                (wristX - anchor.wristX) * (elbowX - anchor.elbowX) > 0 &&
                abs(sample.lean - anchor.lean) > .20f && elbows > .24f * scale
            // A low sweep extends away from the hips as the batter drops onto a knee.
            val reaching = y - anchor.y > .30f * anchor.scale && abs(wristX) > 1.1f * scale &&
                span < .80f * scale && abs(wristX - anchor.wristX) > .55f * anchor.scale &&
                abs(elbowX - anchor.elbowX) > .30f * anchor.scale && elbowX * wristX > 0
            if (high || checked || across || reaching) {
                val prior = rise
                val kneeDown = (13..14).any { frame.visibleJoint(it, .25f)?.let { knee ->
                    abs(y - knee.y) < .36f * scale
                } == true }
                if ((!reaching || kneeDown) && prior != null && time - prior.time in 45..250 &&
                    hypot(x - prior.x, y - prior.y) < .60f * prior.scale) return true
                rise = sample
                return false
            }
            // Do not overwrite a settled guard with the first frame of extension.
            if (scale > 1.3f * anchor.scale || hypot(x - anchor.x, y - anchor.y) > .40f * anchor.scale) return false
        }
        val head = frame.visibleJoint(0, .25f) ?: return false
        if (abs(sample.lean) !in .30f.. .85f || (head.x - x) * dx <= 0 ||
            abs(head.x - x) < .55f * scale || y - head.y < .60f * scale ||
            hands / scale !in -.65f.. .05f || elbows / scale !in -.20f.. .45f ||
            abs(wristX) > scale || span > .70f * scale || j[9].confidence + j[10].confidence < .40f) return false
        if (guard.any { hypot(it.x - x, it.y - y) > .42f * scale || scale / it.scale !in .67f..1.50f ||
                it.lean * dx <= 0 } || guard.isNotEmpty() && time - guard.last.time > 350) clear()
        guard.addLast(sample)
        ready = guard.size >= 3 && time - guard.first.time >= 180
        return false
    }
}

/**
 * A side-on block can finish below the waist. Compare the head, torso and
 * gloved hands relative to the hips, so a pan does not look like a stroke.
 * A low guard must persist before two separate frames of coordinated motion.
 */
private class CompactStroke {
    private data class Sample(val t: Long, val x: Float, val y: Float, val scale: Float,
                              val lean: Float, val gloves: Float, val lift: Float, val elbow: Float)
    private val guard = java.util.ArrayDeque<Sample>()
    private var motion: Sample? = null
    var ready = false
        private set
    fun clear() { guard.clear(); motion = null; ready = false }

    fun update(frame: PoseFrame?, now: Long): Boolean {
        ready = false
        while (guard.isNotEmpty() && now - guard.first.t > 950) guard.removeFirst()
        val j = frame?.joints ?: return false
        if (j.size != 17 || !listOf(5,6,11,12).all { frame.visibleJoint(it,.22f) != null } ||
            !listOf(9,10).all { frame.visibleJoint(it,.14f) != null } ||
            j[9].confidence+j[10].confidence < .40f || frame.visibleJoint(0,.21f)==null ||
            (7..8).none { frame.visibleJoint(it,.26f)!=null }) return false
        val x = (j[11].x+j[12].x)*.5f
        val y = (j[11].y+j[12].y)*.5f
        val sx = (j[5].x+j[6].x)*.5f-x
        val sy = y-(j[5].y+j[6].y)*.5f
        val scale = hypot(sx,sy)
        if (sy < .03f || scale !in .045f.. .32f || !frame.hasLowerBody(y,sy,.28f)) return false
        val hx = (j[9].x+j[10].x)*.5f-x
        val hy = y-(j[9].y+j[10].y)*.5f
        val elbow = (j[7].x+j[8].x)*.5f-x
        val span = hypot(j[9].x-j[10].x,j[9].y-j[10].y)
        val current = Sample(now,x,y,scale,sx,hx,hy,elbow)
        fun near(a: Sample) = hypot(a.x-x,a.y-y) < a.scale*1.05f && scale/a.scale in .59f..1.85f
        val latest = guard.peekLast()
        // The last wrist reading may already include the first part of the downswing.
        // Take the middle observation from the supported guard instead.
        val anchor = guard.elementAtOrNull(guard.size/2)
        if (anchor != null && latest != null && guard.size >= 3 && latest.t-guard.first.t >= 180 &&
            now-latest.t <= 700 && near(anchor) && span < scale*.80f) {
            val lean = sx-anchor.lean
            val extension = hx-anchor.gloves
            val drive = abs(sx) > sy*.65f && abs(lean) > .18f*anchor.scale &&
                sx*lean > 0 && sx*(j[0].x-x)>0 && abs(j[0].x-x) > .78f*scale &&
                abs(extension) > .26f*anchor.scale && sx*extension>0 &&
                abs(elbow-anchor.elbow) > .18f*anchor.scale && sx*(elbow-anchor.elbow)>0
            val risingTorso = anchor.y - y > .30f * anchor.scale
            val risingHands = hy > .60f * scale && hy - anchor.lift > .62f * anchor.scale
            val high = risingHands && (hy > .83f * scale || risingTorso) &&
                (abs(extension) > .36f*anchor.scale || abs(lean) > .18f*anchor.scale)
            if (drive || risingHands) {
                val prior = motion
                if (prior != null && now - prior.t in 50..280 && near(prior)) {
                    // Reaching past the leading shoulder supports a low drive through contact.
                    val aboveHips = hy > -.24f * scale && prior.lift > -.24f * prior.scale
                    val extendsPastShoulder = (hx - sx) * kotlin.math.sign(sx) > .28f * scale
                    if (drive && prior.lean * sx > 0 && (aboveHips || extendsPastShoulder) ||
                        high && prior.lift > .60f * prior.scale) return true
                }
                motion = current
                return false
            }
        }
        if (abs(sx) > sy*.58f || span > .68f*scale || abs(hx) > .90f*scale ||
            hy/scale !in -.36f.. .50f || j[11].confidence+j[12].confidence < .64f) return false
        if (latest != null && (!near(latest) || now-latest.t > 380 ||
            hypot(x-latest.x,y-latest.y) > .55f*latest.scale)) clear()
        if (guard.isNotEmpty() && latest != null && abs(hx-latest.gloves) > latest.scale*.48f) return false
        guard.addLast(current)
        ready = guard.size>=3 && now-guard.first.t >= 180
        return false
    }
}

/** A low block may only move the leading arm far enough for MoveNet to see.
 * Require a settled crease position, a planted rear foot and two observations
 * of the leading foot, wrist and elbow extending together. */
private class PlantedBlock {
    private data class Sample(
        val timeMs: Long,
        val hipX: Float,
        val hipY: Float,
        val scale: Float,
        val headX: Float,
        val feet: List<Joint>,
        val wrists: List<Joint>,
        val elbows: List<Joint>,
    ) {
        val gloveHeight: Float get() = (hipY - (wrists[0].y + wrists[1].y) / 2) / scale
    }

    private val guards = java.util.ArrayDeque<Sample>()
    private data class Reach(val timeMs: Long, val frontFoot: Int)
    private var firstReach: Reach? = null
    var ready = false
        private set

    fun clear() {
        guards.clear()
        firstReach = null
        ready = false
    }

    fun update(frame: PoseFrame?, timeMs: Long): Boolean {
        ready = false
        while (guards.isNotEmpty() && timeMs - guards.first.timeMs > 850) guards.removeFirst()
        val current = frame?.let { sample(it, timeMs) } ?: return false
        val recent = guards.filter { timeMs - it.timeMs >= 265 }
        if (recent.size >= 4 && recent.last().timeMs - recent.first().timeMs >= 225) {
            val scale = recent.median { it.scale }
            val hipX = recent.median { it.hipX }
            val hipY = recent.median { it.hipY }
            if (current.scale / scale in .68f..1.50f && abs(current.hipX - hipX) < scale * .55f &&
                abs(current.hipY - hipY) < scale * .37f) {
                val feet = (0..1).map { side -> recent.median { it.feet[side].x } }
                val settled = feet.indices.all { side ->
                    recent.count { abs(it.feet[side].x - feet[side]) < scale * .19f } >= recent.size * .8f
                }
                if (settled) {
                    for (front in 0..1) {
                        val sign = if (front == 0) -1 else 1
                        val rear = 1 - front
                        val stepped = (current.feet[front].x - feet[front]) * sign > scale * .26f
                        val anchored = abs(current.feet[rear].x - feet[rear]) < scale * .23f &&
                            abs(current.feet[rear].y - recent.median { it.feet[rear].y }) < scale * .20f
                        if (!stepped || !anchored) continue
                        val wrist = current.wrists[front]
                        val elbow = current.elbows[front]
                        if ((current.hipY - wrist.y) / current.scale !in -.16f.. .45f ||
                            (wrist.x - recent.median { it.wrists[front].x }) * sign <= scale * .30f ||
                            (elbow.x - recent.median { it.elbows[front].x }) * sign <= scale * .22f ||
                            (current.headX - recent.median { it.headX }) * sign <= -scale * .25f) continue
                        val previous = firstReach
                        if (previous != null && previous.frontFoot == front && timeMs - previous.timeMs in 50..260) {
                            return true
                        }
                        firstReach = Reach(timeMs, front)
                    }
                    ready = current.gloveHeight in -.20f.. .45f && feet.indices.all {
                        abs(current.feet[it].x - feet[it]) <= scale * .19f
                    }
                }
            }
        }
        if (current.gloveHeight in -.20f.. .45f) guards.addLast(current)
        return false
    }

    private fun sample(frame: PoseFrame, timeMs: Long): Sample? {
        val head = frame.visibleJoint(0, .22f) ?: return null
        val leftHip = frame.visibleJoint(11, .22f) ?: return null
        val rightHip = frame.visibleJoint(12, .22f) ?: return null
        val hipX = (leftHip.x + rightHip.x) / 2
        val hipY = (leftHip.y + rightHip.y) / 2
        val shoulders = frame.pair(5, .22f) ?: return null
        val scale = hipY - (shoulders[0].y + shoulders[1].y) / 2
        if (scale !in .03f.. .32f) return null
        val feet = frame.pair(15, .24f) ?: return null
        if (feet.any { it.y - hipY < scale * .60f }) return null
        val wrists = frame.pair(9, .19f) ?: return null
        if (wrists[0].confidence + wrists[1].confidence < .48f) return null
        val elbows = frame.pair(7, .20f) ?: return null
        return Sample(timeMs, hipX, hipY, scale, head.x, feet, wrists, elbows)
    }

    private fun PoseFrame.pair(start: Int, confidence: Float): List<Joint>? {
        val first = visibleJoint(start, confidence) ?: return null
        val second = visibleJoint(start + 1, confidence) ?: return null
        return if (first.x <= second.x) listOf(first, second) else listOf(second, first)
    }

    private inline fun List<Sample>.median(value: (Sample) -> Float): Float =
        map(value).sorted()[size / 2]
}
