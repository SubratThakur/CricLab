package org.netpractice.app

fun main() {
    measuresFlightAndTimingAroundTheVisibleSwing()
    scalesProjectedSpeedAndPower()
    leavesUnavailableMetricsBlank()
    preservesCalibrationWithAndWithoutDeflection()
    println("PASS: shot metrics, evidence gates, projected scale, and offline storage")
}

private const val CONTACT = 1100L
private const val ASPECT = .5625f

private val wicketReference = Wicket(Pin(.48f, .65f), Pin(.52f, .65f), Pin(.5f, .55f))

private fun measuresFlightAndTimingAroundTheVisibleSwing() {
    val centered = shotMetrics(trackedShot(), wicketReference)
    check(centered.timing == "Perfect" && centered.flight == "Grounded")
    val early = shotMetrics(trackedShot(peakMs = -90).copy(shot = Shot(aerial = true)), wicketReference)
    check(early.timing == "Early" && early.flight == "Lofted")
    check(shotMetrics(trackedShot(peakMs = 90), wicketReference).timing == "Late")
    check(shotMetrics(trackedShot(peakMs = 30), wicketReference).timing == null)
}

private fun scalesProjectedSpeedAndPower() {
    val analysis = trackedShot()
    val metrics = shotMetrics(analysis, wicketReference)
    check(metrics.batSpeed == "≈ 7 m/s")
    check(metrics.power == 17)
    val noScale = shotMetrics(analysis)
    check(noScale.timing == "Perfect" && noScale.flight == "Grounded")
    check(noScale.batSpeed == null && noScale.power == null)
    val fastExit = analysis.copy(ball = (0..4).map { i ->
        TrackPoint(CONTACT + i * 30L, .03f + i * .24f, .72f, .9f)
    })
    check(shotMetrics(fastExit, wicketReference).power == 100)
}

private fun leavesUnavailableMetricsBlank() {
    val analysis = trackedShot()
    check(shotMetrics(analysis.copy(contactMs = null), wicketReference) == ShotMetrics())
    check(shotMetrics(analysis.copy(confidence = .5f), wicketReference) == ShotMetrics())
    check(shotMetrics(analysis.copy(shot = null), wicketReference) == ShotMetrics())
    val noAspect = shotMetrics(analysis.copy(frameAspect = null), wicketReference)
    check(noAspect.timing == null && noAspect.power == null && noAspect.batSpeed == null)
    check(noAspect.flight == "Grounded")
    val sparse = analysis.copy(
        bat = List(12) { analysis.bat.first() } + analysis.bat.last().copy(confidence = .1f),
        ball = analysis.ball.take(2),
    )
    val metrics = shotMetrics(sparse, wicketReference)
    check(metrics.timing == null && metrics.power == null && metrics.batSpeed == null)
    val interrupted = analysis.copy(ball = analysis.ball.mapIndexed { index, point ->
        if (index == 2) point.copy(y = .2f) else point
    })
    check(shotMetrics(interrupted, wicketReference).power == null)
}

private fun preservesCalibrationWithAndWithoutDeflection() {
    val analysis = trackedShot()
    val deflection = ClipAnalysis(deflectionMs = CONTACT, frameAspect = ASPECT)
    for (saved in listOf(analysis, deflection, analysis.copy(frameAspect = null))) {
        check(AnalysisCodec.decode(AnalysisCodec.encode(saved)) == saved)
    }
}

private fun trackedShot(peakMs: Int = 0): ClipAnalysis {
    var x = .12f
    val bat = (-180..180 step 30).map { offset ->
        if (offset > -180) x += when (kotlin.math.abs(offset - 15 - peakMs)) {
            15 -> .05f
            45 -> .025f
            else -> .012f
        }
        TrackPoint(CONTACT + offset, x, .6f, .9f)
    }
    val ball = (0..4).map { i ->
        TrackPoint(CONTACT + i * 30L, .34f + i * .038f, .72f, .9f)
    }
    return ClipAnalysis(ball, bat, Shot(distance = 29.0), .8f, contactMs = CONTACT, frameAspect = ASPECT)
}
