package org.netpractice.app

import java.io.File
import java.nio.file.Files

fun main() {
    checkPracticeMetrics()
    val root = Files.createTempDirectory("practice-overview").toFile()
    try {
        val store = SessionStore(root)
        val empty = practiceOverview(store.sessions(), BattingHand.LEFT)
        check(empty.sessions.isEmpty() && empty.shots.isEmpty() && empty.total.overs == "0.0")
        check(empty.displayHand == BattingHand.LEFT && empty.strikeRate == null)
        check(empty.shotTypes(CalibrationSummary(store)).families.isEmpty())

        val right = store.newSession(70, emptyList(), hand = BattingHand.RIGHT)
        val left = store.newSession(55, emptyList(), hand = BattingHand.LEFT)
        addPracticeClips(right, 10)
        addPracticeClips(left, 1)
        val rightSession = store.sessions().single { it.directory == right }
        val rightClips = rightSession.clips
        val leftClip = store.clips(left).single()
        val boundaryShot = Shot(45.0, 75.0, aerial = true)
        val drive = practiceAnalysis(boundaryShot, "Possible straight drive")
        check(store.recordAnalysis(rightClips[0], practiceAnalysis(boundaryShot, "Possible sweep")))
        check(store.saveReview(rightSession, 0, ShotEdits(name = "Drive", flight = "Grounded")))
        check(store.recordAnalysis(rightClips[1], drive))
        check(store.setCall(rightSession, 1, BallCall.WIDE))
        check(store.recordAnalysis(rightClips[2], drive))
        check(store.setCall(rightSession, 2, BallCall.HEIGHT))
        check(store.setCall(rightSession, 3, BallCall.HEIGHT))
        check(store.saveShot(rightSession, 4, Shot(angle = 45.0)))
        check(store.saveShot(rightSession, 5, Shot(wicket = true)))
        check(store.recordAnalysis(rightClips[7], drive))
        check(rightClips[7].setExcluded(true))
        check(store.recordAnalysis(rightClips[8], ClipAnalysis()))
        check(store.saveReview(rightSession, 8, ShotEdits(name = "Leg glance")))
        check(store.saveShot(rightSession, 9, Shot(wicket = true)))
        check(store.setCall(rightSession, 9, BallCall.HEIGHT))
        check(store.recordAnalysis(leftClip, practiceAnalysis(Shot(315.0, 27.5), "Possible angled drive")))

        val guest = store.newSession(guest = true)
        val match = store.newSession(verify = true)
        val test = store.newSession()
        FieldTestStore.open(test)
        for (directory in listOf(guest, match, test)) {
            addPracticeClips(directory, 1)
            val session = store.sessions().single { it.directory == directory }
            check(store.saveShot(session, 0, boundaryShot, previewField = emptyList()))
        }
        val filtered = store.sessions().single { it.directory == right }
        check(store.deleteVideos(filtered, setOf(0)) == 1)

        val overview = practiceOverview(store.sessions(), BattingHand.LEFT)
        check(overview.sessions.map { it.directory }.toSet() == setOf(right, left))
        check(overview.total == Scorecard(12, 1, 8, 10, 1, 1, wides = 1, heightNoBalls = 3))
        check(overview.total.overs == "1.0" && overview.strikeRate == 240.0 && overview.estimatedBalls == 3)
        check(overview.displayHand == BattingHand.LEFT && overview.mixedHands)
        check(overview.shots.size == 5)
        check(WheelGroup.entries.sumOf { overview.wheelShots(it).size } == overview.shots.size)
        val four = overview.wheelShots(WheelGroup.FOUR, "Cover").single()
        check(four.session.clips[four.index] == rightClips[0] && !rightClips[0].exists())
        check(four.shot == Shot(315.0, 75.0 / 70 * 100))
        check(overview.wheelShots(WheelGroup.SIX, "Cover").single().session.clips[2] == rightClips[2])
        check(overview.wheelShots(WheelGroup.RUNS, "Cover").single().shot == Shot(315.0, 50.0))
        check(overview.wheelShots(region = "Cover").size == 3)
        check(overview.wheelShots(WheelGroup.WICKET).single().region == null)
        check(overview.wheelShots(WheelGroup.DOT).single().region == null)

        val types = overview.shotTypes(CalibrationSummary(store))
        check(types.families.map { it.name to it.count } == listOf("Drive" to 3, "Leg glance" to 1))
        check(types.confirmed == 2 && types.estimated == 2 && types.unclassified == 1)
        check(types.reviews.size == overview.total.totalBalls - overview.total.wides)
        val labelledClips = types.families.first().deliveries.map { it.session.clips[it.index] }.toSet()
        check(labelledClips == setOf(rightClips[0], rightClips[2], leftClip))

        val legacy = File(root, "123-legacy").apply { mkdir() }
        addPracticeClips(legacy, 1)
        val legacySession = store.sessions().single { it.directory == legacy }
        val legacyClip = legacySession.clips.single()
        check(store.recordAnalysis(legacyClip, practiceAnalysis(Shot(45.0, 35.0), "Possible sweep")))
        check(store.saveShot(legacySession, 0, Shot(45.0, 35.0), previewField = emptyList()))
        check(store.saveReview(legacySession, 0, ShotEdits(name = "No shot")))
        val oldOverview = practiceOverview(store.sessions().filter { it.directory == legacy })
        check(oldOverview.shots.single().shot.distance == 50.0)
        val oldTypes = oldOverview.shotTypes(CalibrationSummary(store))
        check(oldTypes.families.isEmpty() && oldTypes.unclassified == 0)
        println("PASS: personal practice selection, effective scores and calls, wheel filters, replay links and shot label evidence")
    } finally {
        root.deleteRecursively()
    }
}

private fun addPracticeClips(directory: File, count: Int) {
    repeat(count) { directory.resolve("$it.mp4").writeText("clip") }
}

private fun practiceAnalysis(shot: Shot, label: String) = ClipAnalysis(
    shot = shot,
    technique = TechniqueReport(label, "", null, null, null, null, "", "", 150, 0)
)

private fun checkPracticeMetrics() {
    val missing = ShotReview(ShotEdits(), null, null, null)
    check(listOf(missing).practiceMetrics().isEmpty())
    val marker = missing.copy(markerOffsetMs = -80, wristTiming = "Early", swingPower = 60,
        swingEffort = SwingEffort(SwingEffortBand.MODERATE, 3.0))
    val groups = listOf(
        missing, marker, marker.copy(markerOffsetMs = 0), missing.copy(markerOffsetMs = 20),
        marker.copy(metrics = ShotMetrics("Late", 80, "Lofted")),
        marker.copy(edits = ShotEdits(timing = "Perfect", power = 0, flight = "Grounded"),
            metrics = ShotMetrics("Late", 100, "Lofted")),
        missing.copy(swingPower = 30, wristTiming = "Early")
    ).practiceMetrics().associate { it.title to it.metrics }
    fun values(name: String) = groups.getValue(name).map { it.value }
    check(values("Timing ratings") == listOf(0, 1, 0))
    check(values("Timing estimates") == listOf(1, 0, 1))
    check(values("Swing peak vs capture marker") == listOf(1, 1, 1))
    check(values("Flight") == listOf(1, 1))
    check(values("Swing effort") == listOf(0, 4, 0))
    check(groups.getValue("Mean power / 100") == listOf(
        PracticeMetric("Rated", 0, 1), PracticeMetric("Swing", 50, 3), PracticeMetric("Ball track", 80, 1)
    ))
}
