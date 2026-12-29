package org.netpractice.app

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

internal data class ShotMetrics(
    val timing: String? = null,
    val power: Int? = null,
    val flight: String? = null,
    val batSpeed: String? = null,
    val note: String = "Clear bat contact and an outgoing ball track are needed for shot estimates.",
)

private const val TRACK_CONFIDENCE = .55f
private const val MIN_SHOT_CONFIDENCE = .58f
private const val MAX_FRAME_GAP_MS = 65L
private const val SWING_WINDOW_MS = 180L
private const val TIMING_WINDOW_MS = 50
private const val STUMP_HEIGHT_METERS = .711
private const val FULL_POWER_METERS_PER_SECOND = 30.0

/** Read estimates from the automatic shot only. Manual scores and review marks carry no motion evidence. */
internal fun shotMetrics(
    analysis: ClipAnalysis,
    wicket: Wicket? = null,
    frameAspect: Float? = analysis.frameAspect,
): ShotMetrics {
    val contact = analysis.contactMs?.takeIf { it >= 0 } ?: return ShotMetrics()
    val shot = analysis.shot?.takeIf { it.isValid() && !it.wicket } ?: return ShotMetrics()
    if (analysis.confidence !in MIN_SHOT_CONFIDENCE..1f) return ShotMetrics()

    val flight = if (shot.aerial) "Lofted" else "Grounded"
    val aspect = frameAspect?.takeIf { it in .25f..4f }?.toDouble()
    if (aspect == null) return ShotMetrics(flight = flight,
        note = "Flight is estimated from the initial ball path. Upright video dimensions are needed for the other estimates.")
    val scale = metersPerFrameHeight(wicket, aspect)
    val swing = swingSpeeds(analysis.bat, contact, aspect)
    val speed = swing.filter { abs(it.midpointMs) <= 65 }
        .maxOfOrNull { it.frameHeightsPerSecond }
    val batSpeed = if (speed != null && scale != null) {
        (speed * scale).takeIf { it in 1.0..60.0 }?.let { "≈ ${it.roundToInt()} m/s" }
    } else null
    val power = scale?.let { power(analysis.ball, contact, aspect, it) }
    val timing = swingTiming(swing)
    val note = buildList {
        if (timing != null) add("Timing compares contact with peak visible swing speed.")
        if (batSpeed != null || power != null)
            add("Speed and power use one camera view. Power compares projected ball exit speed with 30 m/s.")
        add("Flight is estimated from the initial ball path.")
        if (scale == null) add("Speed and power need a clear wicket reference.")
        else if (batSpeed == null || power == null) add("Some motion estimates need a clearer track.")
        if (timing == null) add("Timing needs a clearer swing around contact.")
    }.joinToString(" ")
    return ShotMetrics(timing, power, flight, batSpeed, note)
}

private fun metersPerFrameHeight(wicket: Wicket?, aspect: Double): Double? {
    wicket ?: return null
    val upX = (wicket.top.x - (wicket.left.x + wicket.right.x) / 2) * aspect
    val upY = wicket.top.y - (wicket.left.y + wicket.right.y) / 2.0
    val height = hypot(upX, upY)
    val span = (wicket.right.x - wicket.left.x) * aspect / height
    if (span !in 0.15..0.60 || abs(upX) > height * .25) return null
    return STUMP_HEIGHT_METERS / height
}

private fun clearTrack(points: List<TrackPoint>, contact: Long, from: Long, through: Long) =
    points.asSequence().filter {
        it.timeMs >= 0 && it.timeMs - contact in from..through &&
            it.confidence in TRACK_CONFIDENCE..1f && it.x in 0f..1f && it.y in 0f..1f
    }.sortedBy { it.timeMs }.distinctBy { it.timeMs }.toList()

private fun travel(a: TrackPoint, b: TrackPoint, aspect: Double) =
    hypot((b.x - a.x) * aspect, b.y.toDouble() - a.y)

private data class SwingSpeed(
    val startMs: Long,
    val endMs: Long,
    val frameHeightsPerSecond: Double,
) {
    val midpointMs get() = (startMs + endMs) / 2.0
}

private fun swingSpeeds(points: List<TrackPoint>, contact: Long, aspect: Double): List<SwingSpeed> {
    val track = clearTrack(points, contact, -SWING_WINDOW_MS, SWING_WINDOW_MS)
    val speeds = track.mapIndexedNotNull { i, start ->
        // Aim for a 24–65 ms baseline to avoid amplifying jitter in high-frame-rate clips.
        val end = (i + 1 until track.size).firstOrNull { track[it].timeMs - start.timeMs >= 24 }
            ?.let(track::get) ?: return@mapIndexedNotNull null
        val elapsed = end.timeMs - start.timeMs
        if (elapsed > MAX_FRAME_GAP_MS) return@mapIndexedNotNull null
        SwingSpeed(start.timeMs - contact, end.timeMs - contact, travel(start, end, aspect) * 1000 / elapsed)
    }
    // Isolated jumps can come from the tracker switching blade endpoints.
    return speeds.filterIndexed { i, speed ->
        listOfNotNull(speeds.getOrNull(i - 1), speeds.getOrNull(i + 1)).any {
            abs(it.midpointMs - speed.midpointMs) <= MAX_FRAME_GAP_MS &&
                it.frameHeightsPerSecond >= speed.frameHeightsPerSecond * .65
        }
    }
}

private fun swingTiming(swing: List<SwingSpeed>): String? {
    if (swing.size < 4 || swing.zipWithNext().any { (a, b) -> b.startMs - a.endMs > 35 }) return null
    val peak = swing.maxOf { it.frameHeightsPerSecond }
    if (peak < .3) return null
    val nearPeak = swing.filter { it.frameHeightsPerSecond >= peak * .85 }
    val start = nearPeak.first().startMs
    val end = nearPeak.last().endMs
    if (end - start > 95 || swing.none { it.endMs <= start && it.frameHeightsPerSecond <= peak * .75 } ||
        swing.none { it.startMs >= end && it.frameHeightsPerSecond <= peak * .75 }) return null
    return when {
        end < -TIMING_WINDOW_MS -> "Early"
        start > TIMING_WINDOW_MS -> "Late"
        start >= -TIMING_WINDOW_MS && end <= TIMING_WINDOW_MS -> "Perfect"
        else -> null
    }
}

private fun power(points: List<TrackPoint>, contact: Long, aspect: Double, scale: Double): Int? {
    // The initial outgoing path avoids net rebound and later roll. It is a 2D speed proxy.
    val track = clearTrack(points, contact, 0, 135)
    if (track.size < 3) return null
    val start = track.first()
    val end = track.last()
    val elapsed = end.timeMs - start.timeMs
    if (start.timeMs - contact > 40 || elapsed < 55 ||
        track.zipWithNext().any { (a, b) -> b.timeMs - a.timeMs > MAX_FRAME_GAP_MS }) return null
    val path = travel(start, end, aspect)
    if (path < .012) return null
    if (track.any { point ->
            val fraction = (point.timeMs - start.timeMs).toDouble() / elapsed
            val x = start.x + (end.x - start.x) * fraction
            val y = start.y + (end.y - start.y) * fraction
            hypot((point.x - x) * aspect, point.y - y) > .008 + .22 * path
        }) return null
    val speed = path * scale * 1000 / elapsed
    if (speed > 65) return null
    return (speed / FULL_POWER_METERS_PER_SECOND * 100).roundToInt().coerceIn(0, 100)
}
