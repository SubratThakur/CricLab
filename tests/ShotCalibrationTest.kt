package org.netpractice.app

import java.nio.file.Files

fun main() {
    val root = Files.createTempDirectory("personal-shots").toFile()
    try {
        val store = SessionStore(root)
        val right = BattingHand.RIGHT
        val left = BattingHand.LEFT
        val motion = StrokeMotion(false, listOf(-.5f,-.6f,.2f,-.4f,.7f,-.8f))
        val report = TechniqueReport(null,"", null,null,null,null,"","",2000,3,posePattern="drive",strokeMotion=motion)
        fun record(dir: java.io.File, tech: TechniqueReport = report): java.io.File {
            val clip = store.nextClip(dir, true, 160, revision = 2).apply { writeText("fixture") }
            check(store.recordAnalysis(clip, ClipAnalysis(technique = tech)))
            return clip
        }
        // A saved preference from 0.24 must never attach a target to new clips.
        root.resolve(".drill-RIGHT").writeText("shot=Sweep")
        val dir = store.newSession(hand = right)
        val samples = List(3) { record(dir) }
        check(samples.all { "-drill" !in it.name && it.fieldRevision() == 2 })
        val test = record(store.newSession(hand = right))
        val bad = record(dir,report.copy(strokeMotion = null))
        check(store.labelShot(bad,"Drive") && !store.labelShot(test,"Other"))
        check(dir.shotLabels()[bad.name] == "Drive" && store.examples(right).isEmpty())
        val oldDir = store.newSession(hand = right)
        oldDir.resolve("drill-goals.properties").writeText("session.shot=Sweep")
        val prior = oldDir.resolve("1700000000000-legacy-drill2-field-1.mp4").apply { writeText("fixture") }
        check(store.labelShot(prior,"Sweep") && oldDir.shotLabels()[prior.name] == "Sweep")
        check(store.delete(store.sessions().single { prior in it.clips }))
        samples.forEach {
            check(personalPrediction(test,motion) == null)
            check(store.labelShot(it,"Sweep") && store.labelShot(it,"Sweep"))
        }
        check(store.examples(right).size == 3 && personalPrediction(samples.first(),motion) == null)
        check(personalPrediction(test,motion.copy(atContact=true)) == null)
        check(store.sessions().single { test in it.clips }.personalReport(0)?.matchStroke() == "Sweep")
        val summary = CalibrationSummary(store)
        val targetSession = store.sessions().single { test in it.clips }
        check(summary.estimate(targetSession, 0) == "Sweep" && summary.label(targetSession, 0) == null)
        val labelled = store.sessions().single { samples.first() in it.clips }
        check(summary.label(labelled, labelled.clips.indexOf(samples.first())) == "Sweep")
        val guest = record(store.newSession(hand = right, guest = true))
        check(!store.labelShot(guest,"Sweep") && personalPrediction(guest,motion) == null)
        check(personalPrediction(record(store.newSession(hand = left)),motion) == null)
        val match = record(store.newSession(hand = right, verify = true))
        check(!store.labelShot(match,"Sweep"))
        fun frozen() = checkNotNull(MatchLedger.prepare(match,checkNotNull(store.snapshot(match)),70))
        check(frozen().let { it.rawStroke == "Drive" && it.suggestedStroke == "Sweep" })
        check(store.labelShot(samples.first(),"Drive") && personalPrediction(test,motion) == null)
        check(store.labelShot(samples.first(),null) && store.examples(right).size == 2)
        check(store.labelShot(samples.first(),"Sweep"))
        val session = store.sessions().single { samples.first() in it.clips }
        check(store.deleteVideos(session,setOf(session.clips.indexOf(samples.first()))) == 1)
        check(personalPrediction(test,motion) == "Sweep")
        check(store.delete(session) && personalPrediction(test,motion) == null && frozen().suggestedStroke == "Sweep")
        checkHeldOutEvaluation(store)
        println("PASS: legacy labels, retired drill preferences, frozen inference, held-out labels, coverage and adoption thresholds, profile reset")
    } finally { root.deleteRecursively() }
}


private fun checkHeldOutEvaluation(store: SessionStore) {
    val hand = BattingHand.RIGHT
    val motion = StrokeMotion(false, listOf(-.5f, -.6f, .2f, -.4f, .7f, -.8f))
    val report = TechniqueReport(null, "", null, null, null, null, "", "", 2000, 3,
        posePattern = "drive", strokeMotion = motion)
    fun add(dir: java.io.File): java.io.File {
        val clip = store.nextClip(dir, true).apply { writeText("fixture") }
        check(store.recordAnalysis(clip, ClipAnalysis(technique = report, frameAspect = .6f)))
        return clip
    }
    val training = store.newSession(hand = hand)
    val examples = List(3) { add(training) }
    examples.forEach { check(store.labelShot(it, "Sweep")) }
    val time = System.currentTimeMillis()
    check(store.lockEvaluation(hand, time))
    check(store.activeLearningModel(hand).orEmpty().isEmpty())
    check(!store.adoptEvaluation(hand))
    // Candidate remains the original frozen training snapshot even if training labels change.
    examples.forEach { check(store.labelShot(it, "Drive")) }
    while (System.currentTimeMillis() <= time) Thread.sleep(1)
    val later = List(2) { store.newSession(hand = hand) }
    later.forEach { dir -> List(6) { add(dir) }.forEach { check(store.labelShot(it, "Drive")) } }
    check(store.examples(hand).size == 3 && later.all(::isHeldOutSession))
    check(store.freezeEvaluation(hand))
    val frozen = store.evaluationStatus(hand).result
    check(frozen.balls.size == 12 && frozen.balls.all { it.original == "Drive" && it.candidate == "Sweep" })
    check(frozen.rejection != null && !store.adoptEvaluation(hand))
    frozen.balls.forEach { check(store.labelEvaluation(hand, it.clip, "Sweep")) }
    check(!store.labelEvaluation(hand, frozen.balls.first().clip, "Drive"))
    val graded = SessionStore(store.root).evaluationStatus(hand).result
    check(graded.comparable == 12 && graded.originalComparableCorrect == 0 && graded.candidateComparableCorrect == 12)
    val unequal = EvaluationResult(graded.balls + graded.balls.take(2).map { ball ->
        ball.copy(clip = java.io.File(ball.clip.parentFile, "unpaired-${ball.clip.name}"), original = null)
    })
    check(unequal.rejection?.contains("coverage") == true)
    val slightGain = EvaluationResult(graded.balls.mapIndexed { i, ball ->
        ball.copy(candidate = if (i == 0) "Sweep" else "Drive")
    })
    check(slightGain.rejection?.contains("two more correct calls") == true)
    check(graded.rejection == null && store.adoptEvaluation(hand))
    check(personalPrediction(add(store.newSession(hand = hand)), motion) == "Sweep")
    check(store.resetPersonalLearning(hand))
    check(SessionStore(store.root).activeLearningModel(hand).orEmpty().isEmpty())
    check(store.examples(hand).isEmpty() && training.shotLabels().values.all { it == "Drive" })
    check(later.all(::isHeldOutSession) && store.activeLearningModel(BattingHand.LEFT) == null)
    check(!training.mayLearnFrom(training))
    check(store.labelShot(examples.first(), "Sweep") && store.examples(hand).size == 1)
}
