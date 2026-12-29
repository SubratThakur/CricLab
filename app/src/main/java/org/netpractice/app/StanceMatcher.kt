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

    private val lift = PairedLift()
    private val sweep = HandSweep()
    private var reference: Pose? = null
    private var candidate: Pose? = null
    private var consecutive = 0
    private var lastSampleMs: Long? = null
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
        }
        if (detectSwing && (lift.update(frame, timeMs) || sweep.update(frame, timeMs))) {
            lift.clear()
            sweep.afterSwing(timeMs)
            lastReady = null
            strideGuard = null
            swung = true
            return false
        }
        val ready = updateGuard(frame, timeMs)
        if (swung) sweep.afterSwing(timeMs)
        return ready || ((lift.ready || sweep.ready) && !swung)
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
        if (baseline == null) {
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
            reference = candidate
            if (detectSwing) {
                lastReady = Sample(timeMs, current)
                strideGuard = lastReady
            }
            return true
        }

        consecutive = if (matches(baseline, current, .36)) minOf(consecutive + 1, READY_FRAMES) else 0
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
        if (scale !in 0.045..0.45 || shoulders.y >= hips.y) return null
        return Pose(joints, hips, scale)
    }

    private fun canSetGuard(pose: Pose): Boolean =
        hasWrist(pose.joints, .30f) && (13..16).any { visible(pose.joints[it]) }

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
        if (scale !in .045f.. .32f) return false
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
            !listOf(5,6,11,12).all { valid(it,.27f) } || (13..16).none { valid(it,.30f) }) return false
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
    private var lastSwing: Long? = null
    var ready = false
        private set

    fun afterSwing(now: Long) {
        clear()
        lastSwing = now
    }

    fun clear() { hold = null; armed = null; ready = false }

    fun update(frame: PoseFrame?, now: Long): Boolean {
        ready = false
        val j = frame?.joints ?: return false
        if (j.size != 17) return false
        fun valid(i: Int, threshold: Float) = j[i].confidence in threshold..1f &&
            j[i].x in 0f..1f && j[i].y in 0f..1f
        if (!listOf(5,6,11,12).all { valid(it,.24f) } || (13..16).none { valid(it,.30f) } ||
            !valid(9,.17f) || !valid(10,.17f) || j[9].confidence+j[10].confidence < .46f) return false
        val x = (j[11].x+j[12].x)/2
        val y = (j[11].y+j[12].y)/2
        val scale = y-(j[5].y+j[6].y)/2
        if (scale !in .05f.. .32f) return false
        val offset = ((j[9].x+j[10].x)/2-x)/scale
        val height = (y-(j[9].y+j[10].y)/2)/scale
        val separation = hypot(j[9].x-j[10].x,j[9].y-j[10].y)/scale
        fun stable(start: Hold) = hypot(x-start.x,y-start.y) < .55f*start.scale &&
            scale/start.scale in .70f..1.45f
        val start = armed
        // A return to guard can look like a swing in the opposite direction.
        if (lastSwing?.let { now-it < 1250 } == true) return false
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
