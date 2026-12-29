package org.netpractice.app

import java.nio.file.Files

fun main() {
    val root = Files.createTempDirectory("field-session").toFile()
    try {
        val store = SessionStore(root)
        val dir = store.newSession(75, emptyList(), hand = BattingHand.LEFT, guest = true)
        val log = FieldTestStore.open(dir, atNanos = 0L)
        check(log.mark(5_000_000_000L))
        check(!store.discardEmptySession(dir))
        val reopened = SessionStore(root)
        reopened.initialize()
        val empty = reopened.sessions().single()
        check(empty.directory == dir && empty.hand == BattingHand.LEFT && empty.guest)
        check(empty.clips.isEmpty() && log.report(emptyMap()).missed == 1)
        reopened.activeSession = dir
        check(!reopened.delete(empty))
        val clip = reopened.nextClip(dir).apply { writeText("fixture") }
        check(log.started(clip, 5_100_000_000L, 5_200_000_000L, "swing"))
        check(log.finished(clip, 8_200_000_000L, true))
        check(reopened.recordAnalysis(clip, ClipAnalysis(shot = Shot(265.0, 85.0, true))))
        val populated = reopened.sessions().single()
        check(practiceTotals(listOf(populated)).totalBalls == 0)
        reopened.activeSession = null
        check(!reopened.delete(empty)) // A stale card must not delete a late clip.
        check(reopened.deleteVideos(populated, setOf(0)) == 1)
        val retained = reopened.sessions().single()
        check(retained.scorecard().runs == 6 && log.report(emptyMap()).matched == 1)
        check(reopened.delete(retained) && !dir.exists())
        val missed = reopened.newSession(hand = BattingHand.RIGHT, guest = true)
        check(FieldTestStore.open(missed).mark(System.nanoTime()))
        check(reopened.delete(reopened.sessions().single()) && !missed.exists())
        println("PASS: field tests survive zero saves, stay out of stats, retain results without video and delete safely")
    } finally {
        root.deleteRecursively()
    }
}
