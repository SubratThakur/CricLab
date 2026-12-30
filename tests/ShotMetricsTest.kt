package org.netpractice.app

fun main() {
    val blade = SwingObservation(SwingEffort(SwingEffortBand.STRONG, 11.0), null,
        power = 62, markerOffsetMs = -80, source = SwingSource.BAT_TRACK)
    val hands = blade.copy(source = SwingSource.WRIST_POSE, power = 43, bearing = 41.0, markerOffsetMs = -160)
    val combined = checkNotNull(withWristBearing(blade, hands))
    check(combined.power == 62 && combined.markerOffsetMs == -80 && combined.bearing == 41.0)
    check(withWristBearing(blade, hands.copy(markerOffsetMs = 200)) == null)
    check(withWristBearing(blade, hands.copy(markerOffsetMs = null)) == null)
    check(withWristBearing(blade.copy(bearing = 315.0), hands) == null)
    measuresFlightAndTimingAroundTheVisibleSwing()
    scalesProjectedSpeedAndPower()
    leavesUnavailableMetricsBlank()
    estimatesSwingWithoutBallOrWicket()
    handlesDistantAndDelayedSwings()
    checksTruncatedFinishes()
    prefersCoherentBladeMotionWithPoseScale()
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

private fun estimatesSwingWithoutBallOrWicket() {
    val analysis = swingClip()
    val atMarker = requireNotNull(observeSwing(analysis))
    check(atMarker.source == SwingSource.WRIST_POSE)
    check(atMarker.timing == "Perfect" && atMarker.markerOffsetMs == 0)
    check(requireNotNull(atMarker.power) in 30..60)
    check(shotMetrics(analysis) == ShotMetrics())
    check(observeSwing(analysis.copy(contactMs = CONTACT))?.timing == "Perfect")
    check(observeSwing(analysis.copy(contactMs = CONTACT + 80))?.timing == "Early")
    check(observeSwing(analysis.copy(contactMs = CONTACT - 80))?.timing == "Late")
    val shiftedMarker = analysis.copy(technique = analysis.technique?.copy(eventMs = CONTACT - 80))
    check(observeSwing(shiftedMarker)?.markerOffsetMs == 80)
    check(observeSwing(shiftedMarker)?.timing == "Late")
    val stronger = requireNotNull(observeSwing(swingClip(wristTravel = .16f)))
    check(requireNotNull(stronger.power) > requireNotNull(atMarker.power))
    val weak = requireNotNull(observeSwing(swingClip(wristTravel = .03f)))
    check(weak.power == null && weak.timing == null && weak.markerOffsetMs == null)
    check(observeSwing(swingClip(wristTravel = 0f)) == null)
    check(observeSwing(analysis.copy(deflectionMs = CONTACT))?.power == null)
    val isolated = analysis.copy(poses = analysis.poses.filter { it.timeMs !in CONTACT - 45..CONTACT + 45 })
    check(observeSwing(isolated) == null)
    val paired = isolated.copy(poses = isolated.poses.map { frame ->
        frame.copy(joints = frame.joints.mapIndexed { i, joint ->
            if (i in 7..8) joint.copy(y = (frame.joints[9].y + .5f)/2) else joint
        })
    })
    val bridged = requireNotNull(observeSwing(paired))
    check(bridged.source == SwingSource.ARM_PATH && bridged.bearing == 0.0 &&
        bridged.power != null && bridged.markerOffsetMs == null && bridged.timing == null)
    check(observeSwing(paired.copy(deflectionMs = CONTACT)) == null)
    val sustained = analysis.copy(poses = analysis.poses.map { pose ->
        val phase = ((pose.timeMs - CONTACT + 320) / 640f).coerceIn(0f, 1f)
        pose.copy(joints = pose.joints.mapIndexed { i, joint ->
            if (i in 9..10) joint.copy(y = .60f - .12f * phase) else joint
        })
    })
    val noDistinctPeak = requireNotNull(observeSwing(sustained))
    check(noDistinctPeak.power != null && noDistinctPeak.markerOffsetMs == null)
}

private fun prefersCoherentBladeMotionWithPoseScale() {
    val analysis = swingClip()
    val bat = (-340..340 step 20).map { t ->
        val phase = ((t + 80) / 160f).coerceIn(0f, 1f)
        TrackPoint(CONTACT + t, .52f, .72f - .19f * phase, .9f)
    }
    val withBlade = analysis.copy(bat = bat)
    val proxy = requireNotNull(observeSwing(withBlade))
    check(proxy.source == SwingSource.BAT_TRACK)
    check(requireNotNull(proxy.power) >= 50 && proxy.markerOffsetMs == 0 && proxy.timing == "Perfect")
    check(observeSwing(withBlade.copy(contactMs = CONTACT + 80))?.timing == "Early")
    check(observeSwing(withBlade.copy(bat = bat.map { it.copy(y = .60f) }))?.source == SwingSource.WRIST_POSE)
    check(observeSwing(withBlade.copy(bat = bat.map { it.copy(x = .99f, y = .05f) }))?.source == SwingSource.WRIST_POSE)
    check(observeSwing(withBlade.copy(bat = listOf(bat.first(), bat.last())))?.source == SwingSource.WRIST_POSE)
}

private fun swingClip(wristTravel: Float = .10f): ClipAnalysis {
    val poses = (-340..340 step 20).map { shift ->
        val phase = ((shift + 80) / 160f).coerceIn(0f, 1f)
        PoseFrame(CONTACT + shift, List(17) { index ->
            val y = when (index) {
                5, 6 -> .50f
                9, 10 -> .60f - wristTravel * phase
                15, 16 -> .77f
                else -> .60f
            }
            // Whole-body translation carries the hands without adding any swing effort.
            Joint(.38f + .14f * phase, y, .9f)
        })
    }
    val report = TechniqueReport(null, "", null, null, null, null, "", "", CONTACT, poses.size)
    return ClipAnalysis(poses = poses, frameAspect = ASPECT, technique = report)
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

private fun handlesDistantAndDelayedSwings() {
    val raw = swingClip()
    fun distant(scale: Float, confidence: Float = .9f) = raw.copy(poses = raw.poses.map { frame ->
        frame.copy(joints = frame.joints.map { j ->
            Joint(.5f + (j.x - .5f)*scale, .5f + (j.y - .5f)*scale, confidence)
        })
    })
    val small = distant(.42f)
    // The classifier's trained normalization and torso gate stay unchanged.
    check(cricketPoseFeatures(small.poses.first(), ASPECT) == null)
    val visible = requireNotNull(observeSwing(small))
    check(visible.bearing == 0.0 && visible.markerOffsetMs == 0)
    check(visible.power == observeSwing(raw)?.power)
    check(observeSwing(distant(.25f)) == null)
    check(observeSwing(distant(.42f, .2f)) == null)
    check(observeSwing(small.copy(deflectionMs = CONTACT)) == null)
    val delayed = raw.copy(poses = raw.poses.map { frame ->
        frame.copy(timeMs = frame.timeMs + 300L, joints = frame.joints.mapIndexed { i, joint ->
            if (i in 7..8) joint.copy(y = (frame.joints[9].y + .5f)/2) else joint
        })
    })
    val motion = requireNotNull(observeSwing(delayed))
    check(motion.source == SwingSource.ARM_PATH && motion.suggestion?.family == "Drive")
    check(requireNotNull(motion.markerOffsetMs) in 280..320)
    check(shotMetrics(delayed) == ShotMetrics())
    // A marked contact always takes priority over a later swing.
    check(observeSwing(delayed.copy(contactMs = CONTACT)) == null)
}

private fun checksTruncatedFinishes() {
    val raw = swingClip()
    fun samples(centers: List<Int>, scale: Float, at: (Int, Int) -> Pair<Float, Float>) =
        raw.copy(poses = centers.flatMap { center ->
            (-20..20 step 10).map { delta ->
                PoseFrame(CONTACT + center + delta, List(17) { index ->
                    val (x,y) = when (index) {
                        5,6 -> 0f to -1f
                        7,8,9,10 -> at(center,index)
                        else -> 0f to 0f
                    }
                    Joint(.50f + scale*x/ASPECT, .50f + scale*y, .9f)
                })
            }
        })
    val hold = samples(listOf(-80,0,80,160,240), .04f) { t, _ ->
        0f to if (t <= 0) 0f else -1f
    }
    val high = requireNotNull(observeSwing(hold))
    check(high.suggestion?.family == "Drive" && high.power != null && high.markerOffsetMs == null)
    check(observeSwing(hold.copy(poses = hold.poses.dropLast(5))) == null)
    fun cross(side: Float, elbow: Boolean) = samples(listOf(80,160,240), .10f) { t, i ->
        val x = when (t) {
            80 -> 1.5f
            160 -> 1.1f
            else -> .3f
        }
        (if (i >= 9) side * x else if (elbow) side * x * .7f else 0f) to -.2f
    }
    for (side in listOf(-1f,1f)) {
        val motion = requireNotNull(observeSwing(cross(side, true)))
        check(motion.bearing == if (side > 0) 90.0 else 270.0)
        check(motion.suggestion?.family == "Cut or pull" && motion.markerOffsetMs == null)
        check(observeSwing(cross(side, false)) == null)
    }
}
