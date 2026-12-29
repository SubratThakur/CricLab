package org.netpractice.app

fun main() {
    val matcher = StanceMatcher()
    check(!matcher.update(null, 0))
    check(!matcher.update(batting(250, shift = -.12f), 250))
    check(!matcher.update(batting(500, shift = -.06f), 500))
    check(!matcher.update(batting(750), 750))
    check(!matcher.learned)
    check(!matcher.update(batting(1_000), 1_000))
    check(matcher.update(batting(1_250, shift = .005f), 1_250))
    check(matcher.learned)
    check(matcher.update(batting(1_500, shift = .015f), 1_500))

    check(!matcher.update(batting(1_750, wristsUp = true), 1_750))
    check(!matcher.update(batting(2_000), 2_000))
    check(matcher.update(batting(2_250), 2_250))
    check(!matcher.update(batting(2_500, shift = .09f), 2_500))
    check(!matcher.update(batting(2_750, hideLegs = true), 2_750))
    check(!matcher.update(batting(3_000), 3_000))
    check(!matcher.update(batting(4_000), 4_000))
    check(matcher.update(batting(4_250), 4_250))
    check(!matcher.update(batting(4_500, footMoved = true), 4_500))
    check(!matcher.update(batting(4_250), 4_250))

    val sideOn = StanceMatcher()
    check(!sideOn.update(batting(0, hideSide = true), 0))
    check(!sideOn.update(batting(250, hideSide = true), 250))
    check(sideOn.update(batting(500, hideSide = true), 500))
    checkHandSweep()
    checkHumanSwing()
    checkSideOnSwing()
    checkSlowMotionAndBatterChange()
    checkSteppingSwing()
    println("PASS: stable personal stance, partial visibility, slow gestures, batter continuity and human swing timing")
}

private fun checkSteppingSwing() {
    fun drive(timeMs: Long, bodyX: Float, wristX: Float, rearFootX: Float): PoseFrame {
        val pose = batting(timeMs)
        return pose.copy(joints = pose.joints.mapIndexed { index, joint ->
            when (index) {
                in 9..10 -> joint.copy(x = joint.x + wristX, confidence = .32f)
                15 -> joint.copy(x = joint.x + rearFootX)
                16 -> joint.copy(x = joint.x + bodyX * 2)
                else -> joint.copy(x = joint.x + bodyX)
            }
        })
    }

    for (rearFootX in listOf(0f, .08f)) {
        val matcher = StanceMatcher(detectSwing = true)
        for (time in 0L..500L step 250L) matcher.update(drive(time, 0f, 0f, 0f), time)
        check(matcher.learned)
        check(!matcher.update(drive(750, .05f, .17f, rearFootX), 750))
        check(!matcher.swung)
        matcher.update(drive(1_000, .18f, .39f, rearFootX), 1_000)
        check(matcher.swung == (rearFootX == 0f))
    }
}

private fun batting(
    timeMs: Long,
    shift: Float = 0f,
    wristsUp: Boolean = false,
    hideLegs: Boolean = false,
    footMoved: Boolean = false,
    hideSide: Boolean = false,
    followThrough: Boolean = false,
    oneHandGesture: Boolean = false,
    hideFeet: Boolean = false,
    armMotion: Float = 0f,
): PoseFrame {
    val coordinates = listOf(
        .50f to .26f, .49f to .25f, .51f to .25f, .48f to .26f, .52f to .26f,
        .46f to .34f, .55f to .34f, .44f to .41f, .57f to .42f,
        .50f to .47f, .52f to .47f, .47f to .52f, .53f to .52f,
        .46f to .63f, .54f to .64f, .43f to .74f, .56f to .74f,
    )
    return PoseFrame(timeMs, coordinates.mapIndexed { index, (x, y) ->
        val swungWrist = followThrough && index in 9..10 || oneHandGesture && index == 9
        val wristUp = wristsUp && index in 9..10 || swungWrist
        val hidden = hideLegs && index >= 13 || hideFeet && index in 15..16 ||
            hideSide && index in listOf(6, 10, 12, 14, 16)
        val changeX = when {
            swungWrist -> .16f
            footMoved && index == 15 -> .13f
            index in 9..10 -> armMotion
            index == 7 -> armMotion / 2f
            else -> 0f
        }
        Joint(x + shift + changeX, if (wristUp) y - .23f else y, if (hidden) .1f else .9f)
    })
}

private fun checkSideOnSwing() {
    val matcher = StanceMatcher(detectSwing = true)
    for (time in 0L..500L step 250L) matcher.update(batting(time, hideSide = true), time)
    check(matcher.learned)
    check(!matcher.update(batting(750, hideSide = true, followThrough = true), 750))
    check(!matcher.swung) // A single wrist moved independently of its elbow.
    check(!matcher.update(batting(1_000, hideSide = true), 1_000))
    check(matcher.update(batting(1_250, hideSide = true), 1_250))
    check(!matcher.update(batting(1_500, hideSide = true, armMotion = .15f), 1_500))
    check(matcher.swung)

    val partialGuard = StanceMatcher(detectSwing = true)
    val machine = StanceMatcher()
    for (time in 0L..500L step 250L) {
        val frame = batting(time, hideFeet = true)
        partialGuard.update(frame, time)
        machine.update(frame, time)
    }
    check(partialGuard.learned && !machine.learned)
    check(!partialGuard.update(batting(750, hideLegs = true, followThrough = true), 750))
    check(partialGuard.swung)
}

private fun checkSlowMotionAndBatterChange() {
    val matcher = StanceMatcher(detectSwing = true)
    for (time in 0L..500L step 250L) matcher.update(batting(time), time)
    for (step in 1..6) {
        val timeMs = 500 + step * 125L
        matcher.update(batting(timeMs, armMotion = step * .025f), timeMs)
        check(!matcher.swung)
    }

    matcher.update(batting(1_500), 1_500)
    check(matcher.update(batting(1_750), 1_750))
    check(!matcher.update(batting(2_000, shift = .26f), 2_000))
    check(!matcher.update(batting(2_250, followThrough = true), 2_250))
    check(!matcher.swung)
}

private fun checkHumanSwing() {
    val matcher = StanceMatcher(detectSwing = true)
    for (time in 0L..500L step 250L) matcher.update(batting(time), time)
    check(matcher.learned && !matcher.swung)
    check(!matcher.update(batting(750, wristsUp = true), 750))
    check(!matcher.swung)
    check(!matcher.update(batting(1000, followThrough = true), 1000))
    check(matcher.swung)
    check(!matcher.update(batting(1250, followThrough = true), 1250))
    check(!matcher.swung)
    check(!matcher.update(batting(1500), 1500))
    check(matcher.update(batting(1750), 1750))
    check(!matcher.update(batting(2000, oneHandGesture = true), 2000))
    check(!matcher.swung)
    check(!matcher.update(batting(2250, shift = .2f, followThrough = true), 2250))
    check(!matcher.swung)
    check(!matcher.update(batting(2750, followThrough = true), 2750))
    check(!matcher.swung)
    check(!matcher.update(batting(3000), 3000))
    check(matcher.update(batting(3250), 3250))
    check(!matcher.update(batting(3500, followThrough = true), 3500))
    check(matcher.swung)
}

private fun checkHandSweep() {
    for (direction in listOf(-1f, 1f)) {
        fun hands(t: Long, offset: Float, confidence: Float = .31f): PoseFrame {
            val frame = batting(t)
            return frame.copy(joints = frame.joints.mapIndexed { i, joint ->
                if (i in 9..10) joint.copy(x = .5f + direction * offset, y = .415f,
                    confidence = confidence) else joint
            })
        }
        val matcher = StanceMatcher(true)
        fun feed(frame: PoseFrame) = matcher.update(frame, frame.timeMs)
        check(!feed(hands(0, -.12f)))
        check(feed(hands(125, -.12f)))
        feed(hands(250, .12f, .20f))
        check(!matcher.swung)
        feed(hands(375, .12f))
        check(matcher.swung)
        feed(hands(500, .12f))
        feed(hands(625, .12f))
        feed(hands(750, -.12f))
        check(!matcher.swung)
        feed(hands(2000, -.12f))
        feed(hands(2125, -.12f))
        feed(hands(3000, .12f))
        check(!matcher.swung)
    }
}
