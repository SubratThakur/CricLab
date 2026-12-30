package org.netpractice.app

import java.util.concurrent.CancellationException
import kotlin.math.abs

internal fun personalPracticeSessions(sessions: List<PracticeSession>): List<PracticeSession> =
    sessions.filter { session ->
        val directory = session.directory
        val logOnly = directory != null && directory.diagnostics.isDirectory &&
            session.clips.isEmpty() && session.excluded.isEmpty() && session.missedCount == 0
        !logOnly && !session.guest && (directory == null || !directory.verificationMode && !FieldTestStore.exists(directory))
    }

internal data class PracticeWheelShot(
    val session: PracticeSession,
    val index: Int,
    val shot: Shot,
    val result: String,
    val region: String?
)

internal data class PracticeDelivery(val session: PracticeSession, val index: Int)

// Coordinates are hip-relative in torso lengths. Compare the strongest contiguous
// 160 ms strokes, so a later return to guard cannot reverse the estimate. The
// lateral reach at mid-swing contributes less than the direction of movement.
// Only project broad forward sectors, since a single view cannot resolve depth.
internal fun swingBearing(path: List<Triple<Int, Double, Double>>, speeds: List<Pair<Int, Double>>): Double? {
    val peak = speeds.maxByOrNull { it.second } ?: return null
    if (peak.second < 1.5) return null
    val frames = path.associateBy { it.first }
    val active = speeds.filter { abs(it.first - peak.first) <= 80 && it.second >= .35 * peak.second }
    if (active.size < 2) return null
    var lateral = 0.0
    var vertical = 0.0
    var reach = 0.0
    var travel = 0.0
    for ((t, _) in active) {
        val a = frames[t - 80] ?: return null
        val b = frames[t + 80] ?: return null
        val middle = frames[t] ?: return null
        lateral += a.second - b.second // image left is clockwise
        vertical += a.third - b.third
        travel += kotlin.math.hypot(a.second - b.second, a.third - b.third)
        reach -= middle.second.coerceIn(-1.0, 1.0)
    }
    if (!travel.isFinite() || travel < .45 || kotlin.math.hypot(lateral, vertical) < .68 * travel) return null
    // A downswing without a visible lateral path or rising finish is ambiguous.
    if (vertical < 0 && abs(lateral) < .55 * travel) return null
    val bias = .78 * lateral / travel + .22 * reach / active.size
    if (!bias.isFinite()) return null
    // Keep the projected bearing continuous instead of stamping every shot
    // on one of five spokes. Retain exact vertical and square swings.
    if (abs(bias) < .25 && vertical < .6 * travel) return null
    if (abs(lateral) < .04 * travel && vertical > 0) return 0.0
    val forward = maxOf(0.0, vertical / travel)
    return normalizeAngle(Math.toDegrees(kotlin.math.atan2(bias, forward)))
}

internal data class PracticeShotFamily(
    val name: String,
    val deliveries: List<PracticeDelivery>,
    val confirmed: Int
) {
    val count get() = deliveries.size
    val estimated get() = count - confirmed
}

internal data class PracticeShotTypes(
    val families: List<PracticeShotFamily>,
    val unclassified: Int,
    val reviews: List<ShotReview>
) {
    val confirmed get() = families.sumOf { it.confirmed }
    val estimated get() = families.sumOf { it.estimated }
}

internal class PracticeOverview(
    val sessions: List<PracticeSession>,
    val total: Scorecard,
    val displayHand: BattingHand,
    val mixedHands: Boolean,
    val shots: List<PracticeWheelShot>,
    val estimatedBalls: Int
) {
    // Calls without a bat result count as reviewed deliveries. Use known bat outcomes for the rate.
    private val batOutcomes = sessions.sumOf { session -> session.clips.indices.count { session.result(it) != null } }
    val strikeRate: Double? get() = if (batOutcomes == 0) null else 100.0 * total.runs / batOutcomes
    fun wheelShots(group: WheelGroup? = null, region: String? = null): List<PracticeWheelShot> =
        shots.filter { group.includes(it.result) && (region == null || it.region == region) }

    fun shotTypes(calibration: CalibrationSummary): PracticeShotTypes {
        val named = mutableMapOf<String, MutableList<Pair<PracticeDelivery, Boolean>>>()
        val reviews = mutableListOf<ShotReview>()
        var unclassified = 0
        for (session in sessions) {
            if (Thread.currentThread().isInterrupted) throw CancellationException()
            val indices = session.clips.indices.filter { session.call(it) != BallCall.WIDE }
            val sessionReviews = session.reviews(calibration, indices)
            reviews.addAll(sessionReviews)
            for ((index, review) in indices.zip(sessionReviews)) {
                val name = review.edits.name ?: review.suggested
                when (name) {
                    null -> if (session.result(index)?.let { it != "W" } == true) unclassified++
                    "No shot" -> Unit
                    else -> named.getOrPut(name) { mutableListOf() }
                        .add(PracticeDelivery(session, index) to (review.edits.name != null))
                }
            }
        }
        val families = named.map { (name, entries) ->
            PracticeShotFamily(name, entries.map { it.first }, entries.count { it.second })
        }.sortedWith(compareByDescending<PracticeShotFamily> { it.count }.thenBy { it.name })
        return PracticeShotTypes(families, unclassified, reviews)
    }
}

internal fun practiceOverview(
    sessions: List<PracticeSession>,
    preference: BattingHand = BattingHand.RIGHT
): PracticeOverview {
    val personal = personalPracticeSessions(sessions)
    val hands = personal.map { it.hand ?: BattingHand.RIGHT }
    val displayHand = aggregateWheelHand(hands, preference)
    var estimates = 0
    val shots = buildList {
        for (session in personal) {
            val state = session.scoring
            val boundary = session.boundaryMeters ?: DEFAULT_BOUNDARY_METERS
            for ((index, clip) in session.clips.withIndex()) {
                val scored = session.effectiveShot(index, state) ?: continue
                val shot = scored.shot
                val normalized = shot.copy(
                    angle = aggregateWheelAngle(shot.angle, session.hand, displayHand),
                    distance = shot.distance / boundary * 100.0
                )
                // A dot ball or wicket may have a score without a directional endpoint.
                val region = if (shot.distance > 0) cricketRegion(wheelAngle(shot.angle, session.hand)) else null
                add(PracticeWheelShot(session, index, normalized, scored.outcome.result, region))
                if (session.isEstimated(index)) estimates++
            }
        }
    }
    return PracticeOverview(personal, practiceTotals(personal), displayHand, hands.distinct().size > 1, shots, estimates)
}

internal data class PracticeMetric(val label: String, val value: Int, val sampleSize: Int? = null)
internal data class PracticeMetricGroup(val title: String, val metrics: List<PracticeMetric>)

internal fun List<ShotReview>.practiceMetrics(): List<PracticeMetricGroup> {
    val groups = mutableListOf<PracticeMetricGroup>()
    fun counts(title: String, labels: List<String>, observations: List<String>) {
        if (observations.isEmpty()) return
        groups += PracticeMetricGroup(title, labels.map { label ->
            PracticeMetric(label, observations.count { it == label })
        })
    }

    val unrated = filter { it.edits.timing == null }
    counts("Timing ratings", timingOptions, mapNotNull { it.edits.timing })
    // An actual contact estimate takes precedence over a simultaneous capture marker.
    counts("Timing estimates", timingOptions, unrated.mapNotNull {
        it.metrics?.timing ?: it.wristTiming.takeIf { _ -> it.markerOffsetMs == null }
    })
    val phases = listOf("Before", "Near", "After")
    counts("Swing peak vs capture marker", phases, unrated.mapNotNull { review ->
        if (review.metrics?.timing != null) null else review.markerOffsetMs?.let { phases[it.compareTo(0) + 1] }
    })
    counts("Flight", flightOptions, mapNotNull { it.flight })
    counts("Swing effort", SwingEffortBand.entries.map { it.label }, mapNotNull { it.swingEffort?.band?.label })

    fun mean(label: String, readings: List<Int>) = if (readings.isEmpty()) null else
        PracticeMetric(label, kotlin.math.round(readings.average()).toInt(), readings.size)
    val estimated = filter { it.edits.power == null }
    val power = listOfNotNull(
        mean("Rated", mapNotNull { it.edits.power }),
        mean("Swing", estimated.mapNotNull { it.swingPower.takeIf { _ -> it.metrics?.power == null } }),
        mean("Ball track", estimated.mapNotNull { it.metrics?.power })
    )
    if (power.isNotEmpty()) groups += PracticeMetricGroup("Mean power / 100", power)
    return groups
}
