package org.netpractice.app

import java.nio.file.Files

fun main() {
    val root = Files.createTempDirectory("match-deliveries").toFile()
    try {
        val store = SessionStore(root)
        val dir = store.newSession(70,emptyList(),true)
        val balls = (1..10).map { dir.resolve("ball-%02d.mp4".format(java.util.Locale.ROOT,it)).apply { writeText("clip") } }
        fun session() = SessionStore(root).sessions().single { it.directory == dir }
        fun book() = MatchScorebook(session().matchEntries())
        fun entry(i: Int) = MatchLedger.records(dir).getValue(balls[i].name)
        for (file in balls) {
            check(store.recordAnalysis(file,ClipAnalysis(shot=Shot(0.0,80.0))))
            check(MatchLedger.prepare(file,store.snapshot(file)!!,70)?.suggestion == "4")
        }
        val frozen = entry(0)
        val height = MatchDelivery(4,MatchCall.HEIGHT,boundary = MatchBoundary.FOUR)
        val runOut = MatchDelivery(2,dismissal = Dismissal.RUN_OUT,out = BatterOut.NON_STRIKER)
        val wide = MatchDelivery(call = MatchCall.WIDE, additional = 2)
        val byes = MatchDelivery(call = MatchCall.NO_BALL, kind = RunningExtra.LEG_BYE, additional = 3)
        val six = MatchDelivery(6,boundary = MatchBoundary.SIX)
        val scores = listOf(height,runOut,wide,byes,six,MatchDelivery(4),MatchDelivery(),MatchDelivery(),
            MatchDelivery(kind = RunningExtra.BYE,additional = 1),MatchDelivery())
        check(!MatchLedger.save(balls[0],frozen,wide.copy(bat = 2),null))
        check(!MatchLedger.save(balls[0],frozen,runOut.copy(out = BatterOut.NONE),null))
        check(!MatchLedger.save(balls[0],frozen,height.copy(boundary = MatchBoundary.SIX),null))
        check(!MatchLedger.save(balls[0],frozen,height.copy(bat=0,boundary=MatchBoundary.NONE,
            dismissal = Dismissal.CAUGHT,out = BatterOut.STRIKER),null))
        check(!MatchLedger.save(balls[0],frozen,byes.copy(bat = 1),null))
        check(entry(0) == frozen)
        val ref = IndependentScore(25,1,9,7)
        check(MatchLedger.setReference(dir,ref))
        check("Complete" in book().reconcile(ref))
        scores.forEachIndexed { i, delivery ->
            check(MatchLedger.save(balls[i],entry(i),delivery,"Drive"))
            check(entry(i).delivery == delivery && entry(i).actual == delivery.primary)
        }
        check(!MatchLedger.save(balls[0],frozen,six,null))
        check(entry(0).suggestion == "4" && entry(0).actual == "NBH")
        check(MatchLedger.reference(dir) == ref)
        check(book().runs == 25 && book().extras == 9 && book().bat == 16)
        check(book().fours == 1 && book().sixes == 1 && book().wickets == 1 && book().legal == 7)
        check("agree" in book().reconcile(ref))
        check("runs -1" in book().reconcile(ref.copy(runs = 26)))
        check(session().overPages() == listOf((0..8).toList(),listOf(9)))
        check(session().scorecard().runs == 40)
        val highlights = highlightChoices(listOf(session()))
        check(highlights[0].outcome == height.label && highlights[0].result.headline == "FOUR")
        check(highlights[1].result.headline == "WICKET" && "non-striker" in highlights[1].outcome)
        check(highlights[5].result.headline == "4 RUNS")
        check(MatchLedger.save(balls[0],entry(0),six,"Sweep"))
        check(session().overPages().first().size == 8)
        check(MatchLedger.undo(balls[0],entry(0)))
        check(entry(0).delivery == height && entry(0).actualStroke == "Drive")
        check(!MatchLedger.undo(balls[0],entry(0)))
        check(balls[0].setExcluded(true))
        check(book().runs == 20 && MatchLedger.records(dir)[balls[0].name] == null)
        check(MatchLedger.setReference(dir,ref.copy(runs=20)))
        check(balls[0].setExcluded(false))
        check(entry(0).delivery == height && book().runs == 25)
        check(store.deleteVideos(session(),setOf(0)) == 1)
        check(MatchLedger.save(balls[0],entry(0),runOut,null))
        check(entry(0).delivery == runOut)
        check(store.delete(session()))
        val legacy = store.newSession(70,emptyList(),true)
        val old = legacy.resolve("old.mp4").apply { writeText("clip") }
        legacy.resolve(MatchLedger.FILE).writeText("old.mp4=old|2|1|NB\n")
        val previous = MatchLedger.records(legacy).getValue(old.name)
        check(previous.needsMatchReview() && !previous.legal!!)
        check(MatchScorebook(listOf(previous)).incomplete == 1)
        check(MatchLedger.save(old,previous,height,null))
        check(MatchLedger.undo(old,MatchLedger.records(legacy).getValue(old.name)))
        check(MatchLedger.records(legacy).getValue(old.name) == previous)
        val nets = store.newSession(70,emptyList())
        repeat(9) { store.nextClip(nets).writeText("clip") }
        val practice = store.sessions().single { it.directory == nets }
        check(store.setCall(practice,2,BallCall.WIDE))
        check(store.setCall(practice,4,BallCall.HEIGHT))
        check(practice.overPages() == listOf((0..7).toList(),listOf(8)))
        println("PASS: structured match totals, reconciliation, run-outs, no-balls, legal overs, isolation, undo and legacy migration")
    } finally { root.deleteRecursively() }
}
