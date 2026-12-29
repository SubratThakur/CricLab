package org.netpractice.app

fun main() {
    val dir = java.nio.file.Files.createTempDirectory("technique").toFile()
    try {
        val store = SessionStore(dir)
        val session = store.newSession(55)
        val clip = store.nextClip(session).apply { writeText("fixture") }
        val old = ClipAnalysis(shot = Shot(0.0,60.0,true),contactMs = 3000)
        check(store.recordAnalysis(clip, old))
        val initial = store.sessions().single()
        check(initial.isEstimated(0))
        check(store.saveShot(initial,0,Shot(wicket = true)))
        val poses = List(31) { PoseFrame(1700L + it*66, List(17) { Joint(.5f,.4f,.85f) }) }
        val report = analyzeTechnique(poses,old,null,3000,.5625f)
        val enriched = old.copy(technique=report,poses=poses)
        val dense = enriched.copy(poses = List(241) { poses.first().copy(timeMs = it * 1000L / 120) })
        check(AnalysisCodec.decode(AnalysisCodec.encode(dense)) == dense)
        val withPattern = enriched.copy(technique = report.copy(posePattern = "cover drive"))
        check(AnalysisCodec.decode(AnalysisCodec.encode(withPattern)) == withPattern)
        val motion = StrokeMotion(true, listOf(-.65f, -.91f, .02f, -.52f, .8f, -.4f))
        val withMotion = enriched.copy(technique = report.copy(strokeMotion = motion))
        check(AnalysisCodec.decode(AnalysisCodec.encode(withMotion)) == withMotion)
        check(withPattern.technique?.displayStroke == "Possible cover drive (pose estimate)")
        check(withPattern.technique.copy(stroke = "Possible sweep").displayStroke == "Possible sweep")
        check(AnalysisCodec.decode(AnalysisCodec.encode(enriched)) == enriched)
        // A v3 report has the same fields through poses, but no pose pattern.
        val v4Bytes = java.util.Base64.getDecoder().decode(AnalysisCodec.encode(enriched))
        val v3Bytes = v4Bytes.copyOf(v4Bytes.size - 2).also { it[0] = 3 }
        val v3 = java.util.Base64.getEncoder().encodeToString(v3Bytes)
        check(AnalysisCodec.decode(v3) == enriched.copy(technique = report.copy(needsRefresh = true)))
        check(AnalysisCodec.decode(AnalysisCodec.encode(checkNotNull(AnalysisCodec.decode(v3)))) == AnalysisCodec.decode(v3))
        check(AnalysisCodec.decode(AnalysisCodec.encode(enriched).dropLast(50)) == null)
        check(store.recordAnalysis(clip, enriched))
        val restored = SessionStore(dir).sessions().single()
        check(restored.analysis(0) == enriched)
        check(restored.result(0) == "W" && !restored.isEstimated(0))
        check(!store.recordAnalysis(clip, enriched))
        // A phase 7 report must survive unrelated writes and refresh exactly once.
        val legacyClip = store.nextClip(session).apply { writeText("legacy fixture") }
        val legacy = enriched.copy(technique = report.copy(feedback = "Legacy", needsRefresh = true))
        check(store.recordAnalysis(legacyClip, legacy))
        val pending = store.sessions().single()
        val index = pending.clips.indexOf(legacyClip)
        check(store.saveShot(pending, index, null))
        check(store.snapshot(legacyClip)?.analyses?.get(legacyClip.name) == legacy)
        check(store.recordAnalysis(legacyClip, enriched.copy(shot = null)))
        val upgraded = store.sessions().single()
        check(upgraded.analysis(index) == enriched)
        check(upgraded.shot(index) == null && !upgraded.isEstimated(index))
        check(!store.recordAnalysis(legacyClip, enriched))
        // A v3 cached report remains pending through writes, then refreshes without
        // replacing a user-entered score or its original motion observations.
        val v3Clip = store.nextClip(session).apply { writeText("v3 fixture") }
        val pendingV3 = checkNotNull(AnalysisCodec.decode(v3))
        check(store.recordAnalysis(v3Clip, pendingV3))
        val v3Session = store.sessions().single()
        val v3Index = v3Session.clips.indexOf(v3Clip)
        check(store.saveShot(v3Session, v3Index, Shot(wicket = true)))
        check(store.snapshot(v3Clip)?.analyses?.get(v3Clip.name) == pendingV3)
        check(store.recordAnalysis(v3Clip, withPattern.copy(shot = null)))
        val afterV3 = store.sessions().single()
        check(afterV3.analysis(v3Index) == withPattern)
        check(afterV3.result(v3Index) == "W" && !afterV3.isEstimated(v3Index))
        check(!store.recordAnalysis(v3Clip, enriched))
        check(store.delete(afterV3))
        println("PASS: cached phase 4 upgrade, technique/pose round trip, correction preservation and deletion")
    } finally { dir.deleteRecursively() }
}
