package org.netpractice.app

import java.nio.file.Files

fun main() {
    val root = Files.createTempDirectory("shot-review").toFile()
    try {
        val store = SessionStore(root)
        checkCorrectionConsistency(store)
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
            check(!store.saveReview(session(),0,edits))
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
            check("Mean power 100/100" in listOf(review()).reviewSummary())
            check(store.saveReview(session(),0,ShotEdits()))
            // Reset respects the latest explicitly saved virtual flight.
            check(review().edits == ShotEdits() && review().flight == "Grounded")
            check(session().shot(0)?.distance == 60.0)
            check(store.delete(session()))
        }
        println("PASS: synchronized flight, frozen match predictions, field snapshots, rollback, profile isolation and reset")
    } finally { root.deleteRecursively() }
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
