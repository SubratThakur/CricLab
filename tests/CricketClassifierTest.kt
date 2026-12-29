package org.netpractice.app

import kotlin.math.abs

private const val STROKE_EVENT = 2000L

fun main() {
    verifiesNetPatterns()
    checksHighCrossingInEitherDirection()
    normalizesVisibleJointsInCocoOrder()
    withholdsFeaturesForUnreliableTorsoAndWrists()
    predictsFromThreeDistinctFramesInTheStrokeWindow()
    withholdsStaticAndBriefWristMovement()
    abstainsWhenFramePredictionsDisagree()
    handlesLargeAndTiedLogits()
    measuresComparableHandMotionAroundTheEvent()
    check(predictStroke(emptyList(), STROKE_EVENT, 1f) == null)
    println("PASS: cricket pose features, temporal evidence, dense inference and abstention")
}

private fun measuresComparableHandMotionAroundTheEvent() {
    val poses = listOf(
        cricketFrame(-120, wristX = .12f, rightWristX = .14f),
        cricketFrame(0, wristX = .24f, rightWristX = .26f),
        cricketFrame(120, wristX = .40f, rightWristX = .42f)
    )
    val motion = checkNotNull(measureStrokeMotion(poses.reversed(), STROKE_EVENT, 1f, false))
    check(supportsMarkerLabel(poses, STROKE_EVENT, 1f, "scoop", motion))
    val gap = listOf(poses.first(), poses.last())
    check(hasMarkerSwing(gap, STROKE_EVENT, 1f, "scoop"))
    check(!supportsMarkerLabel(gap, STROKE_EVENT, 1f, "scoop", measureStrokeMotion(gap, STROKE_EVENT, 1f, false)))
    nearCricket(motion.positions[0].toDouble(), -.6)
    nearCricket(motion.positions[2].toDouble(), 0.0)
    nearCricket(motion.positions[4].toDouble(), .8)
    val translated = poses.map { frame ->
        frame.copy(joints = frame.joints.map { it.copy(x = (it.x + .1f) / 2f) })
    }
    val wider = checkNotNull(measureStrokeMotion(translated, STROKE_EVENT, 2f, false))
    check(wider.positions.zip(motion.positions).all { (a, b) -> abs(a - b) < .00001f })
    check(measureStrokeMotion(poses.drop(1), STROKE_EVENT, 1f, true) == null)
    check(measureStrokeMotion(listOf(cricketFrame(-130), cricketFrame(0), cricketFrame(130)),
        STROKE_EVENT, 1f, true) == null)
    check(measureStrokeMotion(poses.map { it.replaceJoint(9) { joint -> joint.copy(confidence = .13f) } },
        STROKE_EVENT, 1f, true) == null)
}

private fun normalizesVisibleJointsInCocoOrder() {
    for (aspect in listOf(.5625f, 1f, 1.7777778f)) {
        val frame = cricketFrame(aspect = aspect).replaceJoint(0) { Joint(.3f, .1f, .14f) }
        val features = checkNotNull(cricketPoseFeatures(frame, aspect)).input
        check(features.size == 34)
        nearCricket(features[0], 0.0)
        nearCricket(features[1], 0.0)
        nearCricket(features[10], -.15)
        nearCricket(features[11], -1.0)
        nearCricket(features[18], .4)
        nearCricket(features[19], -.5)
        nearCricket(features[22], -.15)
        nearCricket(features[23], 0.0)
        nearCricket(features[24], .15)
    }
    val clamped = cricketFrame(aspect = 2f).replaceJoint(0) { Joint(1f, .2f, .9f) }
    nearCricket(checkNotNull(cricketPoseFeatures(clamped, 2f)).input[0], 4.0)
}

private fun withholdsFeaturesForUnreliableTorsoAndWrists() {
    val frame = cricketFrame()
    for (index in listOf(5, 6, 11, 12)) {
        check(cricketPoseFeatures(frame.replaceJoint(index) { it.copy(confidence = .17f) }, 1f) == null)
    }
    for (index in listOf(9, 10)) {
        check(cricketPoseFeatures(frame.replaceJoint(index) { it.copy(confidence = .14f) }, 1f) == null)
        check(cricketPoseFeatures(frame.replaceJoint(index) { it.copy(x = Float.NaN) }, 1f) == null)
    }
    val shortTorso = frame.replaceJoint(5) { it.copy(y = .53f) }.replaceJoint(6) { it.copy(y = .53f) }
    check(cricketPoseFeatures(shortTorso, 1f) == null)
    check(cricketPoseFeatures(frame.copy(joints = frame.joints.dropLast(1)), 1f) == null)
    check(cricketPoseFeatures(frame, Float.NaN) == null)
}

private fun predictsFromThreeDistinctFramesInTheStrokeWindow() {
    val model = syntheticCricketModel()
    val frames = listOf(cricketFrame(450, rightWristX = .42f), cricketFrame(-150), cricketFrame(0))
    check(model.predict(frames, STROKE_EVENT, 1f) == "drive")
    check(model.predict(frames.take(2) + cricketFrame(-151) + cricketFrame(451), STROKE_EVENT, 1f) == null)
    check(model.predict(List(3) { cricketFrame() }, STROKE_EVENT, 1f) == null)
    val weak = cricketFrame(0).replaceJoint(9) { it.copy(confidence = .1f) }
    check(model.predict(frames.take(2) + weak, STROKE_EVENT, 1f) == null)
    check(model.predict(frames, -1, 1f) == null)
}

private fun withholdsStaticAndBriefWristMovement() {
    val model = syntheticCricketModel()
    val static = listOf(cricketFrame(0), cricketFrame(60), cricketFrame(120))
    check(model.predict(static, STROKE_EVENT, 1f) == null)
    val translated = static.mapIndexed { index, frame ->
        frame.copy(joints = frame.joints.map { it.copy(x = it.x + index * .05f) })
    }
    check(model.predict(translated, STROKE_EVENT, 1f) == null)
    check(model.predict(static.take(2) + cricketFrame(120, rightWristX = .37f), STROKE_EVENT, 1f) == null)
    val before = listOf(cricketFrame(0), cricketFrame(50))
    check(model.predict(before + cricketFrame(99, rightWristX = .42f), STROKE_EVENT, 1f) == null)
    check(model.predict(before + cricketFrame(100, rightWristX = .42f), STROKE_EVENT, 1f) == "drive")
}

private fun abstainsWhenFramePredictionsDisagree() {
    val model = syntheticCricketModel()
    val drives = listOf(cricketFrame(-60), cricketFrame(0))
    val blocks = listOf(
        cricketFrame(-60, wristX = .17f, rightWristX = .42f), cricketFrame(0, wristX = .17f),
        cricketFrame(60, wristX = .17f),
    )
    check(model.predict(blocks, STROKE_EVENT, 1f) == "block")
    check(model.predict(drives + blocks.last(), STROKE_EVENT, 1f) == null)
    check(syntheticCricketModel(threshold = .6f).predict(drives + blocks.last(), STROKE_EVENT, 1f) == "drive")
}

private fun handlesLargeAndTiedLogits() {
    val frames = listOf(cricketFrame(-60), cricketFrame(0), cricketFrame(60, rightWristX = .42f))
    val concentrated = syntheticCricketModel(floatArrayOf(10_000f, 9_990f), .99f)
    check(concentrated.predict(frames, STROKE_EVENT, 1f) == "drive")
    val tiedModel = CricketPoseClassifier(
        listOf("drive", "block"), FloatArray(34), floatArrayOf(0f),
        floatArrayOf(0f, 0f), floatArrayOf(1f, 1f), .5f,
    )
    check(tiedModel.predict(frames, STROKE_EVENT, 1f) == null)
}

private fun syntheticCricketModel(
    outputBias: FloatArray = floatArrayOf(0f, 2f), threshold: Float = .8f,
): CricketPoseClassifier = CricketPoseClassifier(
    listOf("drive", "block"), FloatArray(34).apply { this[18] = 1f }, floatArrayOf(0f),
    floatArrayOf(10f, 0f), outputBias, threshold,
)

private fun cricketFrame(
    offset: Long = 0, aspect: Float = 1f, wristX: Float = .33f, rightWristX: Float = .32f,
): PoseFrame {
    val joints = MutableList(17) { Joint(0f, 0f, 0f) }
    joints[5] = Joint(.22f / aspect, .35f, .9f)
    joints[6] = Joint(.28f / aspect, .35f, .9f)
    joints[9] = Joint(wristX / aspect, .45f, .9f)
    joints[10] = Joint(rightWristX / aspect, .47f, .9f)
    joints[11] = Joint(.22f / aspect, .55f, .9f)
    joints[12] = Joint(.28f / aspect, .55f, .9f)
    return PoseFrame(STROKE_EVENT + offset, joints)
}

private fun PoseFrame.replaceJoint(index: Int, transform: (Joint) -> Joint): PoseFrame =
    copy(joints = joints.mapIndexed { current, joint -> if (current == index) transform(joint) else joint })

private fun nearCricket(actual: Double, expected: Double) {
    check(abs(actual - expected) < .00001) { "Expected $expected, measured $actual" }
}

// A quick return to guard can travel a torso length without a high backlift.
private fun checksHighCrossingInEitherDirection() {
    fun swing(start: Float, finish: Float, height: Float): Boolean {
        val frames = listOf(-100L to start, 100L to finish).map { (dt, x) ->
            val pose = cricketFrame(dt, wristX = x, rightWristX = x)
            pose.copy(joints = pose.joints.mapIndexed { index, joint ->
                    if (index in 9..10) joint.copy(y = if (dt < 0) height else .47f) else joint
                })
        }
        return hasMarkerSwing(frames, STROKE_EVENT, 1f, "cut or pull")
    }
    check(swing(.12f, .38f, .36f))
    check(swing(.38f, .12f, .36f))
    check(!swing(.38f, .12f, .41f))
    check(!swing(.26f, .50f, .36f))
}

private fun verifiesNetPatterns() {
    fun position(ms: Long, stride: Boolean): PoseFrame {
        val joints = cricketFrame(ms).joints.toMutableList()
        joints[15] = Joint(.15f,.9f,.7f)
        joints[16] = Joint(if (stride) .64f else .35f,.9f,.7f)
        if (stride) {
            for (i in 11..12) joints[i] = Joint(.42f,.55f,.7f)
            for (i in 5..6) joints[i] = Joint(.53f,.4f,.7f)
            for (i in 9..10) joints[i] = Joint(.61f,.48f,.7f)
        }
        return PoseFrame(ms + STROKE_EVENT,joints)
    }
    val guard = listOf(-650L,-525L,-400L).map { position(it,false) }
    val finish = listOf(0L,125L,250L).map { position(it,true) }
    check(netStroke(guard+finish,STROKE_EVENT,1f) == "defensive block")
    val highHands = position(400L,true).replaceJoint(9) { it.copy(y=.39f) }
        .replaceJoint(10) { it.copy(y=.39f) }
    check(netStroke(guard+finish+highHands,STROKE_EVENT,1f) == "defensive block")
    check(netStroke(guard+finish.take(2)+highHands,STROKE_EVENT,1f) == null)
    check(netStroke(guard+finish.first(),STROKE_EVENT,1f) == null)
    check(netStroke(guard+finish.map { it.replaceJoint(16) { j -> j.copy(confidence=.05f) } },STROKE_EVENT,1f) == null)
    fun gloves(t:Long,x:Float,y:Float) = cricketFrame(t)
        .replaceJoint(9) { Joint(x,y,.29f) }.replaceJoint(10) { Joint(x,y,.26f) }
    val low = listOf(-450L,-325L,-200L).map { gloves(it,.27f,.53f) }
    val high = listOf(gloves(0,.44f,.40f),gloves(125,.46f,.34f))
    check(netStroke(low+high,STROKE_EVENT,1f) == "cut or pull")
    check(netStroke(low+high.first(),STROKE_EVENT,1f) == null)
    val matcher = StanceMatcher(true)
    // No visible knee or ankle means the live camera cannot establish a guard.
    val obscured = StanceMatcher(true)
    for (f in low+high) {
        obscured.update(f, f.timeMs)
        check(!obscured.swung)
    }
    for (f in low) matcher.update(f.replaceJoint(13) { Joint(.24f,.68f,.7f) },f.timeMs)
    matcher.update(high.last(),high.last().timeMs)
    check(matcher.swung)
    check(!matcher.update(high.last(),high.last().timeMs) && !matcher.swung)
}
