package org.netpractice.app

import java.nio.file.Files

fun main() {
    val root = Files.createTempDirectory("shot-review").toFile()
    try {
        val store = SessionStore(root)
        checkCorrectionConsistency(store)
        checkContactCorrection(store)
        checkRunCorrection(store)
        checkSwingSuggestions(store)
        val edits = ShotEdits("Drive","Perfect",0,"Grounded")
        check(ShotEdits.decode(edits.encode()) == edits)
        check(ShotEdits.decode("Drive|Late|120|Lofted") == null)
        check(ShotEdits.decode("Drive|Early|x|Lofted") == null)
        for (mode in listOf("legacy","guest","personal","match","guest match")) {
            val dir = store.newSession(verify = "match" in mode, guest = "guest" in mode,
                hand = if (mode == "legacy") null else BattingHand.LEFT)
            val clip = store.nextClip(dir).apply { writeText("video") }
            fun session() = store.sessions().single { clip in it.clips }
            fun review() = session().reviews(CalibrationSummary(store)).single()
            check(store.saveReview(session(),0,edits) == ("match" !in mode))
            check(store.saveReview(session(),0,ShotEdits()))
            check(store.recordAnalysis(clip, ClipAnalysis(shot=Shot(0.0,38.0,true),confidence=.9f, contactMs=750)))
            check(review().flight == "Lofted")
            val report = TechniqueReport(null,"",null,null,null,null,"","",750,0)
            check(store.recordAnalysis(clip, ClipAnalysis(technique = report)))
            check(session().analysis(0)!!.needsReviewRefresh)
            check(store.recordAnalysis(clip, ClipAnalysis(frameAspect = .56f)))
            val enriched = session().analysis(0)!!
            check(!enriched.needsReviewRefresh && enriched.technique == report && enriched.shot?.aerial == true)
            check(store.saveReview(session(),0,edits))
            check(review().edits == edits && review().power == 0)
            check(!store.saveReview(session(),0,edits.copy(power=101)))
            if (mode == "personal") check(dir.shotLabels()[clip.name] == "Drive")
            if ("match" in mode) check(MatchLedger.records(dir)[clip.name]?.actualStroke == "Drive")
            check(store.deleteVideos(session(),setOf(0)) == 1)
            check(store.saveShot(session(),0,Shot(0.0,60.0)))
            check(review().edits == edits)
            check(store.saveReview(session(),0,edits.copy(timing="Late", power=100)))
            check("Mean power rating 100/100" in listOf(review()).reviewSummary())
            check(store.saveReview(session(),0,ShotEdits()))
            // Reset respects the latest explicitly saved virtual flight.
            check(review().edits == ShotEdits() && review().flight == "Grounded")
            check(session().shot(0)?.distance == 60.0)
            check(store.delete(session()))
        }
        println("PASS: wrist suggestions, reversible direct runs, synchronized flight, frozen match predictions, rollback and reset")
    } finally { root.deleteRecursively() }
}

private fun checkSwingSuggestions(store: SessionStore) {
    val event = 900L
    val poses = (-350..350 step 20).map { t ->
        val wrist = .60f - .10f * ((t + 80) / 160f).coerceIn(0f, 1f)
        PoseFrame(event + t, List(17) { i ->
            Joint(.5f, when (i) {
                5, 6 -> .5f
                9, 10 -> wrist
                else -> .6f
            }, .9f)
        })
    }
    val report = TechniqueReport(null, "", null, null, null, null, "", "", event, poses.size)
    val raw = ClipAnalysis(poses = poses, frameAspect = .56f, technique = report)
    val motion = requireNotNull(swingSuggestion(raw))
    check(motion == SwingSuggestion("Drive", "Perfect", "near"))
    fun wristTravel(multiplier: Float) = poses.map { frame ->
        frame.copy(joints = frame.joints.mapIndexed { i, joint ->
            if (i in 9..10) joint.copy(y = .60f + multiplier * (joint.y - .60f)) else joint
        })
    }
    val light = requireNotNull(observeSwing(raw.copy(poses = wristTravel(.55f), contactMs = event)))
    val moderate = requireNotNull(observeSwing(raw))
    val strong = requireNotNull(observeSwing(raw.copy(poses = wristTravel(1.8f))))
    check(light.effort.band == SwingEffortBand.LIGHT)
    check(moderate.effort.band == SwingEffortBand.MODERATE)
    check(strong.effort.band == SwingEffortBand.STRONG)
    check(light.effort.peakTorsoLengthsPerSecond < moderate.effort.peakTorsoLengthsPerSecond)
    check(strong.effort.peakTorsoLengthsPerSecond > moderate.effort.peakTorsoLengthsPerSecond)
    check(moderate.effort.peakTorsoLengthsPerSecond in 5.8..5.9)
    check(swingSuggestion(raw.copy(technique = report.copy(eventMs = event + 80)))?.markerMotion == "before")
    check(swingSuggestion(raw.copy(technique = report.copy(eventMs = event - 80)))?.markerMotion == "after")
    check(swingSuggestion(raw.copy(contactMs = event))?.timing == "Perfect")
    check(swingSuggestion(raw.copy(contactMs = event + 80))?.timing == "Early")
    check(swingSuggestion(raw.copy(contactMs = event - 80))?.timing == "Late")
    check(swingSuggestion(raw.copy(deflectionMs = event)) == null)
    check(swingSuggestion(raw.copy(poses = poses.take(5))) == null)
    check(swingSuggestion(raw.copy(poses = poses.map { poses.first().copy(timeMs = it.timeMs) })) == null)
    check(observeSwing(raw.copy(poses = poses.take(5))) == null)
    check(observeSwing(raw.copy(poses = poses.map { poses.first().copy(timeMs = it.timeMs) })) == null)
    // Low gloved reach needs an observed drop in hip height for a sweep.
    val across = poses.map { f ->
        val fraction = ((f.timeMs - event + 80) / 160f).coerceIn(0f, 1f)
        f.copy(joints = f.joints.mapIndexed { i, j -> when (i) {
            9, 10 -> j.copy(x = .5f - .18f * fraction, y = .61f)
            15, 16 -> j.copy(y = .77f - .10f * fraction)
            else -> j
        } })
    }
    check(swingSuggestion(raw.copy(poses = across))?.family == "Sweep")
    val standing = across.map { f -> f.copy(joints = f.joints.mapIndexed { i, j ->
        if (i >= 15) j.copy(y = .77f) else j
    }) }
    check(swingSuggestion(raw.copy(poses = standing))?.family == "Cut or pull")
    val shuffle = raw.copy(poses = wristTravel(.3f))
    val weak = requireNotNull(observeSwing(shuffle))
    check(weak.suggestion == null && weak.effort.band == SwingEffortBand.LIGHT)
    check(weak.bearing == null && weak.power == null)
    check(moderate.bearing == 0.0)
    val sideways = raw.copy(poses = standing)
    check(observeSwing(sideways)?.bearing == 90.0)
    val mirrored = standing.map { frame ->
        frame.copy(joints = frame.joints.map { it.copy(x = 1f - it.x) })
    }
    check(observeSwing(raw.copy(poses = mirrored))?.bearing == 270.0)
    for (hand in BattingHand.entries) {
        val sessionDir = store.newSession(hand = hand)
        val delivery = store.nextClip(sessionDir).apply { writeText("video") }
        check(store.recordAnalysis(delivery, sideways))
        val session = store.sessions().single { delivery in it.clips }
        val wheel = practiceOverview(listOf(session))
        check(wheel.shots.single().shot.angle == 90.0 && wheel.total.scoredBalls == 1)
        check(session.isEstimated(0) && session.isProjected(0))
        check(session.reviews(CalibrationSummary(store)).single().name == "Cut or pull")
        check(store.saveReview(session, 0, ShotEdits(name = "Sweep")))
        val corrected = store.sessions().single { delivery in it.clips }
        check(wheelAngle(corrected.shot(0)!!.angle, hand) == 270.0)
        check(store.saveReview(session, 0, ShotEdits(name = "No shot")))
        check(session.shot(0) == null && sessionDir.shotLabels().isEmpty())
        check(store.saveReview(session, 0, ShotEdits()))
        check(session.isProjected(0))
        check(store.saveShot(session, 0, Shot(30.0, 40.0)))
        check(!session.isProjected(0) && session.shot(0)?.angle == 30.0)
        check(store.saveShot(session, 0, null))
        check(session.shot(0) == null)
        check(store.delete(session))
    }
    val dir = store.newSession()
    val clip = store.nextClip(dir).apply { writeText("video") }
    check(store.recordAnalysis(clip, raw))
    fun reload() = SessionStore(store.root).sessions().single { clip in it.clips }
    fun review() = reload().reviews(CalibrationSummary(store)).single()
    check(review().suggested == "Drive" && review().timing == "Perfect" && review().timingSource == "swing vs marker")
    check(review().swingEffort == moderate.effort && review().power == moderate.power)
    check(review().flight == "Grounded" && review().metrics?.batSpeed == null)
    check(review().markerOffsetMs == 0 && review().power != null)
    val auto = requireNotNull(reload().result(0))
    val distance = requireNotNull(reload().shot(0)).distance
    check(review().connection == "Unconfirmed" && reload().scorecard().scoredBalls == 1)
    val practice = practiceOverview(listOf(reload()))
    check(practice.shots.single().result == auto && practice.total.runs == auto.toInt())
    check(practice.estimatedBalls == 1 && practice.strikeRate != null)
    check(store.saveReview(reload(), 0, ShotEdits(runs = 0)))
    check(reload().result(0) == "0" && !reload().isEstimated(0) && reload().shot(0)?.distance == distance)
    check(store.saveReview(reload(), 0, ShotEdits(name = "No shot")))
    check(reload().shot(0) == null && reload().result(0) == null)
    val contact = ShotEdits(contactMs = event)
    check(store.saveReview(reload(), 0, contact))
    check(review().timing == "Perfect" && review().timingSource == "wrist pose estimate")
    check(review().power == moderate.power && reload().rawAnalysis(0) == raw)
    val edits = ShotEdits("Sweep", "Late", power = 42, runs = 1)
    check(store.saveReview(reload(), 0, edits))
    check(review().name == "Sweep" && review().timing == "Late" && reload().result(0) == "1")
    check(!reload().isEstimated(0) && reload().isProjected(0))
    check(review().power == 42 && review().powerSource == "rating" && "Swing effort" !in review().summary)
    check(reload().rawAnalysis(0) == raw && reload().shot(0)!!.distance < distance)
    check(store.saveReview(reload(), 0, ShotEdits(), edits))
    check(reload().isEstimated(0) && reload().result(0) == auto && review().power == moderate.power)
    check("wrist pose swing estimate" in review().summary)
    check(store.setCall(reload(), 0, BallCall.WIDE))
    check(reload().result(0) == null && review().swingEffort == null)
    check(store.setCall(reload(), 0, BallCall.HEIGHT))
    check(reload().displayResult(0) == "NBH+$auto")
    check(store.setCall(reload(), 0, null))
    check(store.saveShot(reload(), 0, null))
    check(reload().result(0) == null)
    check(store.recordAnalysis(clip, raw, refresh = true))
    check(reload().result(0) == null)
    check(store.delete(reload()))

    val weakClip = store.nextClip(store.newSession()).apply { writeText("video") }
    check(store.recordAnalysis(weakClip, shuffle))
    val weakSession = store.sessions().single { weakClip in it.clips }
    val weakReview = weakSession.reviews(CalibrationSummary(store)).single()
    check(weakReview.swingEffort == weak.effort)
    check(weakReview.suggested == null && weakReview.timing == null)
    check(weakSession.result(0) == null && weakSession.shot(0) == null)
    check(store.delete(weakSession))
}

private fun checkRunCorrection(store: SessionStore) {
    val dir = store.newSession(hand = BattingHand.RIGHT)
    val clip = store.nextClip(dir).apply { writeText("video") }
    fun reload() = SessionStore(store.root).sessions().single { clip in it.clips }
    val corrected = ShotEdits("Drive", "Late", runs = 2)
    check(ShotEdits.decode(corrected.encode()) == corrected)
    check(ShotEdits.decode(corrected.copy(contactMs = 0).encode()) == corrected.copy(contactMs = 0))
    check(ShotEdits.decode("Drive|Late||||5") == null)
    check(ShotEdits.decode("Drive|Late||||wrong") == null)
    check(store.saveReview(reload(), 0, corrected))
    val session = reload()
    check(session.shot(0) == null && session.result(0) == "2")
    check(session.scorecard() == Scorecard(2,0,1,1,0,0))
    val overview = practiceOverview(listOf(session))
    check(overview.shots.isEmpty() && overview.strikeRate == 200.0)
    check(store.setCall(session, 0, BallCall.WIDE))
    check(session.result(0) == null && session.scorecard().runs == 0)
    check(!store.saveReview(session, 0, corrected.copy(runs = 3)))
    check(store.setCall(session, 0, BallCall.HEIGHT))
    check(session.displayResult(0) == "NBH+2")
    check(store.setCall(session, 0, null))
    val shot = Shot(distance = 80.0, aerial = true)
    check(store.recordAnalysis(clip, ClipAnalysis(shot = shot)))
    val late = reload()
    check(late.result(0) == "2" && !late.isEstimated(0))
    check(late.shot(0) == shot && late.previewFlight(0, null)?.result == "6")
    check(practiceOverview(listOf(late)).shots.single().result == "2")
    check(store.saveReview(late, 0, corrected.copy(runs = null), corrected))
    check(late.result(0) == "6" && late.isEstimated(0))
    check(store.saveReview(late, 0, corrected))
    check(store.saveShot(late, 0, Shot(wicket = true)))
    check(late.result(0) == "W" && !store.saveReview(late, 0, corrected))
    check(store.saveShot(late, 0, null))
    check(reload().result(0) == null)
    check(store.delete(late))
    val match = store.newSession(verify = true)
    val delivery = store.nextClip(match).apply { writeText("video") }
    val verification = store.sessions().single { delivery in it.clips }
    check(!store.saveReview(verification, 0, ShotEdits(runs = 6)))
    check(store.saveReview(verification, 0, ShotEdits(timing = "Early")))
    check(MatchLedger.records(match).isEmpty())
    check(store.delete(verification))
}


private fun checkCorrectionConsistency(store: SessionStore) {
    val field = listOf(FieldPosition(0.0, 8.0))
    val dir = store.newSession(70, field, verify = true)
    val clip = store.nextClip(dir, revision = 1).apply { writeText("fixture") }
    fun reload() = SessionStore(store.root).sessions().single { clip in it.clips }
    fun current() = reload().reviews(CalibrationSummary(store)).single()
    val original = Shot(0.0, 80.0, true)
    check(store.recordAnalysis(clip, ClipAnalysis(shot = original, confidence = .9f, contactMs = 150)))
    val session = reload()
    check(session.scorecard().sixes == 1)
    check(session.previewFlight(0, "Grounded")?.result == "0")
    check(session.previewFlight(0, null)?.result == "6" && session.result(0) == "6")
    check(MatchLedger.prepare(clip, session.scoring, 70)?.suggestion == "6")
    check(MatchLedger.confirm(clip, "WD"))
    val frozen = MatchLedger.records(dir).getValue(clip.name)
    check(store.saveField(session, emptyList()))
    val correction = ShotEdits("Drive", "Early", 5, "Grounded")
    check(store.saveReview(session, 0, correction))
    check(session.scorecard() == Scorecard(0, 0, 1, 1, 0, 0))
    check(session.shotField(0) == field && session.outcome(0)?.rule == ShotRule.FIELD_STOP)
    check(session.shot(0) == original.copy(aerial = false) && session.analysis(0)?.shot == original)
    check(reload().scorecard() == session.scorecard() && current().edits == correction)
    check(MatchLedger.records(dir).getValue(clip.name) == frozen.copy(actualStroke = "Drive"))
    check(!store.saveReview(session, 0, ShotEdits(), expected = ShotEdits()))
    check(current().edits == correction)
    val report = TechniqueReport("Possible straight drive","",null,null,null,null,"","",150,0)
    check(store.recordAnalysis(clip, ClipAnalysis(shot = Shot(), technique = report, frameAspect = .56f)))
    check(current().suggested == null && current().name == "Drive")
    check(reload().result(0) == "0")
    check(store.saveReview(session, 0, correction.copy(flight = null)))
    check(session.result(0) == "6" && session.isEstimated(0))
    check(store.saveReview(session, 0, ShotEdits()))
    check(MatchLedger.records(dir).getValue(clip.name) == frozen)
    val stale = reload()
    check(store.saveShot(session, 0, original, useCurrentField = true))
    check(!store.saveReview(stale, 0, correction, expected = ShotEdits()))
    check(stale.shotField(0)?.isEmpty() == true)
    check(store.saveField(session, field))
    check(store.saveReview(session, 0, correction))
    check(session.result(0) == "4" && session.shotField(0)?.isEmpty() == true)
    check(session.scorecard().fours == 1 && !session.isEstimated(0))
    check(store.saveShot(session, 0, original.copy(wicket = true), previewField = session.shotField(0)))
    check(current().flight == "Lofted" && current().edits.flight == null && current().power == 5)
    check(store.saveReview(session, 0, correction))
    check(session.result(0) == "W" && session.shot(0)?.aerial == false)
    check(store.saveShot(session, 0, null))
    check(store.saveReview(session, 0, ShotEdits()))
    check(reload().scorecard().scoredBalls == 0 && reload().shot(0) == null)
    check(MatchLedger.records(dir).getValue(clip.name) == frozen)
    check(verifiedSummary(listOf("1", "W", "WD", "6", "LB")) ==
        "Verified · 7 bat runs · 1 wicket · 2 extras recorded · 5 logged · 4 legal")
    check(store.delete(session))

    // An annotation without an outgoing track must never create a score.
    val personal = store.newSession(hand = BattingHand.RIGHT)
    val ball = store.nextClip(personal).apply { writeText("fixture") }
    check(store.recordAnalysis(ball, ClipAnalysis()))
    val entry = store.sessions().single { ball in it.clips }
    val blocker = personal.resolve("calibration.properties.new").apply { mkdir() }
    check(!store.saveReview(entry, 0, correction))
    check(entry.scoring.edits.isEmpty() && store.snapshot(ball)?.edits?.isEmpty() == true)
    blocker.delete()
    check(store.saveReview(entry, 0, correction))
    check(entry.shot(0) == null && entry.scorecard().scoredBalls == 0)
    check(store.delete(entry))
}


private fun checkContactCorrection(store: SessionStore) {
    val dir = store.newSession(hand = BattingHand.LEFT)
    val clip = store.nextClip(dir).apply { writeText("fixture") }
    val other = store.nextClip(dir).apply { writeText("fixture") }
    val raw = ClipAnalysis(contactMs = 150, frameAspect = .6f)
    check(store.recordAnalysis(clip, raw))
    check(store.recordAnalysis(other, raw))
    fun reload() = SessionStore(store.root).sessions().single { clip in it.clips }
    val session = reload()
    val index = session.clips.indexOf(clip)
    val otherIndex = session.clips.indexOf(other)
    val contact = ShotEdits(contactMs = 0)
    check(ShotEdits.decode(contact.encode()) == contact)
    check(ShotEdits.decode("||||-1") == null)
    check(store.saveReview(session, index, contact))
    val amended = reload()
    check(amended.rawAnalysis(index)?.contactMs == 150L)
    check(amended.analysis(index)?.contactMs == 0L)
    check(amended.analysis(index)?.technique?.eventMs == 0L)
    check(amended.analysis(index)?.technique?.evidence?.startsWith("Reviewed contact") == true)
    check(amended.analysis(index) === amended.analysis(index))
    check(amended.analysis(otherIndex)?.contactMs == 150L && amended.analysis(otherIndex)?.technique == null)
    check(amended.result(index) == null)
    check(store.saveReview(amended, index, ShotEdits(), expected = contact))
    check(reload().analysis(index)?.contactMs == 150L)
}
