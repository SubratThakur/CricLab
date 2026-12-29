package org.netpractice.app

import java.nio.file.Files

fun main() {
    val root = Files.createTempDirectory("highlights").toFile()
    try {
        val store = SessionStore(root)
        val first = store.newSession(55, emptyList(), hand = BattingHand.LEFT)
        val clips = (1..3).map { i -> first.resolve("$i.mp4").apply { writeText("source") } }
        val nets = store.sessions().single()
        check(store.deleteVideos(nets, setOf(1)) == 1)
        check(store.saveShot(nets, 2, Shot(270.0, 60.0, true)))
        val second = store.newSession(70, emptyList(), verify = true)
        val match = store.nextClip(second).apply { writeText("other") }
        check(MatchLedger.prepare(match, store.liveSettings(second)!!, 70) != null)
        check(MatchLedger.confirm(match, "LB"))
        val all = highlightChoices(store.sessions() + nets)
        check(all.map { it.file } == listOf(clips[0], clips[2], match))
        check(all[0].shot == null && all[0].outcome == "Unscored")
        check(all[1].ball == 3 && all[1].outcome == "6 runs" && all[1].boundary == 55)
        check(all[1].hand == BattingHand.LEFT && all[1].field.isEmpty())
        check(all[2].outcome == "Leg byes" && all[2].result.source == "Match" && all[2].shot == null)
        check(highlightChoices(listOf(nets)).size == 2)
        check(highlightChoices(emptyList()).isEmpty())
        check(store.recordAnalysis(clips[2], ClipAnalysis()))
        check(store.saveEdits(nets, 2, ShotEdits(flight = "Grounded")))
        val edited = highlightChoices(listOf(nets)).last()
        check(edited.shot?.aerial == false && edited.outcome == "4 runs")
        check(all[1].outcome == "6 runs") // A pending export retains its original snapshot.
        val jitter = HighlightClock()
        check((0..29).mapNotNull {
            jitter.frame(it * 33_333L - (it % 2) * 1500L, 1_000_000L)
        } == (0L..29L).toList())
        check(jitter.frame(990_000L, 1_000_000L) == null)
        for (fps in listOf(15, 30, 60, 120)) {
            val clock = HighlightClock()
            check(runCatching { clock.cardStart(1_000_000L) }.isFailure)
            val frames = (0 until fps).mapNotNull { clock.frame(1234L + it * 1_000_000L / fps, 1_000_000L) }
            check(frames.first() == 0L && frames.zipWithNext().all { it.first < it.second })
            check(frames.size == minOf(fps, HIGHLIGHT_FPS))
            check(clock.cardStart(1_000_000) == HIGHLIGHT_FPS.toLong())
        }
        println("PASS: highlights chronology, removed clips, match extras, hand, outcome and timing")
    } finally { root.deleteRecursively() }
}
