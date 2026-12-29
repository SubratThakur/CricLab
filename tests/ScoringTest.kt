package org.netpractice.app

import java.nio.file.Files
import java.util.Properties

fun main() {
    checkVirtualScoring()
    checkScoringStorage()
    println("PASS: virtual field scoring, shot review, score totals, persistence and legacy sessions")
}

private fun checkVirtualScoring() {
    for (boundary in listOf(55, 70, 75, 85)) {
        val rope = boundary.toDouble()
        val open = emptyList<FieldPosition>()
        check(defaultField(boundary).size == 9 && validField(defaultField(boundary), boundary))
        check(scoreShot(Shot(distance = 4.0), open, boundary) == "0")
        check(scoreShot(Shot(distance = 10.0), open, boundary) == "1")
        check(scoreShot(Shot(distance = 0.5 * rope), open, boundary) == "2")
        check(scoreShot(Shot(distance = rope - 0.01), open, boundary) == "3")
        check(scoreShot(Shot(distance = rope), open, boundary) == "4")
        check(scoreShot(Shot(distance = rope, aerial = true), open, boundary) == "6")
        check(scoreShot(Shot(distance = rope + 5.0, aerial = true, wicket = true), open, boundary) == "W")

        val near = FieldPosition(359.0, 8.0)
        val deep = FieldPosition(2.0, 42.0)
        val behind = FieldPosition(180.0, 3.0)
        val ground = Shot(angle = 360.0, distance = rope)
        check(evaluateShot(ground, listOf(deep, near, behind), boundary) ==
            ShotOutcome("0", ShotRule.FIELD_STOP))
        check(scoreShot(ground, listOf(behind), boundary) == "4")
        check(evaluateShot(Shot(distance = 10.0), listOf(deep), boundary).rule == ShotRule.INSIDE_BOUNDARY)
        check(evaluateShot(Shot(angle = -1.0, distance = 12.0, aerial = true), listOf(near), boundary) ==
            ShotOutcome("1", ShotRule.AERIAL_FIELDING))
        check(scoreShot(Shot(distance = rope, aerial = true), listOf(near), boundary) == "6")
        check(scoreShot(Shot(distance = 12.0, aerial = true, wicket = true), listOf(near), boundary) == "W")
        // A fielder just beyond the endpoint can reach the ball, but one too
        // far away, behind the batter, or on the rope cannot stop it.
        check(evaluateShot(Shot(distance = 10.0), listOf(FieldPosition(0.0, 12.0)), boundary).rule == ShotRule.FIELD_STOP)
        check(evaluateShot(Shot(distance = 10.0), listOf(FieldPosition(0.0, 14.0)), boundary).rule == ShotRule.INSIDE_BOUNDARY)
        check(evaluateShot(ground, listOf(FieldPosition(0.0, rope)), boundary).rule == ShotRule.GROUND_BOUNDARY)
        check(evaluateShot(Shot(angle = 0.0, distance = 12.0, aerial = true), listOf(FieldPosition(180.0, 12.0)), boundary).rule == ShotRule.INSIDE_BOUNDARY)
    }
}

private fun checkScoringStorage() {
    val root = Files.createTempDirectory("netpractice-scores-test").toFile()
    try {
        val store = SessionStore(root)
        val empty = store.newSession(55).apply {
            resolve("wicket.txt").writeText("test calibration")
            resolve("wicket.txt.new").writeText("interrupted calibration")
        }
        val initialField = listOf(FieldPosition(0.0, 8.0))
        val dir = store.newSession(85, initialField)
        val firstClip = store.nextClip(dir, automatic = true, delayMs = 625).apply { writeText("clip") }
        val secondClip = store.nextClip(dir).apply { writeText("clip") }
        dir.resolve("scoring.properties.new").writeText("interrupted scoring")
        val legacyDir = root.resolve("1700000000000-old-session").apply { mkdir() }
        val legacyClip = legacyDir.resolve("1700000005000-old.mp4").apply { writeText("clip") }
        // A historical virtual catch is a saved result, not a calculation to redo.
        Properties().apply {
            setProperty("field", "0.0,8.0")
            setProperty("shot.${legacyClip.name}", "0.0,12.0,true,false,W,VIRTUAL_CATCH|0.0,8.0")
            legacyDir.resolve("scoring.properties").outputStream().use { store(it, null) }
        }
        store.initialize()
        check(!empty.exists())
        check(!dir.resolve("scoring.properties.new").exists())

        val session = store.sessions().single { it.boundaryMeters == 85 }
        check(session.field == initialField)
        val first = session.clips.indexOf(firstClip)
        val second = session.clips.indexOf(secondClip)
        check(session.isAutomatic(first) && session.impactDelayMs(first) == 625)
        check(session.scorecard() == Scorecard(0, 0, 0, 2, 0, 0))
        val ground = Shot(angle = 720.0, distance = 85.0)
        check(store.saveShot(session, first, ground))
        check(session.shot(first) == ground.copy(angle = 0.0))
        check(session.shotField(first) == initialField)
        check(session.result(first) == "0")
        val stale = SessionStore(root).sessions().single { it.boundaryMeters == 85 }
        check(store.saveField(session, emptyList()))
        check(session.field.isEmpty() && session.result(first) == "0")
        // Saving from a separately loaded entry preserves the latest field and earlier ball.
        check(store.saveShot(stale, second, Shot(distance = 85.0, aerial = true)))
        check(stale.field.isEmpty() && stale.result(first) == "0")
        check(stale.scorecard() == Scorecard(6, 0, 2, 2, 0, 1))
        check(!store.saveShot(stale, first, Shot(angle = Double.NaN)))
        check(!store.saveField(stale, listOf(FieldPosition(0.0, 86.0))))

        val reloaded = SessionStore(root).sessions().single { it.boundaryMeters == 85 }
        check(reloaded.field.isEmpty() && reloaded.shotField(first) == initialField)
        check(reloaded.outcome(first)?.rule == ShotRule.FIELD_STOP)
        check(reloaded.result(second) == "6")
        check(store.saveShot(reloaded, first, ground))
        check(reloaded.scorecard() == Scorecard(10, 0, 2, 2, 1, 1))
        check(store.saveShot(reloaded, second, Shot(wicket = true)))
        check(reloaded.scorecard() == Scorecard(4, 1, 2, 2, 1, 0))
        check(store.saveShot(reloaded, first, null))
        check(reloaded.shot(first) == null)
        check(reloaded.scorecard() == Scorecard(0, 1, 1, 2, 0, 0))
        dir.resolve("wicket.txt").writeText("calibrated")
        check(store.delete(reloaded) && !dir.exists())

        val legacy = store.sessions().single()
        check(legacy.boundaryMeters == null && legacy.field == listOf(FieldPosition(0.0, 8.0)))
        check(legacy.outcome(0) == ShotOutcome("W", ShotRule.VIRTUAL_CATCH))
        check(store.saveField(legacy, emptyList()))
        check(store.saveShot(legacy, 0, Shot(distance = 70.0)))
        check(SessionStore(root).sessions().single().result(0) == "4")
        check(store.delete(legacy) && !legacyDir.exists())
    } finally {
        root.deleteRecursively()
    }
}
