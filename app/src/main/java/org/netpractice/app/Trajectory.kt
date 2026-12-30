package org.netpractice.app

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.round
import kotlin.math.sqrt

/** Coordinates in the upright image, relative to the top left. Times are clip-relative. */
internal data class TrackPoint(val timeMs: Long, val x: Float, val y: Float, val confidence: Float)

internal data class ClipAnalysis(
    val ball: List<TrackPoint> = emptyList(),
    val bat: List<TrackPoint> = emptyList(),
    val shot: Shot? = null,
    val confidence: Float = 0f,
    val reason: String = "Tracking unavailable",
    val contactMs: Long? = null,
    val technique: TechniqueReport? = null,
    val poses: List<PoseFrame> = emptyList(),
    val deflectionMs: Long? = null,
    val frameAspect: Float? = null,
)

private const val STUMP_HEIGHT = .711
private const val CAMERA_DISTANCE = 18.0
private const val CAMERA_HEIGHT = 1.3
private const val GRAVITY = 9.81

// The virtual pitch points from striker to camera. Looking at the striker, image left
// is clockwise on the wagon wheel. h is height relative to the feet of the stumps.
private data class Sample(val point: TrackPoint, val x: Double, val h: Double)
private data class Flight(val forward: Double, val across: Double, val up: Double, val error: Double)

/**
 * Fit the first fraction of a second only, before a likely net strike. A single
 * camera cannot uniquely recover depth. Try forward speeds on a virtual pitch,
 * undo perspective at each speed and fit constant lateral speed plus either
 * gravity or a rolling ball.
 * Returned distances are game estimates, never measured travel.
 */
private fun fitFlight(samples: List<Sample>, aerial: Boolean): Flight? {
    val origin = samples.first()
    val times = samples.map { (it.point.timeMs - origin.point.timeMs) / 1000.0 }
    val sumT2 = times.sumOf { it * it }
    var best: Flight? = null
    for (v in 0..40) {
        val speed = v.toDouble()
        val scale = times.map { 1 - it * speed / CAMERA_DISTANCE }
        if (scale.last() < .4) break
        val across = samples.indices.sumOf { i ->
            times[i] * (samples[i].x * scale[i] - origin.x)
        } / sumT2
        if (hypot(speed, across) > 45) continue
        // Fit vertical launch speed on free-flight observations. A grounded ball
        // stays on the surface instead of following the parabola below the pitch.
        val up = if (!aerial && origin.h <= .055) 0.0 else samples.indices.sumOf { i ->
            val height = CAMERA_HEIGHT + (samples[i].h - CAMERA_HEIGHT) * scale[i]
            times[i] * (height - origin.h + .5 * GRAVITY * times[i] * times[i])
        } / sumT2
        if (up !in -18.0..35.0 || (aerial && up < 1.8)) continue
        val error = sqrt(samples.indices.sumOf { i ->
            val t = times[i]
            val x = (origin.x + across * t) / scale[i]
            val h = (origin.h + up * t - .5 * GRAVITY * t * t).coerceAtLeast(.035)
            val projected = CAMERA_HEIGHT + (h - CAMERA_HEIGHT) / scale[i]
            val dx = x - samples[i].x
            val dy = projected - samples[i].h
            dx * dx + dy * dy
        } / samples.size)
        if (best == null || error < best.error) best = Flight(speed, across, up, error)
    }
    return best
}

private class PitchView(
    private val baseX: Double, private val baseY: Double, private val upX: Double, private val upY: Double,
    val pixels: Double, private val width: Int, private val height: Int
) {
    fun local(p: TrackPoint): Sample {
        val dx = p.x * width - baseX
        val dy = p.y * height - baseY
        val scale = STUMP_HEIGHT / (pixels * pixels)
        return Sample(p, (dx * upY - dy * upX) * scale, (dx * upX + dy * upY) * scale)
    }
}

private fun pitchView(wicket: Wicket, width: Int, height: Int): PitchView? {
    if (width <= 0 || height <= 0) return null
    val baseX = (wicket.left.x + wicket.right.x) * .5 * width
    val baseY = (wicket.left.y + wicket.right.y) * .5 * height
    val upX = wicket.top.x * width - baseX
    val upY = wicket.top.y * height - baseY
    val pixels = hypot(upX, upY)
    val span = (wicket.right.x - wicket.left.x) * width / pixels
    if (pixels < 14 || span !in 0.15..0.60 || abs(upX) > pixels * .25)
        return null
    return PitchView(baseX, baseY, upX, upY, pixels, width, height)
}

private data class Bend(val cosine: Double, val ratio: Double, val end: Sample)

// Require coherent observations on both sides. A bend in image space cannot
// establish depth, the side of the blade struck, or a catch.
private fun bendAt(balls: List<Sample>, origin: Sample, pixelsPerUnit: Double): Bend? {
    if (origin.point.confidence < .55f) return null
    val t = origin.point.timeMs
    fun side(sign: Int): Sample? {
        val points = balls.filter { (it.point.timeMs - t) * sign in 1..120 }
            .sortedBy { abs(it.point.timeMs - t) }
        if (points.size < 2 || points.any { it.point.confidence < .55f }) return null
        val end = points.last()
        val dt = end.point.timeMs - t
        val distance = hypot(end.x - origin.x, end.h - origin.h)
        if (abs(dt) < 55 || distance < .09 || distance * pixelsPerUnit < 5) return null
        var last = t
        for (p in points) {
            if (abs(p.point.timeMs - last) > 65) return null
            last = p.point.timeMs
            val fraction = (p.point.timeMs - t).toDouble() / dt
            val error = hypot(p.x - origin.x - fraction * (end.x - origin.x),
                p.h - origin.h - fraction * (end.h - origin.h))
            if (error > .025 + .10 * distance) return null
        }
        return end
    }
    val before = side(-1) ?: return null
    val after = side(1) ?: return null
    val scale = (after.point.timeMs - t).toDouble() / (t - before.point.timeMs)
    val dx = (origin.x - before.x) * scale
    val dy = (origin.h - before.h) * scale
    val ux = after.x - origin.x
    val uy = after.h - origin.h
    // A vertical arc alone is consistent with ordinary flight or a bounce.
    if (abs(dx - ux) < maxOf(.045, 3 / pixelsPerUnit)) return null
    val incoming = hypot(dx, dy)
    val outgoing = hypot(ux, uy)
    return Bend((dx * ux + dy * uy) / (incoming * outgoing), outgoing / incoming, after)
}

/**
 * A coherent change in the ball's path beside a moving blade can support a tentative
 * side even when forward speed and carry are unknown. A pose only locates the player.
 * It never determines direction, which comes entirely from the outgoing ball.
 */
internal data class BladeTurn(val side: String, val timeMs: Long)

internal fun outgoingSide(analysis: ClipAnalysis, wicket: Wicket?, hand: BattingHand): String? =
    bladeTurn(analysis, wicket, hand)?.side

private data class HittingArea(val mid: Double, val base: Double, val torso: Double)

// A stance with one foot behind the other is common in a front-on camera.
// Use a short consensus for position only. Do not infer weight or a wicket scale.
private fun ClipAnalysis.hittingArea(time: Long, aspect: Double): HittingArea? {
    val near = poses.filter { abs(it.timeMs-time) <= 45 }
    val closest = near.minByOrNull { abs(it.timeMs-time) } ?: return null
    closest.pelvisPosition(aspect)?.let { pelvis ->
        return HittingArea((closest.joints[11].x + closest.joints[12].x)*.5,
            (closest.joints[15].y + closest.joints[16].y)*.5, pelvis.torso)
    }
    val samples = near.distinctBy { it.timeMs }.mapNotNull { pose ->
        val hips = (11..12).mapNotNull { pose.visibleJoint(it, .40f) }
        val shoulders = (5..6).mapNotNull { pose.visibleJoint(it, .40f) }
        val feet = (15..16).mapNotNull { pose.visibleJoint(it, .45f) }
        if (hips.size != 2 || shoulders.size != 2 || feet.isEmpty()) return@mapNotNull null
        val hip = hips.map { it.y }.average()
        val torso = hip - shoulders.map { it.y }.average()
        val base = feet.map { it.y }.average()
        if (torso < .035 || (base-hip)/torso !in .8..3.25) return@mapNotNull null
        HittingArea(hips.map { it.x }.average(), base, torso)
    }
    if (samples.size < 3) return null
    val center = samples.sortedBy { it.torso }[samples.size/2]
    val consistent = samples.filter { abs(it.mid-center.mid)*aspect < center.torso*.28 &&
        abs(it.base-center.base) < center.torso*.25 && it.torso/center.torso in .8..1.25 }
    return center.takeIf { consistent.size >= 3 && consistent.size * 2 > samples.size }
}

// A single, tightly localized bend can anchor a review even without a calibrated
// wicket. Multiple separated bends cannot establish a contact instant.
internal fun bladeTurn(analysis: ClipAnalysis, wicket: Wicket?, hand: BattingHand): BladeTurn? {
    if (analysis.shot != null || analysis.deflectionMs != null) return null
    val event = analysis.contactMs ?: analysis.technique?.eventMs ?: return null
    val aspect = analysis.frameAspect?.takeIf { it in .25f..4f } ?: return null
    val height = 640.0 / maxOf(1f, aspect)
    val width = height * aspect
    val guide = wicket?.let { pitchView(it, round(width).toInt(), round(height).toInt()) ?: return null }
    val window = if (analysis.contactMs == null) 450L else 40L
    val nearby = analysis.ball.filter { abs(it.timeMs - event) <= window + 120 }
    fun valid(p: TrackPoint) = p.x in 0f..1f && p.y in 0f..1f && p.confidence in 0f..1f
    if (nearby.size < 5 || !nearby.all(::valid) || nearby.zipWithNext().any { (a,b) -> a.timeMs >= b.timeMs })
        return null
    val blades = analysis.bat.filter { valid(it) && it.confidence >= .55f && abs(it.timeMs - event) <= window + 170 }
    if (blades.size < 2) return null
    val turns = mutableListOf<BladeTurn>()
    for (point in nearby) {
        if (abs(point.timeMs - event) > window) continue
        if (blades.none { abs(it.timeMs - point.timeMs) <= 40 }) continue
        // With no stumps, use visible hip and shoulder positions for a local reference in
        // torso lengths. No metric velocity or 3-D angle can be recovered from this frame.
        val scale: Double
        val local: (TrackPoint) -> Sample
        if (guide != null) {
            scale = guide.pixels / STUMP_HEIGHT
            local = guide::local
        } else {
            val area = analysis.hittingArea(point.timeMs, aspect.toDouble()) ?: continue
            scale = area.torso * height
            if (scale < 16) continue
            local = { p -> Sample(p, (area.mid - p.x) * width / scale, (area.base - p.y) * height / scale) }
        }
        val origin = local(point)
        if (abs(origin.x) > 1.35 || origin.h !in -.12..1.65) continue
        val bats = blades.map(local)
        val near = bats.firstOrNull { abs(it.point.timeMs - point.timeMs) <= 40 &&
            hypot(it.x - origin.x, it.h - origin.h) <= .25 } ?: continue
        if (bats.none { abs(it.point.timeMs - near.point.timeMs) in 12..120 &&
                hypot(it.x - near.x, it.h - near.h) in .15..1.50 }) continue
        val bend = bendAt(nearby.map(local), origin, scale) ?: continue
        val lateral = bend.end.x - origin.x
        if (bend.cosine > .70 || bend.ratio !in .3..5.0 ||
            abs(lateral) < maxOf(.3, 9 / scale, abs(bend.end.h - origin.h) * .65)) continue
        val off = (lateral > 0) == (hand == BattingHand.RIGHT)
        turns.add(BladeTurn(if (off) "Off side" else "Leg side", point.timeMs))
    }
    if (turns.isEmpty() || turns.last().timeMs - turns.first().timeMs > 50 ||
        turns.any { it.side != turns.first().side }) return null
    return turns[turns.size / 2]
}

private fun soundNote(heard: Boolean, delta: Long) =
    if (heard && abs(delta) <= 100) " An impact sound was close in time." else ""

/** A deflection by a visible lower leg can prompt replay, never an LBW decision. */
internal fun reviewPadContact(
    analysis: ClipAnalysis, poses: List<PoseFrame>, wicket: Wicket?, width: Int, height: Int,
    markerMs: Long, impactSound: Boolean = false
): ClipAnalysis {
    if (wicket == null || poses.isEmpty() || analysis.shot != null || analysis.contactMs != null) return analysis
    val view = pitchView(wicket, width, height) ?: return analysis
    val balls = analysis.ball.map(view::local)
    val bats = analysis.bat.map(view::local)
    val nearLine = balls.filter { abs(it.point.timeMs - markerMs) <= 450 &&
        abs(it.x) <= .14 && it.h in .12..0.60 }.sortedBy { abs(it.point.timeMs - markerMs) }
    for (ball in nearLine) {
        val t = ball.point.timeMs
        if (bats.any { abs(it.point.timeMs - t) <= 90 && hypot(it.x - ball.x, it.h - ball.h) <= .52 }) continue
        val bend = bendAt(balls, ball, view.pixels / STUMP_HEIGHT) ?: continue
        if (bend.cosine > .80 || bend.ratio !in .15..1.20) continue
        val frame = poses.minByOrNull { abs(it.timeMs - t) } ?: continue
        if (abs(frame.timeMs - t) > 55 || frame.joints.size != 17) continue
        fun joint(index: Int): Sample? {
            val j = frame.joints[index]
            if (j.confidence !in .55f..1f || j.x !in 0f..1f || j.y !in 0f..1f) return null
            return view.local(TrackPoint(frame.timeMs, j.x, j.y, j.confidence))
        }
        for (knee in 13..14) {
            val a = joint(knee) ?: continue
            val b = joint(knee + 2) ?: continue
            val dx = b.x - a.x
            val dy = b.h - a.h
            if (dy >= -.12 || hypot(dx, dy) !in .20..0.72) continue
            val along = ((ball.x - a.x) * dx + (ball.h - a.h) * dy) / (dx * dx + dy * dy)
            if (along !in 0.0..1.0 || hypot(ball.x - a.x - dx * along, ball.h - a.h - dy * along) > .10) continue
            return analysis.copy(deflectionMs = t, reason = "Possible pad contact · LBW review. The ball changed direction near a shin in front of the stumps on screen." +
                soundNote(impactSound, t - markerMs) + " Check for bat first, where it pitched and its height. No wicket awarded.")
        }
    }
    return analysis
}

internal fun estimateShot(
    ball: List<TrackPoint>,
    bat: List<TrackPoint>,
    wicket: Wicket?,
    width: Int,
    height: Int,
    markerMs: Long,
    impactSound: Boolean = false
): ClipAnalysis {
    fun valid(p: TrackPoint) = p.x in 0f..1f && p.y in 0f..1f && p.timeMs >= 0 && p.confidence in 0f..1f
    val tracks = ClipAnalysis(ball.filter(::valid).sortedBy { it.timeMs }.distinctBy { it.timeMs },
        bat.filter(::valid).sortedBy { it.timeMs }.distinctBy { it.timeMs },
        frameAspect = if (width > 0 && height > 0) width.toFloat() / height else null)
    fun skip(reason: String) = tracks.copy(reason = reason)
    if (wicket == null) return skip("No wicket scale for this clip. You can still review the stroke and enter runs.")
    val view = pitchView(wicket, width, height)
        ?: return skip("The wicket guide is too small or angled for a reliable scale.")
    val pixels = view.pixels
    if (tracks.ball.size < 4) return skip("Too few clear ball positions. Score this ball manually.")
    if (tracks.bat.size < 2) return skip("Bat movement was unclear. Check the replay for contact.")
    val balls = tracks.ball.map(view::local)
    val bats = tracks.bat.map(view::local)
    // Require a moving blade near the ball, not just a ball passing the stumps.
    val candidates = balls.filter {
        abs(it.point.timeMs - markerMs) <= 950 && abs(it.x) <= 1.35 && it.h in -.18..1.65
    }.mapNotNull { b ->
        val blade = bats.filter { abs(it.point.timeMs - b.point.timeMs) <= 70 }
            .minByOrNull { hypot(it.x - b.x, it.h - b.h) + abs(it.point.timeMs - b.point.timeMs) * .003 }
            ?: return@mapNotNull null
        val gap = hypot(blade.x - b.x, blade.h - b.h)
        if (gap > .52 || blade.point.confidence < .35f || b.point.confidence < .35f ||
            bats.none { it.point.confidence >= .35f && abs(it.point.timeMs - blade.point.timeMs) in 1..170 &&
                hypot(it.x - blade.x, it.h - blade.h) in .10..2.5 })
            return@mapNotNull null
        val penalty = gap + abs(b.point.timeMs - markerMs) * .00065 + abs(blade.point.timeMs - b.point.timeMs) * .002
        Triple(b, blade, penalty)
    }
    val nearest = candidates.minByOrNull { it.third }
        ?: return skip("Ball and bat did not clearly meet near the wicket.")
    // At high frame rates, the minimum image separation can occur a few
    // frames before the velocity change. Refine within the same encounter,
    // without jumping to a different delivery or accepting a distant bat.
    val turn = candidates.filter { (ball, blade, _) ->
        abs(ball.point.timeMs - nearest.first.point.timeMs) <= 150 &&
            abs(blade.point.timeMs - ball.point.timeMs) <= 40 && blade.point.confidence >= .55f &&
            hypot(blade.x - ball.x, blade.h - ball.h) <= .18
    }.mapNotNull { candidate ->
        val bend = bendAt(balls, candidate.first, pixels / STUMP_HEIGHT) ?: return@mapNotNull null
        if (bend.cosine > .70 || bend.ratio !in .3..5.0) return@mapNotNull null
        candidate to (candidate.third + .12 * bend.cosine)
    }.minByOrNull { it.second }?.first
    val (origin, blade) = turn ?: nearest
    val t0 = origin.point.timeMs
    if (abs(blade.point.timeMs - t0) <= 40 && blade.point.confidence >= .55f &&
        hypot(blade.x - origin.x, blade.h - origin.h) <= .18 && origin.h >= .15) {
        val bend = bendAt(balls, origin, pixels / STUMP_HEIGHT)
        // A modest change of direction with similar speed may be a glancing touch.
        // Reserve the keeper prompt for a rising path in the narrow stump corridor.
        if (bend != null && bend.cosine in .77..0.98 && bend.ratio in .55..1.45) {
            val airborne = bend.end.h >= .45 && bend.end.h - origin.h >= .10 &&
                abs(origin.x) <= .25 && abs(bend.end.x) <= .36
            val review = if (airborne) "Possible nick · caught behind review. The ball rose near the stumps. Check direction and catch on replay."
                else "Possible edge or nick. Check the replay for bat contact."
            return skip(review + soundNote(impactSound, t0 - markerMs) + " No wicket awarded.").copy(deflectionMs = t0)
        }
    }
    val path = mutableListOf(origin)
    for (p in balls) {
        if (p.point.timeMs <= t0) continue
        if (p.point.timeMs - t0 > 250 || p.point.timeMs - path.last().point.timeMs > 85) break
        path.add(p)
    }
    if (path.size < 4 || path.last().point.timeMs - t0 < 85)
        return skip("Too few frames after possible contact to estimate a shot.")
    // A swing near a passing ball can be a miss. If both sides are visible,
    // require a change in projected velocity around the proposed impact.
    val incoming = balls.firstOrNull { t0 - it.point.timeMs in 50..130 }
    val outgoing = path.lastOrNull { it.point.timeMs - t0 in 50..130 }
    if (incoming != null && outgoing != null) {
        val before = (t0 - incoming.point.timeMs) / 1000.0
        val after = (outgoing.point.timeMs - t0) / 1000.0
        val vx = (origin.x - incoming.x) / before
        val vy = (origin.h - incoming.h) / before
        val ux = (outgoing.x - origin.x) / after
        val uy = (outgoing.h - origin.h) / after
        if (hypot(ux - vx, uy - vy) < .25 * maxOf(hypot(vx, vy), hypot(ux, uy)))
            return skip("The ball passed the bat without a clear change in motion.")
    }
    val last = path.last()
    val rise = last.h - origin.h
    val travel = hypot(last.x - origin.x, rise)
    if (travel < .23 || travel * pixels / STUMP_HEIGHT < 7)
        return skip("The ball moved too little to estimate a direction.")
    val aerial = when {
        rise >= .22 && last.h >= .40 -> true
        rise <= .10 && (last.h <= .30 || rise <= -.20) -> false
        else -> return skip("The path is too flat or short to distinguish ground from aerial.")
    }
    val flight = fitFlight(path, aerial) ?: return skip("The observed motion did not fit a forward shot.")
    val speed = hypot(flight.forward, flight.across)
    val tolerance = (.06 + travel * .045).coerceAtMost(.20)
    if (flight.error > tolerance || speed < 2 || (!aerial && flight.up > 2.5))
        return skip("The path was inconsistent or the direction was unclear.")
    // A fit score, not a calibrated probability. Leave marginal tracks for review.
    val evidence = .75 * path.map { it.point.confidence.toDouble() }.average() + .25 * blade.point.confidence
    val confidence = (.60 * evidence + .25 * (1 - flight.error / tolerance) +
        .15 * (path.size / 6.0).coerceAtMost(1.0)).coerceIn(0.0, .95)
    if (evidence < .48 || confidence < .58) return skip("The track was too uncertain to score automatically.")
    val angle = normalizeAngle(round(Math.toDegrees(atan2(flight.across, flight.forward))))
    // Simplified virtual carry with a 20% drag allowance, or a ground roll
    // decelerating at 4 m/s². Quantize to the review controls' 1 m resolution.
    val distance = if (aerial) {
        val hangTime = (flight.up + sqrt(flight.up * flight.up + 2 * GRAVITY * origin.h.coerceAtLeast(0.0))) / GRAVITY
        .8 * speed * hangTime
    } else speed * speed / 8
    val shot = Shot(angle, round(distance).coerceIn(0.0, 100.0), aerial)
    val reason = if (aerial) "The ball rose after contact. Distance estimates carry on a virtual pitch."
        else "The ball stayed low or fell after contact. Distance includes simulated roll."
    return tracks.copy(shot = shot, confidence = confidence.toFloat(), reason = reason, contactMs = t0)
}
