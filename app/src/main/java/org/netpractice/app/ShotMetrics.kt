package org.netpractice.app

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

internal data class ShotMetrics(
    val timing: String? = null,
    val power: Int? = null,
    val flight: String? = null,
    val batSpeed: String? = null,
    val note: String = "Ball speed and flight need a clear outgoing track. Swing estimates use visible motion.",
)

private const val TRACK_CONFIDENCE = .55f
private const val MIN_SHOT_CONFIDENCE = .58f
private const val MAX_FRAME_GAP_MS = 65L
private const val SWING_WINDOW_MS = 180L
private const val TIMING_WINDOW_MS = 50
private const val STUMP_HEIGHT_METERS = .711
private const val FULL_POWER_METERS_PER_SECOND = 30.0

internal data class SwingSuggestion(val family: String?, val timing: String?, val markerMotion: String?)

internal enum class SwingEffortBand(val label: String) {
    LIGHT("Light"), MODERATE("Moderate"), STRONG("Strong"),
}

internal data class SwingEffort(val band: SwingEffortBand, val peakTorsoLengthsPerSecond: Double)
internal enum class SwingSource(val label: String) {
    BAT_TRACK("bat track"), BAT_AND_WRIST("bat and wrist"), WRIST_POSE("wrist pose"), ARM_PATH("wrist and elbow"),
}

internal data class SwingObservation(
    val effort: SwingEffort,
    val suggestion: SwingSuggestion?,
    val power: Int? = null,
    val timing: String? = null,
    val markerOffsetMs: Int? = null,
    val source: SwingSource = SwingSource.WRIST_POSE,
    val bearing: Double? = null,
    val flight: String? = null,
)

private data class SwingPoint(val ms: Int, val x: Double, val y: Double, val scale: Double, val leg: Double? = null, val count: Int = 1) {
    fun distance(other: SwingPoint) = hypot(x - other.x, y - other.y)
}

private data class SwingMotion(val path: List<SwingPoint>, val speeds: List<Pair<Int, Double>>, val reach: Double) {
    val peak = speeds.maxOf { it.second }
    val substantial get() = reach >= .45 && peak >= 1.5 && speeds.count { it.second >= 1.1 } >= 2

    fun peakOffset(): Int? {
        if (!substantial) return null
        val fast = speeds.filter { it.second >= peak * .85 }
        val first = fast.first().first
        val last = fast.last().first
        if (last - first > 80 ||
            speeds.none { it.first < first && it.second <= peak * .75 } ||
            speeds.none { it.first > last && it.second <= peak * .75 }) return null
        return (first + last) / 2
    }
}

private fun List<Double>.median(): Double {
    val ordered = sorted()
    return (ordered[(size - 1) / 2] + ordered[size / 2]) / 2
}

private fun swingWindows(samples: List<SwingPoint>, phase: Int = 0, step: Int = 80) =
    (-560 + phase..720 step step).mapNotNull { t ->
        val group = samples.filter { it.ms - t in -40 until 40 }
        if (group.size < 2) null else SwingPoint(t, group.map { it.x }.median(), group.map { it.y }.median(),
            group.map { it.scale }.median(), group.mapNotNull { it.leg }.takeIf { it.size >= 2 }?.median(), group.size)
    }

// Overlap median windows to locate a peak that falls between the coarse
// 80 ms bins. Require a continuous rise and fall in speed around that instant.
// An angle or a timing rating cannot be inferred across a missing interval.
private fun visiblePeak(samples: List<SwingPoint>, reference: Double, from: Int, to: Int): Int? {
    val windows = swingWindows(samples, step = 20).associateBy { it.ms }
    val speeds = (from - 120..to + 120 step 20).mapNotNull { t ->
        val a = windows[t - 60] ?: return@mapNotNull null
        val b = windows[t] ?: return@mapNotNull null
        val c = windows[t + 60] ?: return@mapNotNull null
        if (maxOf(a.scale,b.scale,c.scale) > minOf(a.scale,b.scale,c.scale)*1.45 ||
            a.distance(c) < .80 * (a.distance(b) + b.distance(c))) return@mapNotNull null
        t to a.distance(c) / .12
    }.toMap()
    val peak = speeds.values.maxOrNull() ?: return null
    if (peak < maxOf(2.0, reference * .80) || peak > reference * 2.0) return null
    val fast = speeds.keys.filter { speeds.getValue(it) >= peak * .85 }
    val middle = (fast.first() + fast.last()) / 2
    if (middle !in from..to || fast.last() - fast.first() > 100 || fast.size < 2) return null
    for (sign in listOf(-1,1)) {
        val edge = if (sign == -1) fast.first() else fast.last()
        val flank = (20..100 step 20).map { speeds[edge + sign * it] ?: return null }
        if (flank.min() > .70 * peak) return null
    }
    return middle
}

private fun timingLabel(phase: Int) = when {
    phase < -TIMING_WINDOW_MS -> "Early"
    phase > TIMING_WINDOW_MS -> "Late"
    else -> "Perfect"
}

private fun swingMotion(windows: List<SwingPoint>): SwingMotion? {
    val path = windows.filter { abs(it.ms) <= 320 }
    if (path.size < 6 || path.first().ms > -160 || path.last().ms < 160 ||
        path.none { it.ms == 0 } || path.maxOf { it.scale } > 1.8 * path.minOf { it.scale }) return null
    val reach = path.maxOf { a -> path.maxOf(a::distance) }
    val speeds = path.mapNotNull { a ->
        if (a.ms !in -320..160) return@mapNotNull null
        if (path.none { it.ms == a.ms + 80 }) return@mapNotNull null
        val b = path.firstOrNull { it.ms == a.ms + 160 } ?: return@mapNotNull null
        a.ms + 80 to a.distance(b) / .16
    }
    val peak = speeds.maxOfOrNull { it.second } ?: return null
    if (reach < .20 || peak < .85 || speeds.count { it.second >= .65 } < 2) return null
    return SwingMotion(path, speeds, reach)
}

internal fun swingSuggestion(analysis: ClipAnalysis): SwingSuggestion? = observeSwing(analysis)?.suggestion

internal fun observeSwing(analysis: ClipAnalysis): SwingObservation? {
    val primary = observeAtMarker(analysis)
    if (analysis.contactMs != null || analysis.deflectionMs != null || analysis.shot != null ||
        primary?.power != null && (primary.bearing != null || primary.suggestion?.family != null)) return primary
    // A fast blade can disappear just after impact. Retain its measured peak
    // and effort, but use hand motion for direction only during the same swing.
    if (primary?.source == SwingSource.BAT_TRACK && primary.power != null) {
        val hands = observeAtMarker(analysis.copy(bat = emptyList()))
        withWristBearing(primary, hands)?.let { return it }
    }
    // The live camera can mark a step or lose the gloves at impact. Search the
    // adjacent follow-through, requiring two landmarks to agree through several frames.
    armPath(analysis)?.let { return it }
    val distant = observeAtMarker(analysis, allowDistantSwing = true)
    return if (distant?.power != null && distant.bearing != null) distant else primary
}

internal fun withWristBearing(blade: SwingObservation, hands: SwingObservation?): SwingObservation? {
    if (blade.source != SwingSource.BAT_TRACK || blade.bearing != null ||
        hands?.source != SwingSource.WRIST_POSE || hands.bearing == null || hands.power == null) return null
    val bladeTime = blade.markerOffsetMs ?: return null
    val handTime = hands.markerOffsetMs ?: return null
    if (abs(handTime - bladeTime) > 100) return null
    return blade.copy(bearing = hands.bearing, source = SwingSource.BAT_AND_WRIST)
}

private fun armPath(analysis: ClipAnalysis): SwingObservation? {
    val event = analysis.technique?.eventMs ?: return null
    val aspect = analysis.frameAspect?.takeIf { it in .25f..4f } ?: return null
    val wrists = mutableListOf<SwingPoint>()
    val elbows = mutableListOf<SwingPoint>()
    for (pose in analysis.poses.distinctBy { it.timeMs }) {
        if (pose.timeMs - event !in -440L..679L) continue
        val f = cricketPoseFeatures(pose, aspect) ?: continue
        val l = pose.visibleJoint(7, .18f) ?: continue
        val r = pose.visibleJoint(8, .18f) ?: continue
        val j = pose.joints
        if (hypot((j[9].x - j[10].x)*aspect, j[9].y - j[10].y) > 1.25*f.torsoLength) continue
        val ms = (pose.timeMs-event).toInt()
        val scale = f.torsoLength
        val wrist = SwingPoint(ms, f.wristX/scale, f.wristY/scale, scale)
        val elbow = SwingPoint(ms, (l.x+r.x-j[11].x-j[12].x)*aspect/(2*scale),
            (l.y+r.y-j[11].y-j[12].y)/(2*scale), scale)
        if (wrist.distance(elbow) <= 1.35) {
            wrists.add(wrist)
            elbows.add(elbow)
        }
    }
    // A frame gap can split valid observations across adjacent bins. Slide the
    // bins together, keeping elbow and wrist samples on exactly the same frames.
    val segments = listOf(0, 20, 40, 60).mapNotNull { phase ->
        armSegment(swingWindows(wrists, phase), swingWindows(elbows, phase).associateBy { it.ms })
    }
    val peak = segments.maxOfOrNull { it.speed } ?: return null
    // Compare competing directions at similar speeds. Preparation is often
    // slower and can run in the opposite direction from the stroke.
    val candidates = segments.filter { it.speed >= .65 * peak }
    val matches = candidates.map { candidate ->
        candidates.filter { other ->
            val delta = abs(other.angle - candidate.angle)
            delta <= 30 && abs(other.middle - candidate.middle) <= 120
        }
    }.maxByOrNull { it.size } ?: return null
    if (matches.size * 2 <= candidates.size) return null
    val speed = matches.map { it.speed }.median()
    val angle = matches.map { it.angle }.median()
    val middle = matches.map { it.middle.toDouble() }.median()
    val family = if (abs(angle) >= 67.5) "Cut or pull" else "Drive"
    val band = if (speed >= 7) SwingEffortBand.STRONG else SwingEffortBand.MODERATE
    val power = (speed * 100 / 12).roundToInt().coerceIn(1,100)
    val offset = visiblePeak(wrists, speed, -240, 480)?.takeIf { abs(it - middle) <= 120 }
    val timing = offset?.let(::timingLabel)
    val high = matches.count { it.high } * 2 > matches.size
    return SwingObservation(SwingEffort(band, speed), SwingSuggestion(family, timing, null),
        power, timing, offset, SwingSource.ARM_PATH, normalizeAngle(angle),
        if (power >= 50 && high) "Lofted" else "Grounded")
}

private data class ArmSegment(val speed: Double, val angle: Double, val middle: Int, val high: Boolean)

private fun armSegment(hand: List<SwingPoint>, arm: Map<Int, SwingPoint>): ArmSegment? {
    // Require a sustained displacement. A single misplaced joint, return to
    // guard, scale jump, or isolated pre-delivery lift cannot provide a result.
    val paths = hand.windowed(4).mapNotNull { group ->
        val (a,b,c,d) = group
        if (b.ms-a.ms != 80 || d.ms-c.ms != 80 || c.ms-b.ms !in 80..240 ||
            b.ms !in -240..400 || c.ms < 0 || group.maxOf { it.scale } > group.minOf { it.scale }*1.65) return@mapNotNull null
        val x = a.x-d.x
        val y = a.y-d.y
        val travel = hypot(x,y)
        val e = arm.getValue(a.ms)
        val h = arm.getValue(d.ms)
        val ex = e.x-h.x
        val ey = e.y-h.y
        if (travel < .72 || y < -.35 || hypot(ex,ey) < .35 ||
            x*ex + y*ey < .70*travel*hypot(ex,ey) ||
            a.distance(b)+b.distance(c)+c.distance(d) > travel*1.45 ||
            a.distance(c) < travel*.42 || b.distance(d) < travel*.42 ||
            (d.y > -.25 && abs(d.x) < .75)) return@mapNotNull null
        val speed = travel*1000/(d.ms-a.ms)
        if (speed !in 2.0..13.0) return@mapNotNull null
        val angle = Math.toDegrees(kotlin.math.atan2(x, maxOf(0.0,y)))
        ArmSegment(speed, angle, (a.ms + d.ms) / 2, y > 1.05 && y > abs(x))
    }
    // A fast cross-bat finish may leave the crop in under 240 ms. A dense,
    // accelerating passage toward the centre after the marker is stronger
    // than the preceding slow lift. Require agreement at both intervals.
    val fast = hand.windowed(3).mapNotNull { group ->
        val (a,b,c) = group
        if (a.ms !in 0..320 || c.ms-a.ms != 160 || group.any { it.count < 5 } ||
            group.maxOf { it.scale } > group.minOf { it.scale } * 1.35) return@mapNotNull null
        val x = a.x - c.x
        val y = a.y - c.y
        if (abs(x) < 1.0 || abs(a.x) < .9 || abs(c.x) > .55 || abs(y) > .40 * abs(x) ||
            c.y > .15 || hypot(x,y) > 2.08) return@mapNotNull null
        val e = arm.getValue(a.ms)
        val f = arm.getValue(b.ms)
        val g = arm.getValue(c.ms)
        if ((a.x-b.x)/x !in .20..0.60 || (e.x-f.x)/x < .10 || (f.x-g.x)/x < .15 ||
            (e.x-g.x)/x !in .5..1.25 || abs(e.y-g.y) > .4) return@mapNotNull null
        ArmSegment(hypot(x,y) / .16, Math.toDegrees(kotlin.math.atan2(x, maxOf(0.0,y))), b.ms, false)
    }.maxByOrNull { it.speed }
    val sustained = paths.maxByOrNull { it.speed } ?: return fast
    return fast?.takeIf { it.speed > sustained.speed * 1.4 } ?: sustained
}

// A distant batter may become occluded in the downswing. Use only the
// observed displacement when the hands start low and hold a high finish.
// Never locate a peak or assert contact from the gap.
private fun heldFinish(windows: List<SwingPoint>): SwingObservation? {
    for (group in windows.windowed(4)) {
        val (a,b,c,d) = group
        if (a.ms !in -240..80 || b.ms - a.ms != 80 || c.ms - b.ms != 80 || d.ms - c.ms != 80 ||
            b.ms < 0 || a.y < -.15 || a.y > .45 || maxOf(b.y,c.y,d.y) > -.8 ||
            group.any { it.count < 5 } || group.maxOf { it.scale } > group.minOf { it.scale } * 1.8 ||
            b.distance(c) > .45 || c.distance(d) > .45) continue
        val rise = a.y - c.y
        val lateral = a.x - c.x
        if (rise !in .85..1.8 || abs(lateral) > .55 * rise ||
            windows.none { a.ms - it.ms in 80..240 && it.distance(a) <= .45 }) continue
        val speed = a.distance(c) / .16
        val power = (speed * 100 / 12).roundToInt().coerceIn(1,100)
        val angle = normalizeAngle(Math.toDegrees(kotlin.math.atan2(lateral, rise)))
        val band = if (speed >= 7) SwingEffortBand.STRONG else SwingEffortBand.MODERATE
        return SwingObservation(SwingEffort(band, speed), SwingSuggestion("Drive", null, null),
            power, bearing = angle, flight = if (rise > 1.05 && power >= 50) "Lofted" else "Grounded")
    }
    return null
}

private fun observeAtMarker(analysis: ClipAnalysis, allowDistantSwing: Boolean = false): SwingObservation? {
    val event = analysis.contactMs ?: analysis.technique?.eventMs ?: return null
    val aspect = analysis.frameAspect?.takeIf { it in .25f..4f } ?: return null
    // Hip-relative displacement limits sensitivity to camera distance and stepping.
    // Median windows stop a single misplaced joint at high frame rates becoming a swing.
    val poses = analysis.poses.asSequence().filter { it.timeMs - event in -600L until 760L }
        .distinctBy { it.timeMs }.mapNotNull { pose ->
            val f = cricketPoseFeatures(pose, aspect, allowDistantSwing) ?: return@mapNotNull null
            val left = pose.joints[9]
            val right = pose.joints[10]
            if (hypot((left.x - right.x) * aspect, left.y - right.y) > 1.25 * f.torsoLength)
                return@mapNotNull null
            val j = pose.joints
            val legs = if (j[15].confidence >= .2f && j[16].confidence >= .2f)
                (j[15].y + j[16].y - j[11].y - j[12].y) / (2 * f.torsoLength) else null
            val wrist = SwingPoint((pose.timeMs - event).toInt(), f.wristX / f.torsoLength,
                f.wristY / f.torsoLength, f.torsoLength, legs)
            SwingPose(wrist, (j[11].x.toDouble() + j[12].x) * aspect / 2, (j[11].y.toDouble() + j[12].y) / 2)
        }.toList()
    if (allowDistantSwing && poses.count { abs(it.wrist.ms) <= 320 && it.wrist.scale < .05 } < 6)
        return null
    val windows = swingWindows(poses.map { it.wrist })
    val wrists = swingMotion(windows)
    val blade = bladeSwing(analysis.bat, event, aspect, poses)
    val source = if (blade != null) SwingSource.BAT_TRACK else SwingSource.WRIST_POSE
    val measured = blade ?: wrists ?: return if (allowDistantSwing) heldFinish(windows) else null
    val peakOffset = measured.peakOffset() ?: if (measured.substantial && blade == null)
        visiblePeak(poses.map { it.wrist }, measured.peak, -240, 240) else null
    val timing = peakOffset?.let(::timingLabel)
    val band = when {
        measured.reach >= 1.25 && measured.peak >= 7 -> SwingEffortBand.STRONG
        measured.reach >= .8 && measured.peak >= 3 -> SwingEffortBand.MODERATE
        else -> SwingEffortBand.LIGHT
    }
    // Fixed visual effort scales. The longer lever of the blade tip needs its own reference.
    val power = measured.peak.takeIf { measured.substantial }?.let {
        val fullScale = if (blade != null) 18 else 12
        (100 * it / fullScale).roundToInt().coerceIn(0, 100)
    }
    val effort = SwingEffort(band, measured.peak)
    if (analysis.deflectionMs != null || analysis.shot?.wicket == true)
        return SwingObservation(effort, null, source = source)
    // Use a coherent swing first. For a reversing path use the outgoing segment
    // from the lowest hands/blade frame. Avoid treating a backswing as the finish.
    val low = measured.path.filter { abs(it.ms) <= 160 }.maxByOrNull { it.y }
    val finish = low?.let { start -> measured.path.filter { it.ms - start.ms in 80..240 } }
    val end = finish?.lastOrNull()
    val riseAfter = if (low != null && end != null) low.y - end.y else 0.0
    val lateral = if (low != null && end != null) low.x - end.x else 0.0
    val sustained = low != null && finish != null && finish.size >= 2 &&
        finish.zipWithNext().all { (a, b) -> b.ms - a.ms == 80 && b.distance(low) + .10 >= a.distance(low) }
    val bearing = if (measured.substantial) {
        swingBearing(measured.path.map { Triple(it.ms, it.x, it.y) }, measured.speeds) ?: when {
            !sustained -> null
            maxOf(abs(lateral), riseAfter) >= .35 ->
                normalizeAngle(Math.toDegrees(kotlin.math.atan2(lateral, maxOf(0.0, riseAfter))))
            else -> null
        }
    } else null
    val observation = SwingObservation(effort, null, power, timing,
        peakOffset?.takeIf { analysis.contactMs == null }, source, bearing, when {
            power == null -> null
            sustained && riseAfter > 1.05 && riseAfter > abs(lateral) && power >= 50 -> "Lofted"
            else -> "Grounded"
        })
    if (wrists == null) return observation
    val path = wrists.path
    val reach = wrists.reach
    val rise = path.maxOf { a -> path.filter { it.ms >= a.ms }.maxOf { b -> a.y - b.y } }
    val across = path.maxOf { it.x } - path.minOf { it.x }
    // Keep stroke classification in the narrower stroke window.
    val speeds = wrists.speeds.filter { it.first in -160..160 }
    val peak = speeds.maxOfOrNull { it.second } ?: return observation
    if (reach < .20 || peak < .85 || speeds.count { it.second >= .65 } < 2) return observation
    // The wrists can move without touching the ball. A clear pose sequence can
    // describe that movement even when there isn't evidence to suggest a shot.
    // A low cross-bat reach accompanied by sustained knee flexion is distinct
    // from a standing cut. Do not use camera-relative hip height on its own.
    val standing = windows.filter { it.ms <= -160 }.mapNotNull { it.leg }
    val lowReach = path.any { abs(it.x) >= .8 && it.y >= -.2 }
    // The player can already be bending by the last few guard frames.
    val guardHeight = standing.sortedDescending().getOrNull(1)
    val crouched = guardHeight != null && guardHeight > 1.25 &&
        windows.count { it.ms in 80..640 && it.leg != null && it.leg < guardHeight * .75 && it.y > -.5 } >= 2
    // The live stance detector can mark the initial step before the downswing.
    // When the marker precedes a distinct rising finish, require two high
    // windows and an uninterrupted rise before treating light movement as a drive.
    val risingFinish = windows.zipWithNext().firstOrNull { (a, b) ->
        a.ms in 160..640 && b.ms - a.ms == 80 && maxOf(a.y, b.y) <= -.75 &&
            windows.any { start -> a.ms - start.ms in 80..240 &&
                start.y - a.y >= .75 && abs(start.x - a.x) < start.y - a.y }
    }
    if (analysis.contactMs == null && power == null && risingFinish != null && across < .85) {
        val high = risingFinish.first
        val ramp = windows.filter { high.ms - it.ms in 0..240 }
        if (ramp.size == 4 && ramp.first().y - high.y >= .75 &&
            ramp.zipWithNext().all { (a,b) -> a.y + .05 >= b.y } &&
            abs(high.x - ramp.first().x) < .45) {
            val speed = ramp.zipWithNext().maxOf { (a,b) -> (a.y - b.y) / .08 }
            val index = (speed * 100 / 12).roundToInt().coerceIn(1, 100)
            return SwingObservation(SwingEffort(SwingEffortBand.LIGHT, speed),
                SwingSuggestion("Drive", null, null), power = index, bearing = 0.0,
                flight = if (index >= 50 && ramp.first().y - high.y > 1.05) "Lofted" else "Grounded")
        }
    }
    if (analysis.contactMs == null && risingFinish == null && !(lowReach && crouched) &&
        (reach < .45 || peak < 1.5 || speeds.count { it.second >= 1.1 } < 2)) return observation
    val family = when {
        lowReach && crouched && across > .55 && rise < .65 -> "Sweep"
        risingFinish != null && across < .85 -> "Drive"
        rise >= .65 && rise > across * 1.25 -> "Drive"
        across >= .75 && across > rise * 1.25 -> "Cut or pull"
        reach < .80 && path.all { it.y > -.65 } &&
            path.count { it.ms >= 0 && it.distance(path.first()) >= .35 } >= 2 -> "Defensive block"
        else -> null
    }
    if (analysis.contactMs == null && family == null) return observation
    val markerMotion = observation.markerOffsetMs?.let { phase ->
        when {
            phase < 0 -> "before"
            phase > 0 -> "after"
            else -> "near"
        }
    }
    return observation.copy(suggestion = SwingSuggestion(family, timing, markerMotion))
}

private data class SwingPose(val wrist: SwingPoint, val hipX: Double, val hipY: Double)

private fun bladeSwing(points: List<TrackPoint>, event: Long, aspect: Float, poses: List<SwingPose>): SwingMotion? {
    val track = clearTrack(points, event, -360, 360)
    val blade = track.mapNotNull { point ->
        val ms = (point.timeMs - event).toInt()
        val pose = poses.minByOrNull { abs(it.wrist.ms - ms) } ?: return@mapNotNull null
        val scale = pose.wrist.scale
        val sample = SwingPoint(ms, (point.x * aspect - pose.hipX) / scale, (point.y - pose.hipY) / scale, scale)
        sample.takeIf { abs(pose.wrist.ms - ms) <= 45 && it.distance(pose.wrist) <= 3.4 }
    }
    val motion = swingMotion(swingWindows(blade)) ?: return null
    val peak = motion.peakOffset() ?: return null
    val sweep = motion.path.filter { abs(it.ms - peak) <= 120 }
    val length = sweep.zipWithNext().sumOf { (a, b) -> a.distance(b) }
    // Reject discontinuities and mostly reversing tracks around the fastest movement.
    if (sweep.size < 3 || sweep.zipWithNext().any { (a, b) -> b.ms - a.ms != 80 } ||
        sweep.first().distance(sweep.last()) < length * .65) return null
    // A standing blade in the background can look fast relative to a stepping batter.
    fun bladePosition(ms: Int): Pair<Double, Double>? {
        val nearby = track.filter { it.timeMs - event - ms in -40L until 40L }
        if (nearby.size < 2) return null
        return nearby.map { it.x.toDouble() * aspect }.median() to nearby.map { it.y.toDouble() }.median()
    }
    val start = bladePosition(sweep.first().ms) ?: return null
    val end = bladePosition(sweep.last().ms) ?: return null
    if (hypot(end.first - start.first, end.second - start.second) < length * sweep.map { it.scale }.median() * .45)
        return null
    return motion
}

/** Read estimates from the automatic shot only. Manual scores and review marks carry no motion evidence. */
internal fun shotMetrics(
    analysis: ClipAnalysis,
    wicket: Wicket? = null,
    frameAspect: Float? = analysis.frameAspect,
    reviewedContact: Boolean = false,
): ShotMetrics {
    val contact = analysis.contactMs?.takeIf { it >= 0 } ?: return ShotMetrics()
    val shot = analysis.shot?.takeIf { it.isValid() && !it.wicket && analysis.confidence in MIN_SHOT_CONFIDENCE..1f }
    if (shot == null && !reviewedContact) return ShotMetrics()
    val flight = shot?.flightLabel
    val aspect = frameAspect?.takeIf { it in .25f..4f }?.toDouble()
    if (aspect == null) return ShotMetrics(flight = flight,
        note = "Upright video dimensions are needed for timing, power and bat speed estimates.")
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
        if (flight != null) add("Flight is estimated from the initial ball path.")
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

// A practice projection is computed on read and never enters the ball tracker or match ledger.
internal data class ShotEvidence(val metrics: ShotMetrics, val swing: SwingObservation?, val side: String?,
    val possibleContactMs: Long? = null) {
    fun project(edits: ShotEdits, flight: String?, hand: BattingHand?): Shot? {
        val motion = swing ?: return null
        val power = edits.power ?: metrics.power ?: motion.power ?: return null
        val family = edits.name ?: motion.suggestion?.family
        val angle = when {
            side != null -> wheelAngle(if (side == "Off side") 45.0 else 315.0, hand)
            family == "Sweep" -> wheelAngle(270.0, hand)
            family == "Leg glance" -> wheelAngle(225.0, hand)
            family == "Scoop" -> 180.0
            motion.bearing != null -> motion.bearing
            family == "Drive" || family == "Defensive block" -> 0.0
            else -> return null
        }
        val timing = edits.timing ?: metrics.timing ?: motion.timing
        // The capture marker is a weaker reference than an actual contact frame.
        val marker = edits.timing == null && metrics.timing == null && motion.markerOffsetMs != null
        val efficiency = when (timing) {
            "Perfect" -> if (marker) .90 else 1.0
            "Early", "Late" -> if (marker) .72 else .62
            else -> .80
        }
        val distance = power * (.30 + .007 * power) * efficiency
        return Shot(angle, if (family == "Defensive block") minOf(distance, 9.0) else distance,
            (flight ?: metrics.flight ?: motion.flight) == "Lofted")
    }
}
