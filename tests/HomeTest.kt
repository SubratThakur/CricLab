package org.netpractice.app

import java.nio.file.Files

fun main() {
    val root = Files.createTempDirectory("home").toFile()
    try {
        val store = SessionStore(root)
        check(practiceTotals(store.sessions()).overs == "0.0")
        val old = store.newSession(55, emptyList())
        repeat(6) { store.nextClip(old).writeText("video") }
        val first = store.sessions().single()
        check(store.saveShot(first, 0, Shot(0.0,60.0)))
        check(store.saveShot(first, 1, Shot(wicket = true)))
        check(practiceTotals(store.sessions()).overs == "1.0")
        Thread.sleep(5)
        val recent = store.newSession(70, emptyList(),true)
        store.nextClip(recent).writeText("video")
        val latest = store.sessions().first()
        check(latest.clips.single().parentFile == recent)
        check(store.saveShot(latest,0,Shot(0.0,80.0,true)))
        check(store.deleteVideos(first,setOf(0,1)) == 2)
        val total = practiceTotals(store.sessions())
        check(total.overs == "1.1" && total.runs == 10 && total.wickets == 1)
        check(total.fours == 1 && total.sixes == 1 && total.scoredBalls == 3)
        check(store.delete(first))
        check(practiceTotals(store.sessions()).runs == 6)
        val guest = store.newSession(75, emptyList(), true, BattingHand.LEFT, true)
        val own = store.newSession(75, emptyList(), true, BattingHand.LEFT)
        fun prediction(dir: java.io.File, correct: Boolean = false): String? {
            val clip = store.nextClip(dir).apply { writeText("video") }
            check(store.recordAnalysis(clip, ClipAnalysis(shot=Shot(30.0,35.0))))
            val entry = checkNotNull(MatchLedger.prepare(clip, checkNotNull(store.snapshot(clip)),75))
            if (correct) check(MatchLedger.confirm(clip,"1"))
            return entry.suggestion
        }
        repeat(3) { prediction(guest, true) }
        check(prediction(guest) == "1")
        val visitor = store.sessions().single { it.guest }
        check(visitor.hand == BattingHand.LEFT && visitor.scorecard().runs == 8)
        check(practiceTotals(store.sessions()).runs == 6)
        check(prediction(own,true) == "2")
        repeat(2) { prediction(own,true) }
        check(prediction(store.newSession(75,emptyList(),true,BattingHand.LEFT)) == "1")
        check(prediction(store.newSession(75,emptyList(),true,BattingHand.RIGHT)) == "2")
        check(prediction(store.newSession(75,emptyList(),true,BattingHand.LEFT,true)) == "2")
        println("PASS: guest exclusion, separate learning and handedness")
        println("PASS: practice totals, overs, newest first, retained deliveries and session deletion")
    } finally { root.deleteRecursively() }
}
