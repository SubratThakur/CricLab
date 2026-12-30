package org.netpractice.app

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.hypot

/** Projected observations from a fixed camera. Null means insufficient visible evidence. */
internal data class TechniqueMetrics(
    val torsoLean: Float? = null,
    val kneeFlexion: Float? = null,
    val leftStep: Float? = null,
    val rightStep: Float? = null,
    val hipShift: Float? = null,
    val swingPath: Float? = null,
    val swingRise: Float? = null,
    val swingAcross: Float? = null,
    val usableFrames: Int = 0,
)

private const val JOINT_CONFIDENCE = .40f
private const val BAT_CONFIDENCE = .50f
private const val MIN_TORSO = .025
private const val MIN_LEG_SEGMENT = .015
private const val MIN_EVIDENCE_MS = 60L
private const val EVENT_NEAR_MS = 100L
private const val BAT_MAX_GAP_MS = 140L

private data class ImagePoint(val x: Double, val y: Double) {
    operator fun minus(other: ImagePoint) = ImagePoint(x - other.x, y - other.y)
    val length get() = hypot(x, y)
}

private data class Observation<T>(val offsetMs: Long, val value: T)

private class PoseSample(frame: PoseFrame, private val aspect: Double) {
    private val joints = frame.joints
    private val leftHip = joint(11)
    private val rightHip = joint(12)
    val leftAnkle = joint(15)
    val rightAnkle = joint(16)
    private val hips = midpoint(leftHip, rightHip)
    private val shoulders = midpoint(joint(5), joint(6))
    val torso = if (shoulders != null && hips != null) (shoulders - hips)
        .takeIf { it.y <= -MIN_LEG_SEGMENT && it.length >= MIN_TORSO } else null
    val leftFlexion = flexion(leftHip, joint(13), leftAnkle)
    val rightFlexion = flexion(rightHip, joint(14), rightAnkle)
    val hipsFromFeet = frame.pelvisPosition(aspect)?.offset
    private val ankles = listOfNotNull(leftAnkle, rightAnkle).takeIf { it.size == 2 }?.sortedBy { it.x }
    val imageLeftAnkle = ankles?.first()
    val imageRightAnkle = ankles?.last()

    private fun joint(index: Int): ImagePoint? = joints[index].takeIf {
        it.confidence in JOINT_CONFIDENCE..1f && it.x in 0f..1f && it.y in 0f..1f
    }?.let { ImagePoint(it.x * aspect, it.y.toDouble()) }

    private fun flexion(hip: ImagePoint?, knee: ImagePoint?, ankle: ImagePoint?): Double? {
        if (hip == null || knee == null || ankle == null) return null
        val upper = hip - knee
        val lower = ankle - knee
        if (upper.length < MIN_LEG_SEGMENT || lower.length < MIN_LEG_SEGMENT) return null
        val cosine = (upper.x * lower.x + upper.y * lower.y) / (upper.length * lower.length)
        return 180 - Math.toDegrees(acos(cosine.coerceIn(-1.0, 1.0)))
    }
}

private fun midpoint(a: ImagePoint?, b: ImagePoint?): ImagePoint? =
    if (a != null && b != null) ImagePoint((a.x + b.x) / 2, (a.y + b.y) / 2) else null

private class PoseWindow(private val samples: List<Observation<PoseSample>>, private val atEvent: Boolean) {
    val usableFrames = samples.count { (_, pose) ->
        pose.torso != null || pose.leftFlexion != null || pose.rightFlexion != null || pose.hipsFromFeet != null
    }

    private fun <T> supported(value: (PoseSample) -> T?): List<T> {
        val observations = samples.mapNotNull { (offset, sample) -> value(sample)?.let { Observation(offset, it) } }
        if (observations.size < 3 || observations.last().offsetMs - observations.first().offsetMs < MIN_EVIDENCE_MS ||
            observations.zipWithNext().any { (a, b) -> b.offsetMs - a.offsetMs > 150 } ||
            atEvent && observations.none { abs(it.offsetMs) <= EVENT_NEAR_MS }) return emptyList()
        return observations.map { it.value }
    }

    fun measure(value: (PoseSample) -> Double?): Double? = median(supported(value))

    fun stableMeasure(value: (PoseSample) -> Double?, maxDeviation: Double): Double? {
        val values = supported(value)
        val center = median(values) ?: return null
        return center.takeIf { values.all { value -> abs(value - center) <= maxDeviation } }
    }

    fun point(maxDeviation: Double, value: (PoseSample) -> ImagePoint?): ImagePoint? {
        val points = supported(value)
        if (points.isEmpty()) return null
        val center = ImagePoint(checkNotNull(median(points.map { it.x })), checkNotNull(median(points.map { it.y })))
        return center.takeIf { points.all { point -> (point - center).length <= maxDeviation } }
    }

    fun stableFeet(maxDeviation: Double): Boolean =
        point(maxDeviation) { it.imageLeftAnkle } != null &&
            point(maxDeviation) { it.imageRightAnkle } != null
}

private fun median(values: List<Double>): Double? {
    if (values.isEmpty()) return null
    val sorted = values.sorted()
    return (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2
}

/**
 * Uses a stance window 400–950 ms before the event and a window within 160 ms of it.
 * Angles are in degrees. Distances are in projected torso lengths. Hip shift is the
 * change in pelvis position relative to the midpoint of the ankles, signed positive
 * toward image-right. It describes visible motion rather than foot pressure.
 */
internal fun measureTechnique(
    poses: List<PoseFrame>, bat: List<TrackPoint>, eventMs: Long, aspectRatio: Float,
): TechniqueMetrics {
    if (eventMs < 0 || aspectRatio !in .025f..40f) return TechniqueMetrics()
    val aspect = aspectRatio.toDouble()
    val samples = poses.asSequence().filter { it.timeMs >= 0 && it.joints.size == 17 }
        .distinctBy { it.timeMs }.sortedBy { it.timeMs }.mapNotNull { frame ->
            val offset = frame.timeMs - eventMs
            if (offset in -950L..-400L || offset in -160L..160L) Observation(offset, PoseSample(frame, aspect))
            else null
        }.toList()
    val stance = PoseWindow(samples.filter { it.offsetMs < -160 }, atEvent = false)
    val event = PoseWindow(samples.filter { it.offsetMs >= -160 }, atEvent = true)
    val scale = stance.measure { it.torso?.length }
    val eventScale = event.measure { it.torso?.length }
    val comparableScale = scale?.takeIf { eventScale == null || eventScale / it in .67..1.5 }
    val lean = event.measure { pose -> pose.torso?.let { Math.toDegrees(atan2(abs(it.x), -it.y)) } }
    val knees = listOfNotNull(event.measure { it.leftFlexion }, event.measure { it.rightFlexion })

    fun step(ankle: (PoseSample) -> ImagePoint?): Float? {
        val unit = comparableScale ?: return null
        val start = stance.point(unit * .30, ankle) ?: return null
        val end = event.point(unit * .30, ankle) ?: return null
        return ((end - start).length / unit).toFloat()
    }

    val shift = comparableScale?.takeIf { unit ->
        eventScale != null && stance.stableFeet(unit * .30) && event.stableFeet(unit * .30)
    }?.let { unit ->
        val startHip = stance.stableMeasure({ it.hipsFromFeet }, unit * .20)
        val endHip = event.stableMeasure({ it.hipsFromFeet }, unit * .20)
        if (startHip != null && endHip != null) (endHip - startHip) / unit else null
    }
    val swingScale = comparableScale ?: eventScale
    val swing = swingScale?.let { measureSwing(bat, eventMs, aspectRatio, it.toFloat()) }
    return TechniqueMetrics(
        torsoLean = lean?.toFloat(),
        kneeFlexion = knees.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
        leftStep = step { it.leftAnkle },
        rightStep = step { it.rightAnkle },
        hipShift = shift?.toFloat(),
        swingPath = swing?.path,
        swingRise = swing?.rise,
        swingAcross = swing?.across,
        usableFrames = stance.usableFrames + event.usableFrames,
    )
}

internal data class SwingMetrics(val path: Float, val rise: Float?, val across: Float?)

/** Track motion divided by the supplied reference length in frame-height units. */
internal fun measureSwing(bat: List<TrackPoint>, eventMs: Long, aspectRatio: Float, scale: Float): SwingMetrics? {
    if (eventMs < 0 || aspectRatio !in .025f..40f || scale !in .001f..41f) return null
    val aspect = aspectRatio.toDouble()
    val points = bat.asSequence().filter {
        it.timeMs >= 0 && it.confidence in BAT_CONFIDENCE..1f && it.x in 0f..1f && it.y in 0f..1f
    }.distinctBy { it.timeMs }.sortedBy { it.timeMs }.mapNotNull {
        val offset = it.timeMs - eventMs
        if (offset in -350L..350L) Observation(offset, ImagePoint(it.x * aspect, it.y.toDouble())) else null
    }.toList()
    val segments = mutableListOf<MutableList<Observation<ImagePoint>>>()
    for (point in points) {
        val previous = segments.lastOrNull()?.lastOrNull()
        val gap = previous?.let { point.offsetMs - it.offsetMs }
        // Avoid joining across occlusions or isolated jumps of the tracked blade end.
        if (previous == null || gap == null || gap > BAT_MAX_GAP_MS ||
            (point.value - previous.value).length / scale > .15 + .065 * gap) {
            segments.add(mutableListOf())
        }
        segments.last().add(point)
    }
    val segment = segments.filter { path ->
        path.size >= 3 && path.last().offsetMs - path.first().offsetMs >= MIN_EVIDENCE_MS &&
            path.any { abs(it.offsetMs) <= EVENT_NEAR_MS }
    }.minWithOrNull(compareBy<List<Observation<ImagePoint>>> { path -> path.minOf { abs(it.offsetMs) } }
        .thenByDescending { it.size }) ?: return null
    val extent = segment.maxOf { a -> segment.maxOf { b -> (b.value - a.value).length } } / scale
    if (extent < .15) return null
    val path = segment.zipWithNext().sumOf { (a, b) -> (b.value - a.value).length } / scale
    val anchor = segment.minBy { abs(it.offsetMs) }
    val after = segment.filter { it.offsetMs > maxOf(0, anchor.offsetMs) }
    val follow = after.takeIf { it.size >= 2 && it.last().offsetMs - anchor.offsetMs >= MIN_EVIDENCE_MS }
        ?.let { it.last().value - anchor.value }
    return SwingMetrics(path.toFloat(), follow?.let { (-it.y / scale).toFloat() }, follow?.let { (it.x / scale).toFloat() })
}

/** A visible hand pattern only. It cannot establish contact, ball flight or runs.
 * Average both wrists to tolerate left/right swaps when gloves overlap.
 */
internal fun crossesTorso(poses: List<PoseFrame>, event: Long, aspect: Float): Boolean {
    if (aspect !in .025f..40f || event < 0) return false
    data class Hands(val time: Long, val x: Float, val hip: Float, val scale: Float, val height: Float)
    val path = poses.distinctBy { it.timeMs }.mapNotNull { frame ->
        val t = frame.timeMs - event
        val j = frame.joints
        if (frame.timeMs < 0 || t !in -460L..360L || j.size != 17) return@mapNotNull null
        for (i in listOf(5, 6, 9, 10, 11, 12)) {
            val point = j[i]
            // Individual glove detections are weak during overlap. Require paired,
            // repeated evidence, separately from the stricter joint-angle checks.
            val min = if (i == 9 || i == 10) .15f else .24f
            if (point.confidence !in min..1f || point.x !in 0f..1f || point.y !in 0f..1f)
                return@mapNotNull null
        }
        if (j[9].confidence + j[10].confidence < .42f) return@mapNotNull null
        val hip = (j[11].x + j[12].x) * .5f
        val base = (j[11].y + j[12].y) * .5f
        val scale = base - (j[5].y + j[6].y) * .5f
        if (scale < .07f || abs(j[9].x - j[10].x) * aspect > scale ||
            abs(j[9].y - j[10].y) > scale * .65f) return@mapNotNull null
        val height = (base - (j[9].y + j[10].y) * .5f) / scale
        if (height !in .12f..1.55f) return@mapNotNull null
        Hands(t, ((j[9].x + j[10].x) * .5f - hip) * aspect / scale, hip * aspect, scale, height)
    }.sortedBy { it.time }
    return listOf(1,-1).any { sign ->
        val before = path.filter { it.time <= -60 && it.x * sign in -1.6f..-.35f }
        val after = path.filter { it.time >= 0 && it.x * sign in .35f..1.6f }
        if (before.size < 2 || after.size < 2) return@any false
        val samples = before.takeLast(2) + after.take(2)
        val unit = samples.minOf { it.scale }
        // Do not confuse raising the hands back to guard with playing across the body.
        samples[1].height >= .65f && samples[2].height <= samples[1].height + .10f &&
            samples[1].time - samples[0].time in 50..250 &&
            samples[3].time - samples[2].time in 50..250 &&
            samples[2].time - samples[1].time <= 350 &&
            samples.maxOf { it.scale } <= unit * 1.5f &&
            samples.maxOf { it.hip } - samples.minOf { it.hip } <= unit * .65f &&
            samples[2].x * sign - samples[1].x * sign >= 1f
    }
}
