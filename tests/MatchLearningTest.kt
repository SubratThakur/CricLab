package org.netpractice.app

fun main() {
    val drive = MatchEntry(context = "full", raw = "2", suggestion = "1", actual = "1",
        rawStroke = "Drive", suggestedStroke = "Cut or pull", actualStroke = "Cut or pull")
    val unconfirmed = drive.copy(actual = null, actualStroke = null)
    val unrelated = drive.copy(context = "short")
    val otherRaw = drive.copy(rawStroke = "Sweep")
    val verifiedDrive = drive.copy(actualStroke = "Drive")
    val abstention = drive.copy(raw = null, suggestion = null, rawStroke = null, suggestedStroke = null)

    check(learnedStroke("full", "Drive", listOf(drive, drive, unconfirmed, unrelated, otherRaw)) == "Drive")
    check(learnedStroke("full", "Drive", listOf(drive, drive, drive, verifiedDrive)) == "Cut or pull")
    check(learnedStroke("full", "Drive", listOf(drive, drive, drive, verifiedDrive, verifiedDrive)) == "Drive")
    check(learnedStroke("full", null, List(4) { abstention }) == null)
    check(learnedStroke("", "Drive", List(4) { drive.copy(context = "") }) == "Drive")
    check(learnedStroke("full", "Drive", List(4) { drive.copy(actualStroke = "Other") }) == "Drive")
    check(learnedStroke("full", "Drive", List(4) { drive.copy(actualStroke = "No shot") }) == "Drive")

    val outcomeOnly = drive.copy(actualStroke = null, rawStroke = null, suggestedStroke = null)
    val strokeOnly = drive.copy(actual = null)
    val metrics = matchLearningMetrics(listOf(drive, drive, verifiedDrive, abstention, unconfirmed, outcomeOnly, strokeOnly))
    check(metrics.outcome.raw.let { it.verified == 5 && it.predicted == 4 && it.correct == 0 && it.abstained == 1 })
    check(metrics.outcome.raw.let { it.accuracy == 0.0 && it.coverage == 0.8 })
    check(metrics.outcome.displayed.accuracy == 1.0)
    check(metrics.outcome.displayed.confusion == listOf(ConfusionCell("1", "1", 4), ConfusionCell("1", null, 1)))
    check(metrics.stroke.raw.let { it.verified == 5 && it.predicted == 4 && it.correct == 1 && it.abstained == 1 })
    check(metrics.stroke.raw.accuracy == 0.25)
    check(metrics.stroke.raw.confusion == listOf(
        ConfusionCell("Cut or pull", "Drive", 3),
        ConfusionCell("Cut or pull", null, 1),
        ConfusionCell("Drive", "Drive", 1)
    ))
    check(metrics.stroke.displayed.accuracy == 0.75)
    check(matchLearningMetrics(listOf(abstention)).stroke.displayed.let { it.accuracy == null && it.coverage == 0.0 })
    check(matchLearningMetrics(emptyList()).outcome.raw.let { it.accuracy == null && it.coverage == null })
    val personalCorrect = drive.copy(personalStroke = "Cut or pull")
    val personalMiss = verifiedDrive.copy(rawStroke = null, personalStroke = "Sweep")
    val oldRecord = drive.copy(personalStroke = null)
    val unlabelledPersonal = personalCorrect.copy(actualStroke = null)
    val paired = matchLearningMetrics(listOf(personalCorrect, personalMiss, oldRecord, unlabelledPersonal)).personal
    check(paired.labelled == 2 && paired.originalPredicted == 1 && paired.originalCorrect == 0 && paired.personalCorrect == 1)
    check(paired.byFamily == listOf(
        PersonalFamilyMetrics("Cut or pull", 1, 1, 0, 1),
        PersonalFamilyMetrics("Drive", 1, 0, 0, 0)
    ))
    check(matchLearningMetrics(listOf(oldRecord)).personal.labelled == 0)
    println("PASS: stroke calibration, abstentions, independent labels and frozen prediction metrics")
    checkMotionLearning()
    checkFrozenPersonalMetrics()

    val root = java.nio.file.Files.createTempDirectory("retained-match").toFile()
    try {
        val store = SessionStore(root)
        val dir = store.newSession(70, emptyList(), true)
        val clip = store.nextClip(dir).apply { writeText("temporary clip") }
        check(store.recordAnalysis(clip, ClipAnalysis(shot = Shot(30.0, 35.0))))
        val state = checkNotNull(store.snapshot(clip))
        val marker = java.io.File(dir, "${clip.name}.removed")
        check(marker.createNewFile() && clip.delete())
        val prediction = checkNotNull(MatchLedger.prepare(clip, state, 70))
        check(prediction.suggestion == "2")
        check(MatchLedger.confirm(clip, "4") && MatchLedger.confirmStroke(clip, "Sweep"))
        check(MatchLedger.records(dir)[clip.name] == prediction.copy(actual = "4", actualStroke = "Sweep"))
        check(!clip.exists() && marker.delete())
        check(MatchLedger.prepare(clip, state, 70) == null)
        check(!MatchLedger.confirm(clip, "1") && !MatchLedger.confirmStroke(clip, "Drive"))
        println("PASS: retained delivery verification without video and stale delivery rejection")
    } finally { root.deleteRecursively() }
}

private fun checkMotionLearning() {
    val motion = StrokeMotion(false, listOf(-.65f, -.91f, .02f, -.52f, .8f, -.4f))
    val driveExamples = List(3) { motion to "Drive" }
    check(learnedStrokeFromMotion(motion, driveExamples) == "Drive")
    check(learnedStrokeFromMotion(motion, driveExamples.take(2)) == null)
    check(learnedStrokeFromMotion(motion, driveExamples + List(2) { motion to "No shot" }) == null)
    check(learnedStrokeFromMotion(motion, List(4) { motion to "Other" }) == null)
    check(learnedStrokeFromMotion(motion.copy(atContact = true), driveExamples) == null)
    check(learnedStrokeFromMotion(motion.copy(positions = motion.positions.map { -it }), driveExamples) == null)

    val root = java.nio.file.Files.createTempDirectory("learned-motion").toFile()
    try {
        val sessionStore = SessionStore(root)
        val session = sessionStore.newSession(70, emptyList(), true)
        val report = TechniqueReport(null, "", null, null, null, null, "", "", 2000, 3, strokeMotion = motion)
        val analysis = ClipAnalysis(technique = report)
        fun prepare(dir: java.io.File = session): Pair<java.io.File, MatchEntry> {
            val clip = sessionStore.nextClip(dir).apply { writeText("fixture") }
            check(sessionStore.recordAnalysis(clip, analysis))
            val entry = checkNotNull(MatchLedger.prepare(clip, checkNotNull(sessionStore.snapshot(clip)), 70))
            return clip to entry
        }
        val examples = List(3) {
            val (clip, entry) = prepare()
            check(entry.rawStroke == null && entry.suggestedStroke == null)
            check(MatchLedger.confirmStroke(clip, "Drive"))
            clip
        }
        val (learnedClip, learned) = prepare()
        check(learned.rawStroke == null && learned.suggestedStroke == "Drive" && learned.actualStroke == null)
        check(MatchLedger.confirmStroke(examples.first(), null))
        check(prepare().second.suggestedStroke == null)
        val snapshot = checkNotNull(sessionStore.snapshot(learnedClip))
        check(MatchLedger.prepare(learnedClip, snapshot, 70) == learned)
        check(MatchLedger.confirmStroke(examples.first(), "Drive"))
        check(prepare(sessionStore.newSession(70, emptyList(), true)).second.suggestedStroke == null)
        println("PASS: verified stroke motion, feedback clearing, match isolation and frozen abstention recovery")
    } finally { root.deleteRecursively() }
}

private fun checkFrozenPersonalMetrics() {
    val root = java.nio.file.Files.createTempDirectory("paired-personal").toFile()
    try {
        val store = SessionStore(root)
        val motion = StrokeMotion(false, listOf(-.5f, -.6f, .2f, -.4f, .7f, -.8f))
        val report = TechniqueReport(null, "", null, null, null, null, "", "", 2000, 3,
            posePattern = "drive", strokeMotion = motion)
        fun record(dir: java.io.File): java.io.File = store.nextClip(dir).apply {
            writeText("fixture")
            check(store.recordAnalysis(this, ClipAnalysis(technique = report)))
        }
        val practice = store.newSession(hand = BattingHand.RIGHT)
        val examples = List(3) { record(practice).also { check(store.labelShot(it, "Sweep")) } }
        val match = store.newSession(hand = BattingHand.RIGHT, verify = true)
        val clip = record(match)
        fun frozen() = checkNotNull(MatchLedger.prepare(clip, checkNotNull(store.snapshot(clip)), 70))
        check(frozen().let { it.rawStroke == "Drive" && it.personalStroke == "Sweep" })
        check(MatchLedger.confirmStroke(clip, "Sweep"))
        examples.forEach { check(store.labelShot(it, null)) }
        check(frozen().personalStroke == "Sweep")
        val metrics = matchLearningMetrics(MatchLedger.records(match).values.toList()).personal
        check(metrics.labelled == 1 && metrics.originalCorrect == 0 && metrics.personalCorrect == 1)
        check(MatchLedger.confirmStroke(clip, null))
        check(matchLearningMetrics(MatchLedger.records(match).values.toList()).personal.labelled == 0)
        println("PASS: personal model frozen before match feedback and independent paired labels")
    } finally { root.deleteRecursively() }
}
