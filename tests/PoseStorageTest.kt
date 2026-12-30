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
        val sequence = List(1024) { index ->
            PoseFrame(index * 1000L / 120, List(17) { joint ->
                Joint(.5f, if (joint in 5..6) .46f else .52f, .85f)
            })
        }
        val window = reviewWindow(sequence, 5500)
        check(window.size == 255 && window.first() == sequence.first() && window.last() == sequence.last())
        check(window.containsAll(sequence.filter { it.timeMs in 4650..6200 }))
        check(AnalysisCodec.decode(AnalysisCodec.encode(dense.copy(poses = window)))?.poses == window)
        check(batterCrop(sequence, 5500, 360, 640)!!.side in 235..260)
        check(batterCrop(sequence, 5500, 360, 640, detail = true) == null)
        val tiny = sequence.map { pose -> pose.copy(joints = pose.joints.map { j ->
            j.copy(y = .5f + (j.y - .5f) * .5f)
        }) }
        check(batterCrop(tiny, 5500, 360, 640, detail = true)!!.side in 160..170)
        check(batterCrop(sequence.take(5), 0, 360, 640) == null)
        check(batterCrop(poses, 3000, 360, 640) == null)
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
        checkTechniqueRefresh(store)
        println("PASS: cached phase 4 upgrade, technique/pose round trip, correction preservation and deletion")
    } finally { dir.deleteRecursively() }
}

private fun checkTechniqueRefresh(store: SessionStore) {
    val dir = store.newSession(70)
    val clips = List(3) { store.nextClip(dir).apply { writeText("fixture") } }
    val event = 3_000L
    val poses = listOf(-800, -720, -640, -80, 0, 80).map { offset ->
        val joints = MutableList(17) { Joint(0f, 0f, 0f) }
        val shift = if (offset >= -80) .075f else 0f
        for (side in 0..1) {
            val x = .42f + side * .12f
            joints[5 + side] = Joint(x + shift, .3f, .9f)
            joints[11 + side] = Joint(x + shift, .5f, .9f)
            joints[15 + side] = Joint(x, .76f, .9f)
        }
        PoseFrame(event + offset, joints)
    }
    val oldText = "Old hip shift based on an unreliable observation."
    val cached = analyzeTechnique(poses, ClipAnalysis(), null, event).copy(
        transfer = oldText,
        feedback = "Your hips shifted to the left of the picture relative to your feet.",
    )
    val valid = ClipAnalysis(technique = cached, poses = poses, frameAspect = 1f)
    val uncertain = valid.copy(poses = poses.map { frame ->
        frame.copy(joints = frame.joints.toMutableList().apply { this[15] = Joint(.2f, .76f, .12f) })
    })
    val legacy = valid.copy(technique = cached.copy(needsRefresh = true), frameAspect = null)
    for ((clip, value) in clips.zip(listOf(valid, uncertain, legacy))) check(store.recordAnalysis(clip, value))
    val session = store.sessions().single()
    val uncertainIndex = session.clips.indexOf(clips[1])
    val edits = ShotEdits("Drive", "Late", 15, "Grounded")
    check(store.saveShot(session, uncertainIndex, Shot(wicket = true)))
    check(store.saveReview(session, uncertainIndex, edits))
    check(store.deleteVideos(session, session.clips.indices.toSet()) == 3)
    val restored = SessionStore(store.root).sessions().single()
    val supportedReport = checkNotNull(restored.personalReport(restored.clips.indexOf(clips[0])))
    check(supportedReport.transfer?.contains("image right") == true)
    check(supportedReport.feedback.contains("shifted to the right"))
    val uncertainReport = checkNotNull(restored.personalReport(uncertainIndex))
    check(uncertainReport.transfer == null && !uncertainReport.feedback.contains("hips shifted"))
    val legacyReport = checkNotNull(restored.personalReport(restored.clips.indexOf(clips[2])))
    check(legacyReport.transfer == null && legacyReport.needsRefresh)
    check(restored.rawAnalysis(uncertainIndex)?.technique?.transfer == oldText)
    check(restored.scoring.edits[clips[1].name] == edits && restored.result(uncertainIndex) == "W")
}
