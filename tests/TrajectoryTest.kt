package org.netpractice.app

import kotlin.math.abs

fun main() {
    val guide = Wicket(Pin(.468f, .70f), Pin(.532f, .70f), Pin(.50f, .589f))
    // Upright 360 x 640, 100 pixels per metre at the wicket.
    fun point(t: Long, across: Double, h: Double) = TrackPoint(3000L + t,
        (.50 - across * 100 / 360).toFloat(), (.70 - h * 100 / 640).toFloat(), .93f)
    fun track(v: Double, side: Double, up: Double, start: Double) = (0..6).map { i ->
        val t = i * .033
        val scale = 1 - v * t / 18
        val height = (start + up * t - 4.905 * t * t).coerceAtLeast(.035)
        point(i * 33L, side * t / scale, 1.3 + (height - 1.3) / scale)
    }
    val swing = listOf(point(-33L, -.24, .3), point(0L, .0, .22), point(33L, .24, .3))
    fun analyze(ball: List<TrackPoint>, bat: List<TrackPoint> = swing, wicket: Wicket? = guide) =
        estimateShot(ball, bat, wicket, 360, 640, 3000L)
    val loft = track(22.0, 5.0, 14.0, .22)
    val estimate = analyze(loft)
    val shot = checkNotNull(estimate.shot) { estimate }
    check(shot.aerial && shot.angle in 10.0..16.0 && shot.distance in 49.0..56.0) { shot }
    check(estimate.contactMs == 3000L && estimate.confidence in 0.58f..0.95f)
    // A nearly perfect overlap one frame early is weaker evidence than
    // the coherent change in ball velocity beside the blade.
    val approach = (-3..-1).map { i -> point(i * 33L, -.15 * i, .22 + i * .03) }
    val nearMiss = listOf(approach.last(), point(0, -.10, .22), point(33, -.25, .31))
    val refined = analyze(approach + loft, nearMiss)
    check(refined.contactMs == 3000L && refined.shot == shot) { refined }
    check(analyze(loft, nearMiss.map { if (it.timeMs == 3000L) it else it.copy(confidence = .1f) }).shot == null)
    val mirror = checkNotNull(analyze(track(22.0, -5.0, 14.0, .22)).shot)
    check(mirror.angle == 360 - shot.angle && mirror.distance == shot.distance)
    val roll = track(20.0, 0.0, 0.0, .035)
    val ground = checkNotNull(analyze(roll).shot)
    check(!ground.aerial && ground.angle == 0.0 && abs(ground.distance - 50.0) <= 6) { ground }
    val drive = checkNotNull(analyze(track(24.0, 3.0, -2.0, .22)).shot)
    check(!drive.aerial && drive.angle in 3.0..14.0) { drive }
    // The classifier receives the estimator's real handedness convention and confidence.
    // Keep both branches under test without supplying a fabricated Shot or contact time.
    for (side in listOf(-1.0, 1.0)) {
        val blade = listOf(point(-33, -.12 * side, .35), point(0, .0, .22),
            point(33, .08 * side, .36), point(66, .16 * side, .58))
        for ((outgoing, expected) in listOf(
            track(22.0, 5.0 * side, 14.0, .22) to "Possible lofted drive",
            track(24.0, 3.0 * side, -2.0, .22) to "Possible straight drive",
            track(14.0, 9.0 * side, -2.0, .22) to "Possible angled drive"
        )) {
            val measured = analyze(outgoing, blade)
            val report = analyzeTechnique(emptyList(), measured, guide, 3000, 360f / 640)
            check(report.stroke == expected) { "$expected: $report ${measured.shot}" }
            val cached = measured.copy(technique = report)
            check(AnalysisCodec.decode(AnalysisCodec.encode(cached)) == cached)
        }
    }
    val pass = (-3..6).map { i -> point(i * 33L, .13 * i, .22 + .12 * i) }
    check(analyze(pass).shot == null)
    check(analyze(loft, wicket = null).shot == null)
    check(analyze(loft, emptyList()).shot == null)
    check(analyze(loft, swing.map { it.copy(timeMs = it.timeMs + 1000) }).shot == null)
    check(analyze(loft, swing.map { it.copy(x = .5f, y = .65f) }).shot == null)
    check(analyze(loft.take(3)).shot == null)
    check(analyze(loft.map { it.copy(confidence = .2f) }).shot == null)
    check(analyze(loft.map { it.copy(y = Float.NaN) }).shot == null)
    check(analyze(loft.map { it.copy(timeMs = 3000L) }).shot == null)
    check(analyze(loft.map { it.copy(x = .5f, y = .665f) }).shot == null)
    check(analyze(loft.mapIndexed { i, p -> if (i == 3) p.copy(x = .92f) else p }).shot == null)
    check(analyze(track(18.0, 5.0, 1.0, .7)).shot == null)
    // A slight lateral bend near a moving blade prompts replay. A rising path
    // in the keeper corridor adds a catch check, without inventing a wicket.
    fun deflect(dx: Double, dy: Double) = (-3..3).map { i ->
        if (i <= 0) point(i * 33L, .0, .22 + i * .09)
        else point(i * 33L, i * dx, .22 + i * dy)
    }
    val edge = analyze(deflect(.035, .065))
    check("edge" in edge.reason && "caught" !in edge.reason && edge.shot == null && edge.contactMs == null) { edge }
    val rising = deflect(-.035, .09)
    val nick = estimateShot(rising, swing, guide, 360, 640, 3000L, impactSound = true)
    check("caught behind" in nick.reason && "impact sound" in nick.reason && nick.shot == null && nick.contactMs == null)
    check(nick.deflectionMs == 3000L)
    val report = analyzeTechnique(emptyList(), nick, guide, 3220L)
    check(report.eventMs == nick.deflectionMs && report.stroke == null && report.posePattern == null)
    val flagged = nick.copy(technique = report)
    check(AnalysisCodec.decode(AnalysisCodec.encode(flagged)) == flagged)
    check(AnalysisCodec.decode(AnalysisCodec.encode(nick)) == nick)
    check("impact sound" !in estimateShot(rising, swing, guide, 360, 640, 3200L, true).reason)
    check("nick" !in analyze(rising.drop(2)).reason)
    check("nick" !in analyze(rising.map { it.copy(confidence = .45f) }).reason)
    check("nick" !in estimateShot(pass, swing, guide, 360, 640, 3000L, true).reason)

    fun leg(x: Double, confidence: Float = .9f) = PoseFrame(3000L, List(17) { index ->
        val p = point(0, x, if (index == 13) .51 else .05)
        Joint(p.x, p.y, if (index == 13 || index == 15) confidence else 0f)
    })
    val pad = analyze(deflect(.06, .01), emptyList())
    fun review(a: ClipAnalysis, pose: PoseFrame = leg(.01)) =
        reviewPadContact(a, listOf(pose), guide, 360, 640, 3000L, impactSound = true)
    val lbw = review(pad)
    check("LBW review" in lbw.reason && "impact sound" in lbw.reason && lbw.shot == null && lbw.contactMs == null)
    check(review(pad, leg(.3)) == pad && review(pad, leg(.0, .3f)) == pad)
    check(review(pad, leg(.0).copy(timeMs = 3100)) == pad)
    check(review(pad.copy(bat = swing)).reason == pad.reason)
    check(review(estimate) == estimate && review(nick) == nick)
    check("LBW" !in review(analyze(pass, emptyList())).reason)
    // A coherent sideways exit can support a side hint even without a flight fit.
    val across = ClipAnalysis(ball = deflect(.14, .01), bat = swing, frameAspect = 360f / 640,
        technique = TechniqueReport(null, "", null, null, null, null, "", "", 3000L, 0))
    check(outgoingSide(across, guide, BattingHand.RIGHT) == "Off side")
    check(bladeTurn(across, guide, BattingHand.RIGHT)?.timeMs == 3000L)
    check(bladeTurn(across.copy(ball = pass), guide, BattingHand.RIGHT) == null)
    check(outgoingSide(across, guide, BattingHand.LEFT) == "Leg side")
    check(outgoingSide(across, null, BattingHand.RIGHT) == null)
    val pose = PoseFrame(3000L, List(17) { joint ->
        Joint(if (joint == 15) .44f else if (joint == 16) .56f else .5f,
            when (joint) {
                5,6 -> .45f
                11,12 -> .55f
                else -> .70f
            }, .9f)
    })
    check(outgoingSide(across.copy(poses = listOf(pose)), null, BattingHand.RIGHT) == "Off side")
    val partial = listOf(-30L,0L,30L).map { dt ->
        pose.copy(timeMs = 3000L+dt, joints = pose.joints.mapIndexed { i, j ->
            if (i == 16) j.copy(confidence = .1f) else j })
    }
    check(outgoingSide(across.copy(poses = partial), null, BattingHand.RIGHT) == "Off side")
    check(outgoingSide(across.copy(poses = partial.take(2)), null, BattingHand.RIGHT) == null)
    check(outgoingSide(across.copy(poses = partial, ball = pass), null, BattingHand.RIGHT) == null)
    check(outgoingSide(across.copy(ball = pass), guide, BattingHand.RIGHT) == null)
    check(outgoingSide(across.copy(ball = across.ball.take(5)), guide, BattingHand.RIGHT) == null)
    check(outgoingSide(across.copy(deflectionMs = 3000L), guide, BattingHand.RIGHT) == null)
    check(outgoingSide(across.copy(bat = emptyList()), guide, BattingHand.RIGHT) == null)
    check(outgoingSide(across.copy(shot = shot), guide, BattingHand.RIGHT) == null)
    check(outgoingSide(across.copy(contactMs = 3300L), guide, BattingHand.RIGHT) == null)
    check(outgoingSide(across.copy(ball = across.ball.map { it.copy(confidence = .2f) }), guide, BattingHand.RIGHT) == null)
    check("LBW" !in review(analyze(deflect(.0, -.07), emptyList())).reason)
    println("PASS: calibrated ground and aerial tracks, field direction, range and uncertain motion")
}
