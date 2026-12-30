package org.netpractice.app

import kotlin.math.abs
import kotlin.math.atan

private const val TECHNIQUE_EVENT = 2000L
private const val PORTRAIT_ASPECT = 0.5625f

fun main() {
    measuresProjectedMovementAcrossAspectRatios()
    measuresVisibleLegWithPartialPose()
    rejectsSparseDuplicateAndUncertainPoseEvidence()
    distinguishesPelvisShiftFromWholeBodyMovement()
    rejectsUnstableTrackingAndScaleChanges()
    requiresResolvedFeetForSmallerBatters()
    measuresObservedSwingAndFollowThrough()
    withholdsUnobservedSwingDirection()
    println("PASS: technique angles, footwork, pelvis shift, bat motion and partial evidence")
}

private fun requiresResolvedFeetForSmallerBatters() {
    fun smaller(frame: PoseFrame) = frame.copy(joints = frame.joints.map { j ->
        j.copy(x = .45f + (j.x - .45f) * .4f, y = .80f + (j.y - .80f) * .4f)
    })
    val smallerBatter = delivery(PORTRAIT_ASPECT) { time ->
        swingPose(time, PORTRAIT_ASPECT, hipShift = .06f, leftAnkleShift = .04f, lean = .05f)
    }.map(::smaller)
    near(measureTechnique(smallerBatter, emptyList(), TECHNIQUE_EVENT, PORTRAIT_ASPECT).hipShift, .20f)
    val jumpedFoot = smallerBatter.map { frame ->
        if (frame.timeMs != TECHNIQUE_EVENT) frame else frame.copy(joints = frame.joints.mapIndexed { i, j ->
            if (i == 15) j.copy(x = j.x - .075f) else j
        })
    }
    check(measureTechnique(jumpedFoot, emptyList(), TECHNIQUE_EVENT, PORTRAIT_ASPECT).hipShift == null)
    val overlapping = smallerBatter.map { frame ->
        frame.copy(joints = frame.joints.toMutableList().apply { this[15] = frame.joints[16] })
    }
    check(measureTechnique(overlapping, emptyList(), TECHNIQUE_EVENT, PORTRAIT_ASPECT).hipShift == null)
}

private fun measuresProjectedMovementAcrossAspectRatios() {
    for (aspect in listOf(PORTRAIT_ASPECT, 1.7777778f)) {
        val data = delivery(aspect) { time ->
            swingPose(time, aspect, hipShift = .06f, leftAnkleShift = .04f, lean = .05f)
        }.reversed()
        val result = measureTechnique(data, emptyList(), TECHNIQUE_EVENT, aspect)
        near(result.torsoLean, Math.toDegrees(atan(.25)).toFloat())
        near(result.kneeFlexion, 0f)
        near(result.leftStep, .20f)
        near(result.rightStep, 0f)
        near(result.hipShift, .20f)
        check(result.usableFrames == data.size)
        check(result.swingPath == null)
    }
}

private fun measuresVisibleLegWithPartialPose() {
    val poses = delivery(PORTRAIT_ASPECT) { time ->
        val frame = swingPose(time, PORTRAIT_ASPECT)
        val joints = frame.joints.toMutableList()
        joints[5] = joints[5].copy(confidence = .15f)
        joints[15] = joints[15].copy(confidence = .15f)
        // The right femur is horizontal in projection and the lower leg points down.
        joints[12] = Joint(.25f / PORTRAIT_ASPECT, .55f, .9f)
        joints[14] = Joint(.31f / PORTRAIT_ASPECT, .55f, .9f)
        joints[16] = Joint(.31f / PORTRAIT_ASPECT, .85f, .9f)
        PoseFrame(time, joints)
    }
    val result = measureTechnique(poses, emptyList(), TECHNIQUE_EVENT, PORTRAIT_ASPECT)
    near(result.kneeFlexion, 90f)
    near(result.rightStep, 0f)
    check(result.torsoLean == null && result.leftStep == null && result.hipShift == null)
}

private fun rejectsSparseDuplicateAndUncertainPoseEvidence() {
    val data = delivery(PORTRAIT_ASPECT) { time ->
        val frame = swingPose(time, PORTRAIT_ASPECT)
        if (time <= TECHNIQUE_EVENT) frame else PoseFrame(time, frame.joints.map { it.copy(confidence = .18f) })
    }
    // Leave only two distinct high-quality frames in the event window.
    val sparse = data.filter { it.timeMs != TECHNIQUE_EVENT - 120 } + List(8) {
        swingPose(TECHNIQUE_EVENT - 60, PORTRAIT_ASPECT)
    }
    val result = measureTechnique(sparse, emptyList(), TECHNIQUE_EVENT, PORTRAIT_ASPECT)
    check(result.torsoLean == null && result.kneeFlexion == null)
    check(result.leftStep == null && result.rightStep == null && result.hipShift == null)
    check(measureTechnique(data, emptyList(), TECHNIQUE_EVENT, Float.NaN) == TechniqueMetrics())
    val invalid = data.map { frame ->
        PoseFrame(frame.timeMs, frame.joints.map { Joint(Float.NaN, it.y, it.confidence) })
    }
    check(measureTechnique(invalid, emptyList(), TECHNIQUE_EVENT, PORTRAIT_ASPECT) == TechniqueMetrics())
}

private fun distinguishesPelvisShiftFromWholeBodyMovement() {
    val data = delivery(PORTRAIT_ASPECT) { time ->
        swingPose(time, PORTRAIT_ASPECT, hipShift = .08f, leftAnkleShift = .08f, rightAnkleShift = .08f)
    }
    val result = measureTechnique(data, emptyList(), TECHNIQUE_EVENT, PORTRAIT_ASPECT)
    near(result.leftStep, .40f)
    near(result.rightStep, .40f)
    near(result.hipShift, 0f)
}

private fun rejectsUnstableTrackingAndScaleChanges() {
    val jump = delivery(PORTRAIT_ASPECT) { time ->
        val frame = swingPose(time, PORTRAIT_ASPECT)
        if (time != TECHNIQUE_EVENT) frame else PoseFrame(time, frame.joints.mapIndexed { index, joint ->
            if (index == 15) joint.copy(x = joint.x + .3f) else joint
        })
    }
    val unstable = measureTechnique(jump, emptyList(), TECHNIQUE_EVENT, PORTRAIT_ASPECT)
    check(unstable.leftStep == null && unstable.hipShift == null)
    check(unstable.rightStep != null)
    val scaleChange = delivery(PORTRAIT_ASPECT) { time ->
        val frame = swingPose(time, PORTRAIT_ASPECT)
        PoseFrame(time, frame.joints.mapIndexed { index, joint ->
            if (index == 5 || index == 6) joint.copy(y = .15f) else joint
        })
    }
    val scaled = measureTechnique(scaleChange, emptyList(), TECHNIQUE_EVENT, PORTRAIT_ASPECT)
    check(scaled.leftStep == null && scaled.rightStep == null && scaled.hipShift == null)
    check(scaled.torsoLean != null)
}

private fun measuresObservedSwingAndFollowThrough() {
    val data = delivery(PORTRAIT_ASPECT) { time -> swingPose(time, PORTRAIT_ASPECT) }
    val track = listOf(
        blade(-120, .18f, .58f), blade(-60, .20f, .60f), blade(0, .25f, .57f),
        blade(60, .30f, .53f), blade(120, .33f, .51f),
    )
    val result = measureTechnique(data, track.reversed(), TECHNIQUE_EVENT, PORTRAIT_ASPECT)
    check(checkNotNull(result.swingPath) > .85f)
    near(result.swingRise, .30f)
    near(result.swingAcross, .40f)
}

private fun withholdsUnobservedSwingDirection() {
    val track = listOf(blade(-160, .18f, .58f), blade(-80, .23f, .60f), blade(0, .29f, .57f),
        blade(200, .34f, .48f), blade(270, .38f, .42f))
    val separated = checkNotNull(measureSwing(track, TECHNIQUE_EVENT, PORTRAIT_ASPECT, .20f))
    check(separated.path > .50f && separated.rise == null && separated.across == null)
    val jitter = listOf(blade(-80, .2f, .50f), blade(0, .2f, .503f), blade(80, .2f, .50f))
    check(measureSwing(jitter, TECHNIQUE_EVENT, PORTRAIT_ASPECT, .20f) == null)
    val onlyOneClearPoint = track.map { if (it.timeMs == TECHNIQUE_EVENT) it else it.copy(confidence = .20f) }
    check(measureSwing(onlyOneClearPoint, TECHNIQUE_EVENT, PORTRAIT_ASPECT, .20f) == null)
    check(measureTechnique(emptyList(), track, TECHNIQUE_EVENT, PORTRAIT_ASPECT).swingPath == null)
}

private fun delivery(aspect: Float, swing: (Long) -> PoseFrame): List<PoseFrame> =
    listOf(-900L, -790, -680, -570, -450).map { swingPose(TECHNIQUE_EVENT + it, aspect) } +
        listOf(-120L, -60, 0, 60, 120).map { swing(TECHNIQUE_EVENT + it) }

private fun swingPose(
    time: Long, aspect: Float, hipShift: Float = 0f, leftAnkleShift: Float = 0f,
    rightAnkleShift: Float = 0f, lean: Float = 0f,
): PoseFrame {
    val joints = MutableList(17) { Joint(0f, 0f, 0f) }
    fun joint(index: Int, x: Float, y: Float) {
        joints[index] = Joint(x / aspect, y, .9f)
    }
    val leftHip = .22f + hipShift
    val rightHip = .28f + hipShift
    val leftAnkle = .19f + leftAnkleShift
    val rightAnkle = .31f + rightAnkleShift
    joint(5, leftHip + lean, .35f)
    joint(6, rightHip + lean, .35f)
    joint(11, leftHip, .55f)
    joint(12, rightHip, .55f)
    joint(13, (leftHip + leftAnkle) / 2, .70f)
    joint(14, (rightHip + rightAnkle) / 2, .70f)
    joint(15, leftAnkle, .85f)
    joint(16, rightAnkle, .85f)
    return PoseFrame(time, joints)
}

private fun blade(offsetMs: Long, x: Float, y: Float) =
    TrackPoint(TECHNIQUE_EVENT + offsetMs, x / PORTRAIT_ASPECT, y, .9f)

private fun near(actual: Float?, expected: Float) {
    check(actual != null && abs(actual - expected) < .001f) { "Expected $expected, measured $actual" }
}
