package org.netpractice.app

import java.nio.file.Files

fun main() {
    val scores = listOf("0", "1", "2", "3", "4", "6", "W")
    check(scores.all { code -> WheelGroup.entries.count { it.includes(code) } == 1 })
    check(scores.filter { WheelGroup.RUNS.includes(it) } == listOf("1", "2", "3"))
    var selection: WheelGroup? = null
    for (group in WheelGroup.entries) {
        selection = group.toggled(selection)
        check(selection == group)
        check(group.toggled(selection) == null)
    }
    val root = Files.createTempDirectory("calls").toFile()
    try {
        val store = SessionStore(root)
        val dir = store.newSession(75, emptyList(), hand = BattingHand.LEFT)
        repeat(8) { dir.resolve("$it.mp4").writeText("clip") }
        val session = store.sessions().single()
        val four = Shot(270.0, 79.0)
        check(store.saveShot(session, 0, four))
        check(store.setCall(session, 0, BallCall.WIDE))
        check(session.shot(0) == null && session.displayResult(0) == "WD")
        check(!store.saveShot(session, 0, four))
        check(store.setCall(session, 1, BallCall.HEIGHT))
        check(!store.saveShot(session, 1, Shot(wicket = true)))
        check(store.recordAnalysis(session.clips[1], ClipAnalysis(shot = four.copy(aerial = true))))
        val saved = store.sessions().single()
        val card = saved.scorecard()
        check(card.overs == "1.0" && card.extras == 2 && card.runs == 6 && card.scoredBalls == 2)
        check(practiceTotals(listOf(saved)) == card)
        check(saved.displayResult(1) == "NBH+6")
        val reel = highlightChoices(listOf(saved))
        check(reel[0].result.code == "WD" && reel[0].shot == null)
        check(reel[1].result.code == "6" && reel[1].result.source.startsWith("NBH"))
        check(store.deleteVideos(saved, setOf(0,1)) == 2)
        val retained = store.sessions().single()
        check(retained.scorecard() == card)
        check(store.setCall(retained, 0, null) && retained.shot(0) == four)
        check(store.setCall(retained, 1, BallCall.WIDE))
        check(retained.scorecard().runs == 4 && retained.scorecard().overs == "1.1")
        check(store.setCall(retained, 1, null) && retained.scorecard().runs == 10)
        check(store.saveShot(retained, 2, Shot(wicket = true)))
        check(store.setCall(retained, 2, BallCall.HEIGHT) && retained.scorecard().wickets == 0)
        check(store.setCall(retained, 2, null) && retained.scorecard().wickets == 1)
        val match = store.newSession(75, emptyList(), true)
        val clip = store.nextClip(match).apply { writeText("match") }
        val entry = store.sessions().single { it.directory == match }
        check(!store.setCall(entry, 0, BallCall.WIDE))
        check(MatchLedger.prepare(clip,entry.scoring,75) != null)
        for (code in listOf("WD","NB","NBH")) {
            check(MatchLedger.confirm(clip,code))
            check(MatchLedger.records(match)[clip.name]?.actual == code)
            check(highlightChoices(listOf(entry)).single().result.code == code)
        }
        check(verifiedSummary(listOf("WD","NB","NBH","1")).endsWith("1 legal"))
        println("PASS: wheel groups, wide and height calls, legal overs, review, late analysis, replay, retained scores and match extras")
    } finally { root.deleteRecursively() }
}
