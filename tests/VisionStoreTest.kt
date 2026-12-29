package org.netpractice.app

fun main() {
    val root = java.nio.file.Files.createTempDirectory("vision-store").toFile()
    try {
        val store = SessionStore(root)
        liveChanges(store)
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
