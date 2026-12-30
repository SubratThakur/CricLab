package org.netpractice.app

import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** The saved observations describe the original video, independently of any scoring edits. */
internal data class TechniqueReport(
    val stroke: String?,
    val evidence: String,
    val posture: String?,
    val footwork: String?,
    val transfer: String?,
    val swing: String?,
    val feedback: String,
    val drill: String,
    val eventMs: Long,
    val poseFrames: Int,
    val needsRefresh: Boolean = false,
    val posePattern: String? = null,
    val strokeMotion: StrokeMotion? = null
) {
    val displayStroke: String get() = stroke ?: posePattern?.let { "Possible $it (pose estimate)" }
        ?: "Shot unclassified"
}

private enum class Stroke(val label: String, val evidence: String) {
    BLOCK("Possible defensive block", "Compact blade motion and a low ball with a short estimated roll."),
    STRAIGHT("Possible straight drive", "The blade rose after contact and the estimated low ball path was close to straight."),
    ANGLED("Possible angled drive", "The blade rose after contact and the low ball moved visibly to one side."),
    LOFT("Possible lofted drive", "The visible blade and outgoing ball both rose on a forward shot."),
    SWEEP("Possible sweep", "A low contact point, bent knees and a sideways bat path matched a sweep."),
    SQUARE("Possible cut or pull", "The bat moved across the picture and the ball went square.")
}

private data class Recognition(val stroke: Stroke?, val evidence: String)

private data class BallMotion(val contact: TrackPoint, val contactHeight: Float, val rise: Float, val lateral: Float)

/** Measure the same early outgoing segment as the trajectory fit, in wicket heights. */
private fun ballMotion(
    ball: List<TrackPoint>, event: Long, wicket: Wicket, aspect: Float, reviewedContact: Boolean
): BallMotion? {
    if (aspect !in .025f..40f) return null
    val ordered = ball.filter { it.timeMs >= event && it.timeMs - event <= 250 }
        .sortedBy { it.timeMs }.distinctBy { it.timeMs }
    val tolerance = if (reviewedContact) 40L else 0L
    val first = ordered.firstOrNull()?.takeIf { it.timeMs - event <= tolerance } ?: return null
    val path = mutableListOf<TrackPoint>()
    for (point in ordered) {
        val previous = path.lastOrNull()
        if (point.confidence !in .40f..1f || point.x !in 0f..1f || point.y !in 0f..1f ||
            previous != null && point.timeMs - previous.timeMs > 85) break
        path.add(point)
    }
    if (path.size < 4 || path.last().timeMs - event < 85) return null
    val baseX = (wicket.left.x + wicket.right.x) / 2
    val baseY = (wicket.left.y + wicket.right.y) / 2
    val upX = (wicket.top.x - baseX) * aspect
    val upY = wicket.top.y - baseY
    val scaleSquared = upX * upX + upY * upY
    fun height(p: TrackPoint) = ((p.x - baseX) * aspect * upX + (p.y - baseY) * upY) / scaleSquared
    // Image-left is positive on the wagon wheel.
    fun lateral(p: TrackPoint) = ((p.x - baseX) * aspect * upY - (p.y - baseY) * upX) / scaleSquared
    val last = path.last()
    return BallMotion(first, height(first), height(last) - height(first), lateral(last) - lateral(first))
}

/**
 * Broad stroke families only. These are inspectable heuristics, not probabilities.
 * Use the original outgoing track and the blade's follow-through together. A manual
 * score, silent marker or person moving near the wicket cannot establish a stroke.
 */
private fun recognize(
    analysis: ClipAnalysis, wicket: Wicket?, swing: SwingMetrics?, knee: Float?, aspect: Float, reviewedContact: Boolean
): Recognition {
    fun unknown(reason: String) = Recognition(null, reason)
    if (wicket == null) return unknown("Ball and bat paths need a wicket scale. Batting clips can be recorded without it.")
    val shot = analysis.shot
    val event = analysis.contactMs
    if (event == null || event < 0 || shot == null || !shot.isValid() || shot.wicket ||
        analysis.confidence !in .65f..1f) return unknown("The contact or outgoing ball track was unclear.")
    val motion = ballMotion(analysis.ball, event, wicket, aspect, reviewedContact)
        ?: return unknown("Too few clear, consecutive ball positions followed contact.")
    val ball = motion.contact
    val wicketHeight = (wicket.left.y + wicket.right.y) / 2 - wicket.top.y
    val nearBlade = analysis.bat.any {
        it.timeMs >= 0 && abs(it.timeMs - event) <= 65 && it.confidence in .50f..1f &&
            it.x in 0f..1f && it.y in 0f..1f &&
            hypot((it.x - ball.x) * aspect, it.y - ball.y) <= .65f * wicketHeight
    }
    if (!nearBlade) return unknown("The blade was unclear where the ball passed at contact.")
    val rise = swing?.rise
    val across = swing?.across?.let(::abs)
    if (rise == null || across == null) return unknown("Too little of the bat was visible after contact.")
    val signedAngle = normalizeAngle(shot.angle + 180) - 180
    val angle = abs(signedAngle)
    if (shot.aerial && motion.rise < .24f || !shot.aerial && motion.rise > .16f ||
        angle >= 24 && abs(motion.lateral) >= .15f && signedAngle * motion.lateral < 0)
        return unknown("The visible ball path and estimated direction or elevation disagreed.")
    val stroke = when {
        angle > 90 -> null
        !shot.aerial && shot.distance < 10 && motion.contactHeight in -.15f..1f &&
            abs(motion.lateral) < .65f && swing.path < .90f && across < .38f && abs(rise) < .38f -> Stroke.BLOCK
        angle >= 52 && abs(motion.lateral) >= .22f && across >= .45f && across > abs(rise) * 1.25f -> when {
            motion.contactHeight in -.1f.. .55f && knee != null && knee >= 55 -> Stroke.SWEEP
            motion.contactHeight >= .65f -> Stroke.SQUARE
            else -> null
        }
        angle <= 42 && rise >= .30f && rise >= across * .8f && shot.distance >= 10 -> when {
            shot.aerial -> Stroke.LOFT
            angle <= 15 -> Stroke.STRAIGHT
            angle >= 24 && abs(motion.lateral) >= .15f -> Stroke.ANGLED
            else -> null
        }
        else -> null
    }
    return if (stroke == null) unknown("The ball and bat paths did not clearly identify a stroke.")
        else Recognition(stroke, stroke.evidence)
}

private fun decimal(value: Float) = String.format(Locale.US, "%.2f", value)
private fun side(value: Float) = if (value < 0) "left" else "right"

private fun describeHipShift(shift: Float?): String? = shift?.let {
    val move = if (abs(it) < .05f) "Little visible sideways hip movement"
        else "Hips moved ${decimal(abs(it))} torso lengths to the image ${side(it)}"
    "$move relative to the feet. Foot pressure requires a separate measurement."
}

private const val HIP_SHIFT_COACHING_PREFIX = "Your hips shifted to the "

internal fun coachingPoseFrames(poses: List<PoseFrame>): List<PoseFrame> {
    val sampled = ArrayList<PoseFrame>()
    for (pose in poses) {
        if (sampled.isEmpty() || pose.timeMs - sampled.last().timeMs >= 60) sampled.add(pose)
    }
    return sampled
}

/** Refresh the displayed hip observation from retained detections without opening the video. */
internal fun ClipAnalysis.techniqueForReview(): TechniqueReport? {
    val saved = technique ?: return null
    val metrics = frameAspect?.let { aspect ->
        measureTechnique(coachingPoseFrames(poses), emptyList(), saved.eventMs, aspect)
    } ?: TechniqueMetrics()
    val coaching = if (saved.feedback.startsWith(HIP_SHIFT_COACHING_PREFIX)) {
        val stroke = Stroke.entries.firstOrNull { it.label == saved.stroke }
        coach(metrics, stroke, null)
    } else null
    return saved.copy(
        transfer = describeHipShift(metrics.hipShift),
        feedback = coaching?.first ?: saved.feedback,
        drill = coaching?.second ?: saved.drill,
    )
}

private fun describeSwing(motion: SwingMetrics, units: String): String {
    val direction = when {
        motion.across == null || motion.rise == null -> "Follow-through unclear."
        abs(motion.across) > abs(motion.rise) * 1.25f -> "Follow-through moved to the ${side(motion.across)} of the picture."
        motion.rise > .15f -> "Follow-through rose."
        motion.rise < -.15f -> "Follow-through fell."
        else -> "Little net movement after the selected frame."
    }
    return "Visible blade path ${decimal(motion.path)} $units. $direction"
}

/** One observation and one repeatable exercise. Never treat missing evidence as a defect. */
private fun coach(m: TechniqueMetrics, stroke: Stroke?, swing: SwingMetrics?): Pair<String, String> {
    val step = listOfNotNull(m.leftStep, m.rightStep).maxOrNull()
    return when {
        stroke == Stroke.SWEEP ->
            "The visible blade path crossed the picture near a low ball. Replay the contact region to compare your head and the ball." to
                "Rehearse three slow sweeps and pause at the contact point each time."
        m.hipShift != null && abs(m.hipShift) >= .35f ->
            "$HIP_SHIFT_COACHING_PREFIX${side(m.hipShift)} of the picture relative to your feet between the stance and selected frame. Check the replay for balance." to
                "Repeat the movement slowly and compare your stance and selected frame in the replay."
        m.torsoLean != null && m.torsoLean >= 28 ->
            "Your torso tilted ${m.torsoLean.roundToInt()}° from vertical in the picture near the selected frame. Check the replay for changes in head position." to
                "Replay at quarter speed, then compare your stance and selected frame."
        step != null && step >= .75f ->
            "The larger visible ankle displacement was ${decimal(step)} torso lengths between the stance and selected frame. Check the replay for foot movement." to
                "Repeat the movement slowly with both feet visible and compare the replay."
        stroke == Stroke.BLOCK ->
            "The visible blade path was short near the selected frame. Replay the ball path to see where it went." to
                "Repeat the movement slowly and compare the visible blade paths."
        stroke == Stroke.LOFT ->
            "The blade and ball both rose. Compare this flight with your intended target." to
                "Alternate a grounded drive and a lofted drive, then compare the two follow-throughs."
        stroke == Stroke.SQUARE ->
            "Your bat moved across the frame. Check the height of the ball as the blade passed it." to
                "Rehearse a slow cross-bat swing and pause at the height of the delivery."
        stroke == Stroke.STRAIGHT || stroke == Stroke.ANGLED ->
            "The blade rose after the selected frame and the estimated ball path stayed low. Compare the replay with your intended target." to
                "Pick a target in the net and compare the first few frames of three drives."
        m.leftStep != null && m.rightStep != null ->
            "Compare the two ankle positions between the stance and selected frame. Movement toward the camera can look small." to
                "Repeat the same delivery three times and compare where your feet finish."
        m.torsoLean != null || m.kneeFlexion != null ->
            "Your posture was visible near the selected frame. Check how it changed from your ready stance." to
                "Hold your stance briefly before each delivery and keep both feet in view."
        swing != null ->
            "The blade was visible for part of the swing. The view was too limited to assess your full movement." to
                "Keep your whole body and the bat in frame through the finish."
        else ->
            "There was too little clear movement to suggest a technique change." to
                "Use a steady, well-lit view of one batter, from head to feet, with space for the full swing."
    }
}

internal fun analyzeTechnique(
    poses: List<PoseFrame>, analysis: ClipAnalysis, wicket: Wicket?, markerMs: Long, aspectRatio: Float = 1f,
    reviewPoses: List<PoseFrame> = poses, reviewedContact: Boolean = false
): TechniqueReport {
    val contact = analysis.contactMs?.takeIf { it >= 0 }
    val event = contact ?: analysis.deflectionMs ?: markerMs.coerceAtLeast(0)
    val m = measureTechnique(poses, analysis.bat, event, aspectRatio)
    val calibrated = wicket?.let {
        val scale = (it.left.y + it.right.y) / 2 - it.top.y
        measureSwing(analysis.bat, event, aspectRatio, scale)
    }
    val bodyScaled = m.swingPath?.let { SwingMetrics(it, m.swingRise, m.swingAcross) }
    val recognition = recognize(analysis, wicket, calibrated, m.kneeFlexion, aspectRatio, reviewedContact)
    // This model describes the visible pose sequence around the selected frame;
    // it does not establish ball contact or corroborate the track-based stroke.
    val strokeMotion = if (analysis.deflectionMs == null) measureStrokeMotion(poses, event, aspectRatio, contact != null) else null
    val posePattern = if (recognition.stroke == null && analysis.deflectionMs == null)
        predictStroke(poses, event, aspectRatio)?.takeIf {
            contact != null || supportsMarkerLabel(poses, event, aspectRatio, it, strokeMotion)
        } ?: if (contact == null) netStroke(reviewPoses, event, aspectRatio) else null
    else null
    val timing = when {
        reviewedContact -> "Reviewed contact"
        contact != null -> "Estimated contact"
        else -> "Capture marker only"
    }
    val evidence = "$timing · ${event} ms. ${recognition.evidence} All movements are 2D estimates."
    val posture = listOfNotNull(
        m.torsoLean?.let { "Torso ${it.roundToInt()}° from vertical" },
        m.kneeFlexion?.let { "Knee bend ${it.roundToInt()}°" }
    ).joinToString(" · ").ifEmpty { null }
    val footwork = listOfNotNull(
        m.leftStep?.let { "Left ankle ${decimal(it)}" },
        m.rightStep?.let { "Right ankle ${decimal(it)}" }
    ).joinToString(" · ").takeIf { it.isNotEmpty() }?.let { "$it torso lengths from stance." }
    val transfer = describeHipShift(m.hipShift)
    val swing = calibrated?.let { describeSwing(it, "wicket heights") }
        ?: bodyScaled?.let { describeSwing(it, "torso lengths") }
    val (feedback, drill) = coach(m, recognition.stroke, calibrated ?: bodyScaled)
    if (analysis.deflectionMs != null) {
        return TechniqueReport(null, "Deflection · $event ms. " + analysis.reason, posture, footwork, transfer,
            swing, "Check which object the ball touched first. One view can hide a gap between the bat and pad.",
            "Replay the deflection at slow speed before marking a result.", event, m.usableFrames)
    }
    if (recognition.stroke == null && posePattern == null && contact == null && crossesTorso(poses, event, aspectRatio)) {
        return TechniqueReport("Possible cross-bat movement", evidence, posture, footwork, transfer,
            swing, "The hands appear to cross the torso above the hips. Check the bat angle in slow motion. Contact and shot type remain unconfirmed.",
            "Compare the glove height on three similar deliveries. Keep the full bat visible in the replay.",
            event, m.usableFrames, strokeMotion = strokeMotion)
    }
    return TechniqueReport(recognition.stroke?.label, evidence, posture, footwork, transfer,
        swing, feedback, drill, event, m.usableFrames, posePattern = posePattern, strokeMotion = strokeMotion)
}
