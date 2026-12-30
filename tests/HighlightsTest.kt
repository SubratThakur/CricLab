package org.netpractice.app

import java.nio.file.Files
import kotlin.math.abs
import kotlin.math.hypot

fun main() {
    val grounded = Shot(30.0, 85.0)
    val lofted = grounded.copy(aerial = true)
    val range = wheelReach(70, listOf(grounded, Shot(180.0, 42.5)))
    check(range == 85.0)
    check(wheelReach(70, listOf(Shot(distance = Double.NaN))) == 70.0)
    val geometry = WheelGeometry(70, range)
    val ground = geometry.trace(grounded, BattingHand.RIGHT)
    val air = geometry.trace(lofted, BattingHand.RIGHT)
    check(ground.end == air.end && !ground.lofted && air.lofted)
    for (progress in listOf(.1, .5, .9, 1.0)) {
        val prefix = air.at(progress)
        check(prefix.lofted)
        check(prefix.end == ground.at(progress).end)
        check(prefix.end == WheelPoint(air.end.x * progress, air.end.y * progress))
    }
    check(hypot(air.at(-.1).end.x, air.at(-.1).end.y) == 0.0)
    check(air.at(1.1) == air)
    check(abs(hypot(ground.end.x, ground.end.y - geometry.strikerInset) - 1.0) < 1e-9)
    val shorter = geometry.trace(grounded.copy(distance = 35.0), BattingHand.RIGHT)
    check(shorter.end == geometry.trace(grounded.copy(distance = 70.0), BattingHand.RIGHT).at(.5).end)
    for (limit in listOf(70.0, 100.0)) {
        val chart = WheelGeometry(70, limit)
        check(chart.strikerInset > 0.0)
        check(chart.offset(0.0, 70.0, null).y > -chart.offset(180.0, 70.0, null).y)
        check(chart.location(0.0, 0.0, null) == (0.0 to 0.0))
        for (hand in listOf(null, BattingHand.RIGHT, BattingHand.LEFT)) {
            for (angle in 0..359) {
                for (distance in listOf(1.0, 35.0, 70.0, 85.0, 100.0)) {
                    val (x, y) = chart.offset(angle.toDouble(), distance, hand)
                    val radial = hypot(x, y - chart.strikerInset)
                    if (distance == 70.0) check(abs(radial - chart.rope) < 1e-9)
                    if (distance >= limit) check(abs(radial - 1.0) < 1e-9)
                    val (bearing, metres) = chart.location(x, y, hand)
                    check(abs(bearing - angle) < 1e-9)
                    check(abs(metres - minOf(distance, limit)) < 1e-9)
                }
            }
        }
    }
    val mirrored = geometry.trace(lofted.copy(angle = 330.0), BattingHand.LEFT).at(.5)
    check(abs(mirrored.end.x + air.at(.5).end.x) < 1e-9)
    check(abs(mirrored.end.y - air.at(.5).end.y) < 1e-9)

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
        check(all[1].hand == BattingHand.LEFT && all[1].field.isEmpty() && all[1].shot?.distance == 60.0)
        check(all[2].outcome == "Leg byes" && all[2].result.source == "Match" && all[2].shot == null)
        check(all[0].selectionLabel(false).endsWith("No shot path"))
        check(all[1].selectionLabel(true).startsWith(all[1].session + "\nBall 3"))
        check(all[1].selectionLabel(false).endsWith("Lofted  ·  Point"))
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
        println("PASS: highlight tracks, range, chronology, removed clips, match extras, hand, outcome and timing")
    } finally { root.deleteRecursively() }
}
