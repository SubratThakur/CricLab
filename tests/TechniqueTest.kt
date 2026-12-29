package org.netpractice.app

fun main() {
    checkRecognitionEvidence()
    checkHandPattern()
    checkBundledPoseModel()
    val guide = Wicket(Pin(.465f, .8f), Pin(.535f, .8f), Pin(.5f, .6f))
    val event = 3000L
    fun path(dx: Float, dy: Float, start: Float = .65f) = (0..3).map { i ->
        TrackPoint(event + i * 40, .5f + dx * i / 3, start + dy * i / 3, .85f)
    }
    val drive = ClipAnalysis(ball = path(.1f, .1f), bat = path(.03f, -.16f),
        shot = Shot(10.0, 32.0), confidence = .9f, contactMs = event)
    fun report(data: ClipAnalysis, poses: List<PoseFrame> = emptyList()) =
        analyzeTechnique(poses, data, guide, 2900L, 1f)
    val straight = report(drive)
    check(straight.stroke == "Possible straight drive" && straight.eventMs == event)
    check(straight.posePattern == null && straight.displayStroke == straight.stroke)
    check(straight.posture == null && straight.footwork == null && straight.transfer == null)
    check(straight.swing?.contains("wicket heights") == true)
    check(report(drive.copy(shot = Shot(350.0, 32.0))).stroke == straight.stroke)
    check(report(drive.copy(shot = Shot(325.0, 43.0))).stroke == "Possible angled drive")
    val loft = report(drive.copy(shot = Shot(24.0, 52.0, aerial = true), ball = path(-.1f, -.14f)))
    check(loft.stroke == "Possible lofted drive" && loft.drill != straight.drill)
    val block = drive.copy(shot = Shot(0.0, 5.0), bat = path(.02f, -.04f))
    check(report(block).stroke == "Possible defensive block")
    val square = drive.copy(shot = Shot(293.0, 36.0), bat = path(.16f, -.02f))
    check(report(square).stroke == "Possible cut or pull")
    val low = square.copy(ball = path(.1f, .02f, .74f))
    check(report(low).stroke == null) // No knee bend evidence to support a sweep.
    fun pose(time: Long, shifted: Boolean): PoseFrame {
        val joints = MutableList(17) { Joint(0f, 0f, 0f) }
        val offset = if (shifted) .09f else 0f
        for (side in 0..1) {
            val x = .42f + side * .12f
            joints[5 + side] = Joint(x + offset, .30f, .9f)
            joints[11 + side] = Joint(x + offset, .50f, .9f)
            joints[13 + side] = Joint(x + .19f, .50f, .9f)
            joints[15 + side] = Joint(x + .19f, .76f, .9f)
        }
        return PoseFrame(time, joints)
    }
    val poses = listOf(-800, -720, -640, -80, 0, 80).map { pose(event + it, it >= -80) }
    val sweep = report(low, poses)
    check(sweep.stroke == "Possible sweep" && sweep.poseFrames == 6)
    check(sweep.posture?.contains("90°") == true && sweep.footwork != null)
    check(sweep.transfer?.contains("pressure") == true)
    val shifted = report(drive, poses)
    check(shifted.feedback.contains("hips shifted") && shifted.drill != straight.drill)
    val markerOnly = analyzeTechnique(poses, drive.copy(contactMs = null), guide, event)
    check(markerOnly.feedback.contains("selected frame"))
    check(!markerOnly.feedback.contains("finish"))
    val noGuide = analyzeTechnique(poses, drive, null, event)
    check(noGuide.stroke == null && noGuide.swing?.contains("torso lengths") == true)
    val unclear = report(ClipAnalysis())
    check(unclear.stroke == null && unclear.eventMs == 2900L && unclear.evidence.contains("marker"))
    check(unclear.swing == null && unclear.feedback.contains("too little"))
    check(unclear.posePattern == null && unclear.displayStroke == "Shot unclassified")
    check(report(drive.copy(contactMs = null)).stroke == null)
    check(report(drive.copy(confidence = .60f)).stroke == null)
    check(report(drive.copy(ball = emptyList())).stroke == null)
    check(report(drive.copy(bat = drive.bat.take(2))).stroke == null)
    check(report(drive.copy(bat = drive.bat.map { it.copy(confidence = .1f) })).stroke == null)
    check(report(drive.copy(shot = Shot(110.0, 20.0))).stroke == null)
    println("PASS: six tentative stroke families, missing evidence, marker fallback and individualized coaching")
}

/** Synthetic regression inputs for the bundled weights, not examples of shot accuracy. */
private fun checkBundledPoseModel() {
    fun movement(height: Float) = (-1..1).map { step ->
        val handX = .4f + step * .03f
        val handY = height - step * .02f
        val joints = MutableList(17) { Joint(.5f, .25f, .9f) }
        for (side in 0..1) {
            val sign = side * 2 - 1
            val shoulderX = .5f + .06f * sign
            joints[5 + side] = Joint(shoulderX, .35f, .9f)
            joints[7 + side] = Joint((handX + shoulderX) / 2, (.35f + handY) / 2 + .035f, .9f)
            joints[9 + side] = Joint(handX + .01f * sign, handY, .9f)
            joints[11 + side] = Joint(.5f + .05f * sign, .55f, .9f)
            joints[13 + side] = Joint(.5f + .08f * sign, .69f, .9f)
            joints[15 + side] = Joint(.5f + .1f * sign, .86f, .9f)
        }
        PoseFrame(3000L + step * 100, joints)
    }
    val sample = movement(.4f)
    check(analyzeTechnique(sample, ClipAnalysis(), null, 3000L).posePattern == null)
    val fast = sample.mapIndexed { i, pose ->
        pose.copy(joints = pose.joints.mapIndexed { j, point ->
            if (j in 9..10) point.copy(x = .48f + (i - 1) * .12f, y = .39f + (i - 1) * .035f)
            else point
        })
    }
    check(hasMarkerSwing(fast, 3000, 1f, "cut or pull"))
    check(!hasMarkerSwing(fast.map { it.copy(timeMs = 6000 - it.timeMs) }, 3000, 1f, "cut or pull"))
    val report = analyzeTechnique(sample, ClipAnalysis(contactMs = 3000L), null, 3000L)
    check(report.stroke == null && report.posePattern == "cut or pull")
    check(report.displayStroke == "Possible cut or pull (pose estimate)")
    check(predictStroke(movement(.6f), 3000L, 1f) == null)
}

private fun checkRecognitionEvidence() {
    val guide = Wicket(Pin(.465f, .8f), Pin(.535f, .8f), Pin(.5f, .6f))
    val event = 3000L
    fun track(dx: Float, dy: Float) = (0..3).map { i ->
        TrackPoint(event + i * 40, .5f + dx * i / 3, .65f + dy * i / 3, .85f)
    }
    val angled = ClipAnalysis(ball = track(.1f, .1f), bat = track(.03f, -.16f),
        shot = Shot(325.0, 43.0), confidence = .9f, contactMs = event)
    fun report(data: ClipAnalysis) = analyzeTechnique(emptyList(), data, guide, event, 1f)
    fun reversed(points: List<TrackPoint>) = points.map { it.copy(x = 1 - it.x) }
    val mirrored = angled.copy(ball = reversed(angled.ball), bat = reversed(angled.bat), shot = Shot(35.0, 43.0))
    check(report(angled).stroke == "Possible angled drive" && report(mirrored).stroke == report(angled).stroke)
    check(report(angled.copy(ball = reversed(angled.ball))).stroke == null)
    check(report(angled.copy(shot = Shot(340.0, 43.0))).stroke == null)
    check(report(angled.copy(shot = Shot(325.0, 43.0, aerial = true))).stroke == null)
    check(report(angled.copy(ball = angled.ball.take(3))).stroke == null)
    check(report(angled.copy(ball = angled.ball.map { it.copy(timeMs = event + (it.timeMs - event) * 3) })).stroke == null)
    check(report(angled.copy(ball = angled.ball.mapIndexed { i, p ->
        if (i == 1) p.copy(confidence = .2f) else p
    })).stroke == null)
    check(report(angled.copy(bat = angled.bat.map { it.copy(x = it.x + .2f) })).stroke == null)
    check(report(angled.copy(bat = angled.bat.map { it.copy(timeMs = it.timeMs + 80) })).stroke == null)
    check(report(angled.copy(ball = track(0f, .1f))).stroke == null)
}


private fun checkHandPattern() {
    fun frames(sign: Int, confidence: Float = .35f) = listOf(-300L,-151L,100L,190L).map { dt ->
        val joints = MutableList(17) { Joint(.5f,.5f,.8f) }
        for (i in 5..6) joints[i] = Joint(.5f,.3f,.8f)
        for (i in 9..10) joints[i] = Joint(.5f + sign * (if (dt < 0) -.14f else .14f),.34f,confidence)
        PoseFrame(3000 + dt,joints)
    }
    for (sign in listOf(-1,1)) {
        val path = frames(sign)
        val report = analyzeTechnique(path,ClipAnalysis(),null,3000)
        check(report.stroke == "Possible cross-bat movement" && report.feedback.contains("unconfirmed"))
        check(!crossesTorso(path.drop(1),3000,1f))
        check(!crossesTorso(frames(sign,.1f),3000,1f))
        check(!crossesTorso(path,3500,1f))
        check(!crossesTorso(frames(0),3000,1f))
        check(!crossesTorso(path.map { f -> f.copy(joints = f.joints.mapIndexed { i,j ->
            if (i in 9..10) j.copy(y=.65f) else j
        }) },3000,1f))
    }
}
