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
        check(store.selectDrill(right,"Sweep"))
        check(SessionStore(root).calibrationTarget(right) == "Sweep" && store.calibrationTarget(left) == null)
        val dir = store.newSession(hand = right)
        val samples = List(3) { record(dir) }
        check(samples.all { it.drillTarget == "Sweep" && it.fieldRevision() == 2 })
        val test = record(store.newSession(hand = right))
        val bad = record(dir,report.copy(strokeMotion = null))
        check(store.labelShot(bad,"Drive") && !store.labelShot(test,"Other"))
        check(dir.shotLabels()[bad.name] == "Drive" && store.examples(right).isEmpty())
        check(store.selectDrill(right,"Drive") && record(dir).drillTarget == "Drive")
        check(store.selectDrill(right,null) && record(dir).drillTarget == null)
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
        println("PASS: guided target, edited examples, nets and frozen match inference, isolation and deletion")
    } finally { root.deleteRecursively() }
}
