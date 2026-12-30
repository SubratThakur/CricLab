package org.netpractice.app

fun main() {
    val root = java.nio.file.Files.createTempDirectory("vision-store").toFile()
    try {
        val store = SessionStore(root)
        liveChanges(store)
        refreshPractice(store)
        val dir = store.newSession(55, emptyList())
        val files = List(4) { store.nextClip(dir).apply { writeText("fixture") } }
        val session = store.sessions().single()
        val track = listOf(TrackPoint(3010L,.33f,.5f,.87f))
        val analysis = ClipAnalysis(track, track, Shot(35.0,60.0,true),.7f,"Test",3010L)
        check(AnalysisCodec.decode(AnalysisCodec.encode(analysis)) == analysis)
        check(AnalysisCodec.decode("invalid") == null)
        fun index(n: Int) = session.clips.indexOf(files[n])
        check(store.saveShot(session,index(1),Shot(wicket = true)))
        check(store.saveShot(session,index(2),null))
        for (f in files.take(3)) check(store.recordAnalysis(f,analysis))
        check(store.recordAnalysis(files[3],ClipAnalysis(ball=track)))
        val updated = store.sessions().single()
        check(updated.scorecard() == Scorecard(6,1,2,4,0,1))
        check(updated.isEstimated(index(0)) && !updated.isEstimated(index(1)))
        check(updated.analysis(index(2)) == analysis && updated.shot(index(2)) == null)
        check(updated.shot(index(3)) == null)
        check(store.saveShot(updated,index(0),Shot(distance=61.0)))
        check(!store.recordAnalysis(files[0],analysis))
        val edited = store.sessions().single()
        check(!edited.isEstimated(index(0)) && edited.result(index(0)) == "4")
        check(store.delete(edited) && !store.recordAnalysis(files[0],analysis))
        println("PASS: track storage, automatic result, manual edits, clear and delete during analysis")
    } finally { root.deleteRecursively() }
}

private fun refreshPractice(store: SessionStore) {
    val dir = store.newSession(70, emptyList())
    repeat(5) { dir.resolve("$it.mp4").writeText("clip") }
    val entry = store.sessions().single()
    val prior = ClipAnalysis(shot = Shot(20.0, 36.0), confidence = .8f)
    val fresh = ClipAnalysis(shot = Shot(60.0, 85.0), confidence = .9f)
    for (clip in entry.clips) check(store.recordAnalysis(clip, prior))
    check(store.saveShot(entry, 1, Shot(wicket = true)))
    check(store.saveShot(entry, 2, null))
    check(store.saveReview(entry, 3, ShotEdits(power = 65, runs = 1)))
    check(store.setCall(entry, 4, BallCall.WIDE))
    check(store.saveField(entry, listOf(FieldPosition(60.0, 8.0))))
    for (clip in entry.clips) check(store.recordAnalysis(clip, fresh, refresh = true))
    check(!store.recordAnalysis(entry.clips[0], ClipAnalysis(), refresh = true))
    val reloaded = store.sessions().single()
    check(reloaded.clips.indices.all { reloaded.rawAnalysis(it) == fresh })
    check(reloaded.isEstimated(0) && reloaded.result(0) == "4" && reloaded.shotField(0)!!.isEmpty())
    check(reloaded.result(1) == "W" && !reloaded.isEstimated(1))
    check(reloaded.shot(2) == null && reloaded.result(2) == null)
    check(reloaded.result(3) == "1" && reloaded.shot(3) == fresh.shot)
    check(reloaded.scoring.edits[entry.clips[3].name]?.power == 65)
    check(reloaded.result(4) == null && reloaded.call(4) == BallCall.WIDE)
    check(reloaded.scorecard() == Scorecard(5, 1, 4, 5, 1, 0, wides = 1))
    check(store.delete(reloaded))
    for (protected in listOf(store.newSession(verify = true), store.newSession().also { FieldTestStore.open(it) })) {
        val clip = store.nextClip(protected).apply { writeText("clip") }
        check(store.recordAnalysis(clip, prior))
        check(!store.recordAnalysis(clip, fresh, refresh = true))
        val session = store.sessions().single { it.directory == protected }
        check(session.rawAnalysis(0) == prior && !session.practiceMode)
        check(store.delete(session))
    }
    println("PASS: practice refresh respects manual results, field snapshots, calls, clears and protected sessions")
}

private fun liveChanges(store: SessionStore) {
    val dir = store.newSession(70, emptyList())
    val pink = BallProfile(BallType.SYNTHETIC, BallColor.PINK)
    val first = store.nextClip(dir, true, 450, pink, 1)
    val secondLayout = listOf(FieldPosition(0.0, 12.0))
    val revision = checkNotNull(store.changeLiveField(dir, secondLayout))
    check(revision == 2 && store.changeLiveField(dir, listOf(FieldPosition(0.0,85.0))) == null)
    val second = store.nextClip(dir, profile = BallProfile(BallType.TENNIS,BallColor.NEON), revision = revision)
    val shot = Shot(0.0,80.0)
    // Complete the older clip last, after the live edit.
    for (clip in listOf(second,first)) {
        clip.writeText("fixture")
        check(store.recordAnalysis(clip,ClipAnalysis(shot = shot)))
    }
    val session = store.sessions().single()
    val i = session.clips.indexOf(first)
    val j = session.clips.indexOf(second)
    check(first.ballProfile() == pink && first.hasImpactSound() && session.impactDelayMs(i) == 450)
    check(!second.hasImpactSound() && second.ballProfile()?.color == BallColor.NEON)
    check(session.result(i) == "4" && session.result(j) == "0")
    check(session.shotField(i) == emptyList<FieldPosition>() && session.shotField(j) == secondLayout)
    check(store.saveShot(session,i,shot) && session.result(i) == "4")
    check(store.saveShot(session,i,shot,true) && session.result(i) == "0")
    check(store.delete(session))
    println("PASS: profile, sound, in-flight field changes, late analysis and intentional rescoring")
}
