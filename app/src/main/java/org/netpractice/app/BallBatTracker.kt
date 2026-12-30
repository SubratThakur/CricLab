package org.netpractice.app

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** Tracks compact motion and the tip of an isolated bat blade in fixed-camera video. */
internal class BallBatTracker(
    private val width: Int,
    private val height: Int,
    wicket: Wicket?,
    private val profile: BallProfile? = null,
) {
    private data class Dot(
        val time: Long,
        val x: Double,
        val y: Double,
        val radius: Double,
        val quality: Double,
    ) {
        fun distanceTo(other: Dot) = hypot(x - other.x, y - other.y)
    }

    private data class Blade(val center: Dot, val lower: Dot, val upper: Dot, val axis: Double)
    private data class Detections(val time: Long, val segment: Int, val balls: List<Dot>, val blades: List<Blade>)

    private class Link(val dot: Dot, val before: Link?, val penalty: Double = 0.0) {
        val count: Int = (before?.count ?: 0) + 1
        val start: Dot = before?.start ?: dot
        val quality: Double = dot.quality + (before?.quality ?: 0.0)
        val cost: Double = penalty + (before?.cost ?: 0.0)
        val observedMs: Long = if (before == null) 33 else
            before.observedMs + minOf(dot.time - before.dot.time, 33L)
        val score get() = (observedMs / 33.0).coerceAtMost(8.0) * 0.33 +
            (quality - cost) / count
    }

    private val size = Math.multiplyExact(width, height).also { require(width >= 16 && height >= 16) }
    private val shortSide = minOf(width, height).toDouble()
    private val motionFrames = Array(4) { IntArray(size) }
    private val motionTimes = LongArray(motionFrames.size)
    private var motionCount = 0
    private var motionHead = 0
    private val background = IntArray(size)
    private var lastBackgroundUpdate = 0L
    private val mask = ByteArray(size)
    private val queue = IntArray(size)
    private val wicketX = wicket?.let { (it.left.x + it.right.x) * width / 2.0 }
    private val wicketBase = wicket?.let { (it.left.y + it.right.y) * height / 2.0 }
    private val wicketHeight = wicket?.let { ((it.left.y + it.right.y) / 2.0 - it.top.y) * height }
    private val ballSpan = if (wicketHeight == null) shortSide * 0.045 else
        minOf(shortSide * 0.045, wicketHeight * 0.32).coerceAtLeast(5.0)
    private val ballMotionThreshold = when (profile?.type) {
        BallType.LEATHER -> 16
        BallType.SYNTHETIC -> 18
        BallType.TENNIS -> 20
        null -> MOTION_THRESHOLD
    }
    private val ballAspectLimit = when (profile?.type) {
        BallType.LEATHER -> 3.2
        BallType.SYNTHETIC -> 3.0
        BallType.TENNIS -> 2.8
        null -> 2.7
    }
    private val bladeSpan = maxOf(shortSide * 0.036, (wicketHeight ?: 0.0) * 0.38)
    private val frames = mutableListOf<Detections>()
    private var lastTime: Long? = null
    private var segment = 0
    private val evidence = mutableListOf<TrackerFrameEvidence>()
    val frameEvidence: List<TrackerFrameEvidence> get() = evidence.toList()

    /** Each call accepts the current upright frame and keeps no reference to the caller's pixels. */
    fun add(timeMs: Long, argb: IntArray) {
        require(argb.size == size)
        val last = lastTime
        if (last != null && timeMs <= last) {
            evidence += TrackerFrameEvidence(timeMs, 0, 0, "non-increasing timestamp")
            return
        }
        lastTime = timeMs
        if (last == null || timeMs - last > MAX_GAP_MS) {
            resetMotion(timeMs, argb)
            evidence += TrackerFrameEvidence(timeMs, 0, 0, "motion baseline")
            return
        }

        // A physical motion interval preserves the visible shape of overlapping
        // silhouettes when the camera delivers a frame every 8 ms.
        val reference = motionReference(timeMs)
        val updateBackground = timeMs - lastBackgroundUpdate >= BACKGROUND_STEP_MS
        var changed = 0
        for (index in argb.indices) {
            val pixel = argb[index]
            val base = background[index]
            val contrast = minOf(colorDelta(pixel, reference[index]), colorDelta(pixel, base))
            val ballPixel = contrast >= ballMotionThreshold && profile != null && matchesColor(pixel, profile.color)
            val strength = contrast.coerceAtMost(127)
            // The two signs keep a colored ball separate from an adjacent moving blade.
            mask[index] = when {
                ballPixel -> (-strength).toByte()
                contrast >= MOTION_THRESHOLD -> strength.toByte()
                else -> 0
            }
            if (mask[index] != 0.toByte()) changed++
            if (updateBackground) background[index] = settle(base, pixel)
        }
        // A large exposure jump or camera movement can create an entire frame of false blobs.
        if (changed > size / 6) {
            resetMotion(timeMs, argb)
            evidence += TrackerFrameEvidence(timeMs, 0, 0, "scene change")
            return
        }
        if (updateBackground) lastBackgroundUpdate = timeMs
        if (timeMs - motionTimes[motionHead] >= MOTION_SAMPLE_MS) rememberMotionFrame(timeMs, argb)

        val balls = mutableListOf<Dot>()
        val blades = mutableListOf<Blade>()
        for (index in mask.indices) {
            if (mask[index] != 0.toByte()) detectBlob(index, timeMs, balls, blades)
        }
        evidence += TrackerFrameEvidence(timeMs, balls.size, blades.size, null)
        frames += Detections(timeMs, segment, balls.sortedByDescending { it.quality }.take(12),
            blades.sortedByDescending { it.center.quality }.take(6))
    }

    val ball: List<TrackPoint>
        get() {
            val active = mutableListOf<Link>()
            val votes = mutableMapOf<Dot, Double>()
            var activeSegment = 0
            for (frame in frames) {
                if (frame.segment != activeSegment) {
                    active.clear()
                    activeSegment = frame.segment
                }
                active.removeAll { frame.time - it.dot.time > MAX_GAP_MS }
                val additions = mutableListOf<Link>()
                for (dot in frame.balls) {
                    val continuations = active.mapNotNull { link ->
                        motionCost(link, dot)?.let { Link(dot, link, it) }
                    }.sortedByDescending { it.score }.take(2)
                    additions += continuations
                    additions += Link(dot, null)
                    continuations.forEach { voteForPath(it, votes) }
                }
                active += additions
            }
            return frames.mapNotNull { frame ->
                unambiguous(frame.balls.mapNotNull { dot -> votes[dot]?.let { dot to it } }, 0.17)
                    ?.let { (dot, score) -> point(dot, dot.quality * 0.65 + (score - 0.75).coerceIn(0.0, 1.0) * 0.35) }
            }
        }

    val bat: List<TrackPoint>
        get() {
            var start = 0
            var end = 0
            return frames.mapNotNull { frame ->
                while (frame.time - frames[start].time > MAX_BLADE_GAP_MS) start++
                while (end < frames.size && frames[end].time - frame.time <= MAX_BLADE_GAP_MS) end++
                val ranked = frame.blades.mapNotNull bladeLoop@{ blade ->
                    // Bucket support in elapsed time so 120 fps doesn't give four
                    // votes to the same motion that gives one vote at 30 fps.
                    var support = 0
                    var lowerTravel = 0.0
                    var upperTravel = 0.0
                    for (index in start until end) {
                        val other = frames[index]
                        val delta = other.time - frame.time
                        val dt = abs(delta)
                        if (other.segment != frame.segment || dt < MOTION_SAMPLE_MS) continue
                        val band = 1 shl ((delta + MAX_BLADE_GAP_MS) / BACKGROUND_STEP_MS).toInt()
                        if (support and band != 0) continue
                        val match = other.blades.firstOrNull { coherentSwing(blade, it, dt) } ?: continue
                        val directLower = blade.lower.distanceTo(match.lower)
                        val directUpper = blade.upper.distanceTo(match.upper)
                        val swappedLower = blade.lower.distanceTo(match.upper)
                        val swappedUpper = blade.upper.distanceTo(match.lower)
                        if (directLower + directUpper <= swappedLower + swappedUpper) {
                            lowerTravel += directLower
                            upperTravel += directUpper
                        } else {
                            lowerTravel += swappedLower
                            upperTravel += swappedUpper
                        }
                        support = support or band
                    }
                    val matches = Integer.bitCount(support)
                    if (matches == 0) return@bladeLoop null
                    // Retain the distal end through a horizontal swing when the
                    // endpoint on the upper side has clear rotational support.
                    val swingDifference = maxOf(blade.center.radius * 0.10, (blade.lower.y - blade.upper.y) * 0.45)
                    val tip = if (matches >= 2 && upperTravel > lowerTravel * 1.5 &&
                        upperTravel - lowerTravel > swingDifference * matches) blade.upper else blade.lower
                    tip to (tip.quality + minOf(matches, 3) * 0.10)
                }
                unambiguous(ranked, 0.10)?.let { (tip, score) -> point(tip, score) }
            }
        }

    private fun motionReference(timeMs: Long): IntArray {
        var index = motionHead
        repeat(motionCount - 1) {
            if (timeMs - motionTimes[index] >= MOTION_BASELINE_MS) return motionFrames[index]
            index = (index + motionFrames.lastIndex) % motionFrames.size
        }
        return motionFrames[index]
    }

    private fun rememberMotionFrame(timeMs: Long, argb: IntArray) {
        motionHead = (motionHead + 1) % motionFrames.size
        motionCount = minOf(motionCount + 1, motionFrames.size)
        motionTimes[motionHead] = timeMs
        argb.copyInto(motionFrames[motionHead])
    }

    private fun resetMotion(timeMs: Long, argb: IntArray) {
        motionCount = 0
        rememberMotionFrame(timeMs, argb)
        argb.copyInto(background)
        lastBackgroundUpdate = timeMs
        segment++
    }

    private fun detectBlob(start: Int, time: Long, balls: MutableList<Dot>, blades: MutableList<Blade>) {
        var count = 0
        var queued = 1
        val ballColored = mask[start] < 0
        var signal = abs(mask[start].toInt())
        queue[0] = start
        mask[start] = 0
        var left = width
        var right = 0
        var top = height
        var bottom = 0
        var sumX = 0.0
        var sumY = 0.0
        var sumXX = 0.0
        var sumXY = 0.0
        var sumYY = 0.0
        while (count < queued) {
            val index = queue[count++]
            val x = index % width
            val y = index / width
            left = minOf(left, x)
            right = maxOf(right, x)
            top = minOf(top, y)
            bottom = maxOf(bottom, y)
            sumX += x
            sumY += y
            sumXX += x.toDouble() * x
            sumXY += x.toDouble() * y
            sumYY += y.toDouble() * y
            for (row in maxOf(y - 1, 0)..minOf(y + 1, height - 1)) {
                for (col in maxOf(x - 1, 0)..minOf(x + 1, width - 1)) {
                    val neighbor = row * width + col
                    val strength = mask[neighbor].toInt()
                    if (strength != 0 && (strength < 0) == ballColored) {
                        signal += abs(strength)
                        mask[neighbor] = 0
                        queue[queued++] = neighbor
                    }
                }
            }
        }

        val span = maxOf(right - left + 1, bottom - top + 1)
        if (count < 3 || span > shortSide * 0.47) return
        val x = sumX / count
        val y = sumY / count
        val varX = sumXX / count - x * x
        val varY = sumYY / count - y * y
        val covariance = sumXY / count - x * y
        val spread = hypot(varX - varY, 2 * covariance)
        val major = (varX + varY + spread) / 2.0
        val minor = (varX + varY - spread) / 2.0
        val aspect = sqrt((major + 0.30) / (minor + 0.30))
        val threshold = if (ballColored) ballMotionThreshold else MOTION_THRESHOLD
        val contrast = ((signal.toDouble() / count - threshold) / 60.0).coerceIn(0.0, 1.0)
        if ((profile == null || ballColored) && span <= ballSpan && aspect <= ballAspectLimit) {
            val compactness = 1.0 - (aspect - 1.0) / (ballAspectLimit - 1.0)
            val colorEvidence = if (ballColored) 0.08 else 0.0
            val quality = (0.32 + compactness * 0.25 + minOf(count / 12.0, 1.0) * 0.15 +
                contrast * 0.20 + colorEvidence).coerceAtMost(1.0)
            balls += Dot(time, x, y, sqrt(count / PI), quality)
        } else if (count >= 10 && aspect in 2.8..19.0 && nearWicket(x, y, 0.23)) {
            val axis = atan2(2 * covariance, varX - varY) / 2.0
            val dx = cos(axis)
            val dy = sin(axis)
            var first = 0.0
            var last = 0.0
            for (index in 0 until count) {
                val pixel = queue[index]
                val projection = (pixel % width - x) * dx + (pixel / width - y) * dy
                first = minOf(first, projection)
                last = maxOf(last, projection)
            }
            val length = last - first
            if (length < bladeSpan || length > minOf(shortSide * 0.47, (wicketHeight ?: shortSide) * 2.25)) return
            val quality = 0.38 + contrast * 0.20 + minOf(aspect / 7, 1.0) * 0.16
            fun endpoint(projection: Double) = Dot(time, (x + dx * projection).coerceIn(0.0, width - 1.0),
                (y + dy * projection).coerceIn(0.0, height - 1.0), 3.0, quality)
            val lower = if (dy >= 0.0) last else first
            val upper = if (dy >= 0.0) first else last
            blades += Blade(Dot(time, x, y, length, quality), endpoint(lower), endpoint(upper), axis)
        }
    }

    private fun nearWicket(x: Double, y: Double, fallback: Double): Boolean {
        val centerX = wicketX ?: width / 2.0
        val baseY = wicketBase ?: height * 0.72
        val stump = wicketHeight ?: shortSide * 0.16
        val radius = maxOf(shortSide * fallback, stump * 1.75)
        return hypot(x - centerX, y - (baseY - stump * 0.55)) <= radius
    }

    private fun motionCost(link: Link, next: Dot): Double? {
        val last = link.dot
        val dt = next.time - last.time
        if (dt <= 0 || dt > MAX_GAP_MS) return null
        val travel = last.distanceTo(next)
        val sizeRatio = maxOf(last.radius, next.radius) / minOf(last.radius, next.radius)
        val minTravel = maxOf(0.6, next.radius * 0.45 * minOf(1.0, dt / 33.0))
        if (travel < minTravel || travel > shortSide * dt * 0.008 || sizeRatio > 2.8) return null
        val sizeCost = (sizeRatio - 1.0) * 0.10
        val gapCost = ((dt - 40) / MAX_GAP_MS.toDouble()).coerceAtLeast(0.0) * 0.30
        val previous = link.before?.dot ?: return sizeCost + gapCost
        val scale = dt.toDouble() / (last.time - previous.time)
        val dx = (last.x - previous.x) * scale
        val dy = (last.y - previous.y) * scale
        val residual = hypot(next.x - last.x - dx, next.y - last.y - dy)
        val tolerance = 2.0 + next.radius + hypot(dx, dy) * 0.48 + shortSide * dt * 0.00010
        return if (residual <= tolerance) sizeCost + gapCost + residual / tolerance * 0.28 else null
    }

    private fun voteForPath(link: Link, votes: MutableMap<Dot, Double>) {
        if (link.count < 3 || link.dot.time - link.start.time < 42 ||
            link.dot.distanceTo(link.start) < shortSide * 0.015) return
        val path = generateSequence(link) { it.before }.map { it.dot }.toList()
        if (wicketX != null && path.none { nearWicket(it.x, it.y, 0.15) }) return
        for (dot in path) votes[dot] = maxOf(votes[dot] ?: 0.0, link.score)
    }

    private fun coherentSwing(blade: Blade, other: Blade, dt: Long): Boolean {
        val travel = blade.center.distanceTo(other.center)
        val sizeRatio = maxOf(blade.center.radius, other.center.radius) / minOf(blade.center.radius, other.center.radius)
        val turn = abs(sin(blade.axis - other.axis))
        return sizeRatio < 2.25 && travel < shortSide * dt * 0.004 &&
            (turn >= 0.20 || travel >= shortSide * 0.025)
    }

    private fun unambiguous(ranked: List<Pair<Dot, Double>>, margin: Double): Pair<Dot, Double>? {
        val best = ranked.maxByOrNull { it.second } ?: return null
        return best.takeUnless { (dot, score) -> ranked.any { (other, otherScore) ->
            score - otherScore < margin && dot.distanceTo(other) > maxOf(3.0, dot.radius + other.radius)
        } }
    }

    private fun point(dot: Dot, confidence: Double) = TrackPoint(dot.time, (dot.x / width).toFloat(),
        (dot.y / height).toFloat(), confidence.coerceIn(0.0, 1.0).toFloat())

    private fun matchesColor(pixel: Int, color: BallColor): Boolean {
        val red = pixel ushr 16 and 255
        val green = pixel ushr 8 and 255
        val blue = pixel and 255
        return when (color) {
            BallColor.RED -> red >= 46 && red - green >= 17 && red - blue >= 12 &&
                red * 4 >= green * 5 && red - green >= green - blue &&
                (blue * 2 < red || blue - green < 18)
            BallColor.WHITE -> {
                val brightest = maxOf(red, green, blue)
                val darkest = minOf(red, green, blue)
                darkest >= 95 && brightest - darkest <= brightest / 5 + 4
            }
            BallColor.PINK -> red >= 90 && blue >= 55 && red - green >= 20 &&
                red - blue >= 12 && blue - green >= 8 && blue * 5 >= red * 2
            BallColor.NEON -> green >= 100 && green - blue >= 30 && green - red >= -35 &&
                (red >= 55 || green - blue >= 70)
        }
    }

    private fun colorDelta(a: Int, b: Int): Int = maxOf(
        abs((a ushr 16 and 255) - (b ushr 16 and 255)),
        abs((a ushr 8 and 255) - (b ushr 8 and 255)),
        abs((a and 255) - (b and 255)),
    )

    private fun settle(base: Int, pixel: Int): Int =
        (settleChannel(base ushr 16 and 255, pixel ushr 16 and 255) shl 16) or
            (settleChannel(base ushr 8 and 255, pixel ushr 8 and 255) shl 8) or
            settleChannel(base and 255, pixel and 255)

    private fun settleChannel(base: Int, value: Int): Int = base + (value - base).coerceIn(-48, 48) / 16

    companion object {
        private const val MOTION_THRESHOLD = 24
        private const val MOTION_SAMPLE_MS = 12L
        private const val MOTION_BASELINE_MS = 25L
        private const val BACKGROUND_STEP_MS = 32L
        private const val MAX_GAP_MS = 125L
        private const val MAX_BLADE_GAP_MS = 140L
    }
}

/** Per-decoded-frame candidate counts; absence of candidates is not a confirmed absence of contact. */
internal data class TrackerFrameEvidence(
    val timeMs: Long, val ballCandidates: Int, val bladeCandidates: Int, val skippedReason: String?,
)
