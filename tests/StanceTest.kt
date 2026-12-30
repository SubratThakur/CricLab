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
    checkCompactStroke()
    checkCompactRise()
    checkCrouchedGuard()
    checkPlantedBlock()
    checkHandSweep()
    checkHumanSwing()
    checkSideOnSwing()
    checkSlowMotionAndBatterChange()
    checkSteppingSwing()
    checkSmallerBatter()
    println("PASS: stable personal stance, partial visibility, slow gestures, batter continuity and human swing timing")
}

private fun checkCrouchedGuard() {
    for (direction in listOf(-1f, 1f)) {
        fun sample(t: Long, motion: String): PoseFrame {
            val pan = if (motion == "pan") .09f else 0f
            val drop = if (motion == "sweep") .05f else 0f
            fun point(dx: Float, dy: Float, confidence: Float = .34f) =
                Joint(.5f + pan + direction * dx, .52f + drop - dy, confidence)
            return PoseFrame(t, List(17) { i ->
                val side = if (i % 2 == 1) -.01f else .01f
                when (i) {
                    in 0..4 -> point(.10f, .11f)
                    in 5..6 -> when (motion) {
                        "high", "single" -> point(.01f + side, .13f)
                        "block" -> point(.05f + side, .13f)
                        else -> point(.06f + side, .08f)
                    }
                    in 7..8 -> when (motion) {
                        "high", "single" -> point(.02f + side, .09f)
                        "block" -> point(.05f + side, .05f)
                        "sweep" -> point(.11f + side, .02f)
                        else -> point(.05f + side, .02f)
                    }
                    in 9..10 -> when (motion) {
                        "high", "single" -> point(.05f + side, .12f, if (motion == "single" && i == 10) 0f else .21f)
                        "block" -> point(.07f + side, .02f, .22f)
                        "sweep" -> point(.16f + side, -.02f, .22f)
                        else -> point(.06f + side, -.04f, .22f)
                    }
                    in 11..12 -> point(side, 0f)
                    in 13..14 -> point(side, -.07f + drop)
                    else -> point(3 * side, -.16f + drop)
                }
            })
        }
        for (motion in listOf("high", "block", "sweep", "single", "pan", "still")) {
            val matcher = StanceMatcher(true)
            val triggers = mutableListOf<Long>()
            for (time in 0L..2_500L step 100L) {
                val moving = time in 400L..800L || time in 2_100L..2_400L
                val ready = matcher.update(sample(time, if (moving) motion else "guard"), time)
                if (time == 300L) check(ready)
                if (matcher.swung) triggers.add(time)
            }
            val expected = if (motion in listOf("high", "block", "sweep")) listOf(500L, 2_200L) else emptyList()
            check(triggers == expected) { "Crouched guard $direction $motion: $triggers" }
        }
    }
}

private fun checkSmallerBatter() {
    fun cropped(time: Long, legsMisplaced: Boolean = false): PoseFrame {
        val frame = batting(time)
        return frame.copy(joints = frame.joints.mapIndexed { i, joint ->
            Joint(.5f + (joint.x - .5f) * .21f,
                if (legsMisplaced && i >= 13) .60f else .62f + (joint.y - .52f) * .21f,
                joint.confidence)
        })
    }
    for (detectSwing in listOf(false, true)) {
        val matcher = StanceMatcher(detectSwing)
        val noise = StanceMatcher(detectSwing)
        for (time in 0L..500L step 250) {
            matcher.update(cropped(time), time)
            noise.update(cropped(time, legsMisplaced = true), time)
        }
        check(matcher.learned)
        check(!noise.learned)
    }
    val sameCrease = StanceMatcher()
    for (time in 0L..500L step 250) sameCrease.update(batting(time), time)
    for (time in 750L..2_500L step 250) check(!sameCrease.update(cropped(time), time))
    check(sameCrease.update(cropped(2_750), 2_750))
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
        // A new guard is visible before the previous clip's three-second tail ends.
        val quick = StanceMatcher(true)
        for (time in listOf(0L,125L,250L)) quick.update(hands(time, -.12f), time)
        quick.update(hands(375, .12f), 375)
        check(quick.swung)
        for (time in 500L..875L step 125L) {
            quick.update(hands(time, .12f), time)
            check(!quick.swung)
        }
        for (time in 1000L..1500L step 125L) {
            val armed = quick.update(hands(time, -.12f), time)
            check(!quick.swung)
            if (time == 1500L) check(armed)
        }
        quick.update(hands(1675, .12f), 1675)
        check(quick.swung)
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

private fun checkCompactStroke() {
    for (direction in listOf(-1f,1f)) {
        val matcher = StanceMatcher(true)
        val movingCamera = StanceMatcher(true)
        val bending = StanceMatcher(true)
        val lowDrive = StanceMatcher(true)
        val trial = StanceMatcher(false)
        fun sample(t: Long, lean: Boolean): PoseFrame {
            val pose = batting(t)
            return pose.copy(joints = pose.joints.mapIndexed { i, j ->
                val shift = when (i) {
                    in 0..4 -> .20f
                    in 5..6 -> .14f
                    in 7..8 -> .13f
                    in 9..10 -> .16f
                    else -> 0f
                }
                j.copy(x=j.x+if (lean) shift*direction else 0f,
                    y=if (lean && i in 5..6) j.y+.04f else j.y,
                    confidence=if (i in 9..10) .24f else .66f)
            })
        }
        val triggers = mutableListOf<Long>()
        for (t in 0L..1000L step 100L) {
            val lean = t in 500..800
            val f = sample(t,lean)
            matcher.update(f,t)
            if (matcher.swung) triggers += t
            movingCamera.update(batting(t,shift=if (lean) .08f*direction else 0f),t)
            check(!movingCamera.swung)
            val glovesBelowHips = if (lean) f.copy(joints = f.joints.mapIndexed { index, joint ->
                if (index in 9..10) joint.copy(y = .59f) else joint
            }) else f
            bending.update(glovesBelowHips, t)
            check(!bending.swung)
            val lowReach = when (t) {
                500L -> glovesBelowHips
                600L -> glovesBelowHips.copy(joints = glovesBelowHips.joints.mapIndexed { index, joint ->
                    if (index in 9..10) joint.copy(x = joint.x + .08f * direction) else joint
                })
                else -> f
            }
            lowDrive.update(lowReach, t)
            check(lowDrive.swung == (t == 600L))
            trial.update(f,t)
            check(!trial.swung)
        }
        check(triggers == listOf(600L))
    }
}

private fun checkCompactRise() {
    val rising = StanceMatcher(true)
    val stationary = StanceMatcher(true)
    for (time in 0L..800L step 100L) {
        val handsUp = time >= 500
        fun sample(torsoRise: Float): PoseFrame {
            val frame = batting(time)
            return frame.copy(joints = frame.joints.mapIndexed { index, joint ->
                when {
                    index in 9..10 -> joint.copy(x = joint.x + if (handsUp) .08f else 0f,
                        y = if (handsUp) .391f - torsoRise else .52f, confidence = .24f)
                    index < 13 -> joint.copy(y = joint.y - torsoRise)
                    else -> joint
                }
            })
        }
        rising.update(sample(if (handsUp) .065f else 0f), time)
        stationary.update(sample(0f), time)
        check(rising.swung == (time == 600L))
        check(!stationary.swung)
    }
}

private fun checkPlantedBlock() {
    for (direction in listOf(-1f, 1f)) {
        val block = StanceMatcher(true)
        val bothFeetMove = StanceMatcher(true)
        val singleReach = StanceMatcher(true)
        val front = if (direction < 0) 0 else 1
        for (time in 0L..1_200L step 100L) {
            fun sample(reach: Boolean, rearMoves: Boolean = false): PoseFrame {
                val frame = batting(time)
                return frame.copy(joints = frame.joints.mapIndexed { index, joint ->
                    val position = if (reach && (index in listOf(7 + front, 9 + front, 15 + front) ||
                            rearMoves && index == 16 - front)) joint.x + direction * .08f else joint.x
                    joint.copy(x = position, confidence = if (index in 9..10) .26f else joint.confidence)
                })
            }
            val reaching = time in 800L..1_000L
            block.update(sample(reaching), time)
            bothFeetMove.update(sample(reaching, rearMoves = true), time)
            singleReach.update(sample(time == 800L), time)
            check(block.swung == (time == 900L))
            check(!bothFeetMove.swung && !singleReach.swung)
        }
    }
}
