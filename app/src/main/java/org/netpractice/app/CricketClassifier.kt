package org.netpractice.app

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot

private const val JOINT_COUNT = 17
private const val FEATURE_COUNT = JOINT_COUNT * 2
private const val MIN_TORSO_CONFIDENCE = .18f
private const val MIN_JOINT_CONFIDENCE = .15f
private const val MIN_TORSO_LENGTH = .05
private const val MIN_FRAMES = 3
private const val MIN_MOTION_TIME_MS = 100L
private const val MIN_WRIST_TRAVEL = .20
private val strokeWindow = -150L..450L

private val cricketClassifier by lazy {
    CricketPoseClassifier(
        CricketWeights.labels, CricketWeights.w1, CricketWeights.b1,
        CricketWeights.w2, CricketWeights.b2, CricketWeights.threshold,
    )
}

/** Predicts a stroke family from visible pose samples near the estimated contact or capture marker. */
internal fun predictStroke(poses: List<PoseFrame>, event: Long, aspect: Float): String? =
    cricketClassifier.predict(poses, event, aspect)

internal class CricketPoseClassifier(
    private val labels: List<String>,
    private val hiddenWeights: FloatArray,
    private val hiddenBias: FloatArray,
    private val outputWeights: FloatArray,
    private val outputBias: FloatArray,
    private val threshold: Float,
) {
    init {
        require(hiddenBias.isNotEmpty() && hiddenWeights.size == FEATURE_COUNT * hiddenBias.size)
        require(labels.size >= 2 && outputBias.size == labels.size && outputWeights.size == hiddenBias.size * labels.size)
        require(threshold in 0f..1f)
        require(listOf(hiddenWeights, hiddenBias, outputWeights, outputBias).all { layer -> layer.all { it.isFinite() } })
    }

    fun predict(poses: List<PoseFrame>, event: Long, aspect: Float): String? {
        if (event < 0 || aspect !in .025f..40f) return null
        val usable = poses.asSequence()
            .filter { it.timeMs >= 0 && it.timeMs - event in strokeWindow }
            .mapNotNull { frame -> cricketPoseFeatures(frame, aspect)?.let { TimedCricketPose(frame.timeMs, it) } }
            .distinctBy { it.timeMs }
            .toList()
        if (usable.size < MIN_FRAMES || !hasWristMotion(usable)) return null

        val sums = DoubleArray(labels.size)
        for ((_, features) in usable) {
            val hidden = denseLayer(features.input, hiddenWeights, hiddenBias)
            for (index in hidden.indices) hidden[index] = maxOf(0.0, hidden[index])
            val logits = denseLayer(hidden, outputWeights, outputBias)
            val largestLogit = logits.max()
            val exponentials = DoubleArray(logits.size) { exp(logits[it] - largestLogit) }
            val total = exponentials.sum()
            for (index in sums.indices) sums[index] += exponentials[index] / total
        }
        val winner = sums.indices.maxBy { sums[it] }
        if (sums.indices.any { it != winner && sums[it] == sums[winner] }) return null
        return labels[winner].takeIf { sums[winner] / usable.size >= threshold }
    }
}

private data class TimedCricketPose(val timeMs: Long, val features: CricketPoseFeatures)

/** Screen out static poses before using a classifier trained on strokes. */
private fun hasWristMotion(poses: List<TimedCricketPose>): Boolean {
    for ((index, first) in poses.withIndex()) {
        for (otherIndex in index + 1 until poses.size) {
            val second = poses[otherIndex]
            if (abs(second.timeMs - first.timeMs) < MIN_MOTION_TIME_MS) continue
            val a = first.features
            val b = second.features
            val travel = hypot(b.wristX - a.wristX, b.wristY - a.wristY)
            if (travel >= MIN_WRIST_TRAVEL * (a.torsoLength + b.torsoLength) / 2) return true
        }
    }
    return false
}

/** Each output row has one weight per input, followed separately by the row's bias. */
private fun denseLayer(input: DoubleArray, weights: FloatArray, bias: FloatArray): DoubleArray =
    DoubleArray(bias.size) { row ->
        val start = row * input.size
        var value = bias[row].toDouble()
        for (column in input.indices) value += weights[start + column] * input[column]
        value
    }

/** Model inputs plus the unscaled wrist midpoint relative to the hips. */
internal data class CricketPoseFeatures(
    val input: DoubleArray, val wristX: Double, val wristY: Double, val torsoLength: Double,
)

/** COCO x/y pairs in image-height units, centered at the hips and scaled by torso length. */
internal fun cricketPoseFeatures(
    frame: PoseFrame, aspect: Float, allowDistantSwing: Boolean = false
): CricketPoseFeatures? {
    val joints = frame.joints
    if (joints.size != JOINT_COUNT || aspect !in .025f..40f) return null
    val leftShoulder = joints[5]
    val rightShoulder = joints[6]
    val leftHip = joints[11]
    val rightHip = joints[12]
    if (!leftShoulder.visible(MIN_TORSO_CONFIDENCE) || !rightShoulder.visible(MIN_TORSO_CONFIDENCE) ||
        !leftHip.visible(MIN_TORSO_CONFIDENCE) || !rightHip.visible(MIN_TORSO_CONFIDENCE) ||
        !joints[9].visible(MIN_JOINT_CONFIDENCE) || !joints[10].visible(MIN_JOINT_CONFIDENCE)) return null

    val hipX = (leftHip.x.toDouble() + rightHip.x) * aspect / 2
    val hipY = (leftHip.y.toDouble() + rightHip.y) / 2
    val shoulderX = (leftShoulder.x.toDouble() + rightShoulder.x) * aspect / 2
    val shoulderY = (leftShoulder.y.toDouble() + rightShoulder.y) / 2
    val torso = hypot(shoulderX - hipX, shoulderY - hipY)
    // Keep the trained model's original input gate. Only the temporal swing
    // estimator can opt into distant subjects with reliable body landmarks.
    if (torso < MIN_TORSO_LENGTH && (!allowDistantSwing || torso < .035 ||
            listOf(5, 6, 11, 12).any { joints[it].confidence < .25f })) return null

    val features = DoubleArray(FEATURE_COUNT)
    for ((index, joint) in joints.withIndex()) {
        if (!joint.visible(MIN_JOINT_CONFIDENCE)) continue
        features[index * 2] = ((joint.x.toDouble() * aspect - hipX) / torso).coerceIn(-4.0, 4.0)
        features[index * 2 + 1] = ((joint.y - hipY) / torso).coerceIn(-4.0, 4.0)
    }
    val wristX = (joints[9].x.toDouble() + joints[10].x) * aspect / 2 - hipX
    val wristY = (joints[9].y.toDouble() + joints[10].y) / 2 - hipY
    return CricketPoseFeatures(features, wristX, wristY, torso)
}

private fun Joint.visible(minimumConfidence: Float): Boolean =
    confidence in minimumConfidence..1f && x in 0f..1f && y in 0f..1f

/** A marker may fall between balls. A held finish or a slow reset can resemble
 * a stroke in still images, so require rapid travel through the marker.
 */
// A single jump between players can resemble a scoop. Require both hands
// to stay observable before, at and after an unconfirmed marker for that label.
internal fun supportsMarkerLabel(
    poses: List<PoseFrame>, event: Long, aspect: Float, label: String, motion: StrokeMotion?
): Boolean = if (label == "scoop") motion?.atContact == false else hasMarkerSwing(poses, event, aspect, label)

internal fun hasMarkerSwing(poses: List<PoseFrame>, event: Long, aspect: Float, label: String): Boolean {
    val hands = poses.mapNotNull { frame ->
        val t = frame.timeMs - event
        if (frame.timeMs < 0 || t !in -250L..250L) return@mapNotNull null
        val f = cricketPoseFeatures(frame, aspect) ?: return@mapNotNull null
        Triple(t, f.wristX / f.torsoLength, f.wristY / f.torsoLength)
    }
    return hands.any { (start, x, y) ->
        start <= 30 && hands.any { (end, nextX, nextY) ->
            end >= -30 && end - start in 60..250 && hypot(nextX - x, nextY - y) >= 1.0 &&
                // Returning to guard can be just as fast as a cut. Look for a high
                // start and a crossing of the hip centre in either handedness.
                (label != "cut or pull" ||
                    (y <= -.8 && nextY >= y - .1 && x * nextX < 0 && abs(nextX - x) >= .65))
        }
    }
}

/** Hand position relative to the hips before, during and after the event. */
internal data class StrokeMotion(val atContact: Boolean, val positions: List<Float>) {
    init {
        require(positions.size == 6 && positions.all { it in -4f..4f })
    }
}

internal fun measureStrokeMotion(
    poses: List<PoseFrame>, event: Long, aspect: Float, atContact: Boolean
): StrokeMotion? {
    if (event < 0 || aspect !in .025f..40f) return null
    val samples = poses.asSequence()
        .filter { it.timeMs >= 0 && it.timeMs - event in -205L..205L }
        .mapNotNull { frame ->
            val f = cricketPoseFeatures(frame, aspect) ?: return@mapNotNull null
            val a = frame.joints[9]
            val b = frame.joints[10]
            if (a.confidence + b.confidence < .42f ||
                hypot((a.x - b.x).toDouble() * aspect, (a.y - b.y).toDouble()) > f.torsoLength) {
                return@mapNotNull null
            }
            TimedCricketPose(frame.timeMs - event, f)
        }.distinctBy { it.timeMs }.toList()
    val anchors = listOf(-130L, 0L, 130L).map { anchor ->
        samples.minByOrNull { abs(it.timeMs - anchor) }
            ?.takeIf { abs(it.timeMs - anchor) <= 65 } ?: return null
    }
    if (anchors.zipWithNext().any { (a, b) -> b.timeMs - a.timeMs !in 45L..195L }) return null
    val scales = anchors.map { it.features.torsoLength }
    if (scales.max() > scales.min() * 1.5) return null
    if (!atContact && !hasMarkerSwing(poses, event, aspect, "")) return null
    val points = anchors.map { (_, f) -> f.wristX / f.torsoLength to f.wristY / f.torsoLength }
    if (points.any { (x, y) -> x !in -4.0..4.0 || y !in -4.0..4.0 }) return null
    val travel = points.zipWithNext().sumOf { (a, b) -> hypot(b.first - a.first, b.second - a.second) }
    if (travel < .35) return null
    return StrokeMotion(atContact, points.flatMap { (x, y) -> listOf(x.toFloat(), y.toFloat()) })
}

/** Conservative marker-only fallback. Require multiple observations of both preparation
 * and finish. Neither a single high glove nor an isolated step is a shot. */
internal fun netStroke(poses: List<PoseFrame>, event: Long, aspect: Float): String? {
    if (event < 0 || aspect !in .025f..40f) return null
    val frames = poses.filter { it.timeMs >= 0 && it.timeMs-event in -1150..750 }
        .distinctBy { it.timeMs }.sortedBy { it.timeMs }
    val guards = frames.filter { it.timeMs-event in -1150..-350 }
    val held = frames.filter { it.timeMs-event in -180..550 }.filter { reach ->
        if (guards.count { forwardStride(it,reach,aspect) } < 2) return@filter false
        val j = reach.joints
        (j[9].y+j[10].y) >= (j[5].y+j[6].y)
    }
    // A later outlier or follow-through must not erase an already visible hold.
    if (held.size >= 3 && held.last().timeMs-held.first().timeMs >= 180 &&
        held.first().timeMs-event <= 250) return "defensive block"

    val path = frames.mapNotNull { frame ->
        val f = cricketPoseFeatures(frame,aspect) ?: return@mapNotNull null
        val j = frame.joints
        if (j[9].confidence+j[10].confidence < .42f ||
            hypot((j[9].x-j[10].x)*aspect,j[9].y-j[10].y) > f.torsoLength) return@mapNotNull null
        TimedCricketPose(frame.timeMs-event,f)
    }
    val low = path.filter { it.timeMs in -650..-80 && abs(it.features.wristY) < .35*it.features.torsoLength }
    if (low.size < 3) return null
    val last = low.last().features
    val high = path.filter { (time,f) ->
        time in -150..500 && time-low.last().timeMs in 60..650 &&
            f.torsoLength/last.torsoLength in .75..1.85 &&
            f.wristY < -.55*f.torsoLength && abs(f.wristX) > .62*f.torsoLength
    }
    if (high.size >= 2 && high.last().timeMs-high.first().timeMs >= 50 &&
        high.all { it.features.wristX*high.first().features.wristX > 0 } &&
        path.any { (time,f) -> time in high.first().timeMs..650 && f.wristY < -.95*f.torsoLength })
        return "cut or pull"
    return null
}
