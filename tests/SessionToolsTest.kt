package org.netpractice.app

import java.nio.file.Files

fun main() {
    val root = Files.createTempDirectory("session-tools").toFile()
    try {
        val store = SessionStore(root)
        val dir = store.newSession(75, emptyList(), hand = BattingHand.LEFT)
        check(!dir.adjustMisses(-1) && dir.adjustMisses(1))
        val setup = RepeatSetup(true, false, 60, false, BallProfile(BallType.SYNTHETIC,BallColor.NEON))
        check(setup.save(dir))
        val blank = SessionStore(root).sessions().single()
        check(blank.missedCount == 1 && blank.nextUnreviewed() == null && blank.repeatSetup() == setup)
        check(!store.discardEmptySession(dir))
        val one = dir.resolve("1.mp4").apply { writeText("aaaa") }
        val two = dir.resolve("2.mp4").apply { writeText("bb") }
        val session = store.sessions().single()
        check(store.renameSession(session,"  Sunday nets 🏏  "))
        val custom = SessionStore(root).sessions().single()
        check(custom.title == "Sunday nets 🏏" && custom.directory == dir && custom.clips == session.clips)
        check(!store.renameSession(custom,"x".repeat(61)) && !store.renameSession(custom,"two\nlines"))
        check(store.sessions().single().title == custom.title)
        check(store.renameSession(custom, "") && store.sessions().single().title == session.title)
        check(store.renameSession(session,"Late cut / pull"))
        check(session.nextUnreviewed() == 0)
        check(store.saveShot(session,0,Shot(0.0,80.0)))
        check(session.nextUnreviewed(0) == 1)
        val before = session.scoring
        check(store.setCall(session,0,BallCall.WIDE))
        check(!session.needsNetsReview(0))
        val after = session.scoring
        check(store.setCall(session,1,BallCall.HEIGHT))
        check(session.needsNetsReview(1))
        check(store.undoBall(session,0,before,after))
        check(session.call(1) == BallCall.HEIGHT && session.scorecard().runs == 4 && session.scorecard().extras == 1)
        check(!store.undoBall(session,0,before,after))
        check(one.setFavourite(true) && store.deleteVideos(session,setOf(0)) == 0)
        val space = storageEstimate(session.clips,64L * 1024 * 1024 + 40)
        check(space.protectedBytes == 4L && space.reclaimable == 2L && space.estimatedClips == 10L)
        check(storageEstimate(emptyList(),0).estimatedClips == 0L)
        check(one.setExcluded(true) && two.setExcluded(true))
        val hidden = store.sessions().single()
        check(hidden.clips.isEmpty() && hidden.excluded.size == 2 && hidden.scorecard().runs == 0)
        check(one.setExcluded(false) && store.sessions().single().scorecard().runs == 4)
        check(dir.adjustMisses(-1) && dir.extraMisses() == 0)
        check(one.setFavourite(false))
        check(store.deleteVideos(store.sessions().single(),setOf(0)) == 1)
        check(store.sessions().single().scorecard().runs == 4)
        check(store.delete(store.sessions().single()))
        val match = store.newSession(75,emptyList(),true,BattingHand.RIGHT)
        check(!setup.save(match))
        check(match.adjustMisses(1))
        match.resolve("1750000000000-test.mp4").writeText("clip")
        match.resolve("1750000005000-test.mp4").writeText("clip")
        val pending = store.sessions().single()
        store.activeSession = match
        check(store.recoverMiss(pending,1) == null)
        store.activeSession = null
        val inserted = checkNotNull(store.recoverMiss(pending,1))
        val restored = SessionStore(root).sessions().single()
        check(restored.clips[1] == inserted && !inserted.isFile && restored.missedCount == 0)
        check(store.recoverMiss(restored,1) == null)
        val prediction = checkNotNull(MatchLedger.prepare(inserted,restored.scoring,75))
        check(prediction.suggestion == null && MatchLedger.save(inserted,prediction,MatchDelivery(bat=2),null))
        check(MatchScorebook(restored.matchEntries()).runs == 2)
        check(store.delete(restored))
        val tight = store.newSession(75, emptyList(), hand = BattingHand.RIGHT)
        val first = tight.resolve("1750000000000-a-field-1-manual.mp4").apply { writeText("clip") }
        check(store.changeLiveField(tight, defaultField(75)) == 2)
        val last = tight.resolve("1750000000001-b-field-2-manual.mp4").apply { writeText("clip") }
        var previous = first
        repeat(24) {
            check(tight.adjustMisses(1))
            val current = store.sessions().single()
            val added = checkNotNull(store.recoverMiss(current, current.clips.lastIndex))
            val reopened = SessionStore(root).sessions().single()
            check(reopened.clips.takeLast(3) == listOf(previous, added, last))
            check(reopened.deliveryField(reopened.clips.lastIndex - 1).isEmpty())
            check(reopened.missedCount == 0)
            previous = added
        }
        check(store.delete(store.sessions().single()))
        println("PASS: missed attempts, repeat settings, storage, pinning, reversible exclusions and independent undo")
    } finally { root.deleteRecursively() }
}
