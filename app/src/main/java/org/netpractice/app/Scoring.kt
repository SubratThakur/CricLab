package org.netpractice.app

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

data class FieldPosition(val angle: Double, val distance: Double)

data class Shot(
    val angle: Double = 0.0,
    val distance: Double = 0.0,
    val aerial: Boolean = false,
    val wicket: Boolean = false
)

data class Scorecard(
    val runs: Int,
    val wickets: Int,
    val scoredBalls: Int,
    val totalBalls: Int,
    val fours: Int,
    val sixes: Int,
    val wides: Int = 0,
    val heightNoBalls: Int = 0
) {
    val extras get() = wides + heightNoBalls
    val legalBalls get() = totalBalls - extras
    val extraSummary get() = "Wide  $wides  ·  Height no-ball  $heightNoBalls  ·  $extras extras"
}

internal enum class BallCall(val code: String, val label: String) {
    WIDE("WD", "Wide"), HEIGHT("NBH", "Height no-ball")
}

enum class ShotRule(val reason: String) {
    REVIEWED_RUNS("Bat runs entered during review"),
    CONFIRMED_WICKET("Wicket marked during review"),
    VIRTUAL_CATCH("Aerial shot landed within 5 m of a fielder"),
    AERIAL_FIELDING("Possible catch near a fielder. Confirm a wicket manually."),
    AERIAL_BOUNDARY("Aerial shot reached the boundary"),
    GROUND_BOUNDARY("Ground shot reached the boundary"),
    FIELD_STOP("A fielder intercepted the ground shot"),
    INSIDE_BOUNDARY("Shot stayed inside the boundary")
}

data class ShotOutcome(val result: String, val rule: ShotRule) {
    val reason: String get() = rule.reason
}

internal val boundaries = setOf(55, 70, 75, 85)
// Sessions without boundary metadata predate the 75 m starting preference.
internal const val DEFAULT_BOUNDARY_METERS = 70
internal const val NEW_BOUNDARY_METERS = 75

/** Angles are degrees clockwise from the direction toward the bowler. */
fun defaultField(boundary: Int): List<FieldPosition> = listOf(
    FieldPosition(15.0, boundary * 0.65),
    FieldPosition(48.0, boundary * 0.4),
    FieldPosition(82.0, boundary * 0.45),
    FieldPosition(115.0, boundary * 0.3),
    FieldPosition(160.0, boundary * 0.8),
    FieldPosition(198.0, boundary * 0.8),
    FieldPosition(235.0, boundary * 0.55),
    FieldPosition(263.0, boundary * 0.35),
    FieldPosition(311.0, boundary * 0.5)
)

internal fun validField(field: List<FieldPosition>, boundary: Int): Boolean =
    field.size <= 9 && field.all { it.angle.isFinite() && it.distance in 0.0..boundary.toDouble() }

internal fun Shot.isValid(): Boolean = angle.isFinite() && distance.isFinite() && distance >= 0.0

internal fun normalizeAngle(angle: Double): Double {
    val degrees = angle % 360.0
    return if (degrees < 0) degrees + 360.0 else degrees
}

fun scoreShot(shot: Shot, field: List<FieldPosition>, boundary: Int): String =
    evaluateShot(shot, field, boundary).result

internal fun evaluateShot(shot: Shot, field: List<FieldPosition>, boundary: Int): ShotOutcome {
    require(boundary in boundaries && shot.isValid() && validField(field, boundary))
    if (shot.wicket) return ShotOutcome("W", ShotRule.CONFIRMED_WICKET)

    val angle = normalizeAngle(shot.angle)
    val reach = shot.distance.coerceAtMost(boundary.toDouble())
    if (shot.aerial) {
        if (shot.distance >= boundary) return ShotOutcome("6", ShotRule.AERIAL_BOUNDARY)
        val nearFielder = field.any { fielder ->
            val offset = Math.toRadians(normalizeAngle(fielder.angle) - angle)
            hypot(fielder.distance * cos(offset) - reach, fielder.distance * sin(offset)) <= 5.0
        }
        if (nearFielder) return ShotOutcome(runsInsideBoundary(reach, boundary), ShotRule.AERIAL_FIELDING)
        return ShotOutcome(runsInsideBoundary(reach, boundary), ShotRule.INSIDE_BOUNDARY)
    }

    val stop = field.mapNotNull { fielder ->
        val offset = Math.toRadians(normalizeAngle(fielder.angle) - angle)
        val along = fielder.distance * cos(offset)
        val across = abs(fielder.distance * sin(offset))
        // Approximate a fielder's reach as a 3 m circle. The first point where
        // the ground-shot path enters that circle is the interception point.
        if (along <= 0.0 || fielder.distance >= boundary || across > 3.0) return@mapNotNull null
        val intercept = (along - sqrt((9.0 - across * across).coerceAtLeast(0.0))).coerceAtLeast(0.0)
        intercept.takeIf { it <= reach && it < boundary }
    }.minOrNull()
    if (stop != null) return ShotOutcome(runsInsideBoundary(stop, boundary), ShotRule.FIELD_STOP)
    if (shot.distance >= boundary) return ShotOutcome("4", ShotRule.GROUND_BOUNDARY)
    return ShotOutcome(runsInsideBoundary(reach, boundary), ShotRule.INSIDE_BOUNDARY)
}

private fun runsInsideBoundary(distance: Double, boundary: Int): String = when {
    distance < 10.0 -> "0"
    distance < 0.4 * boundary -> "1"
    distance < 0.7 * boundary -> "2"
    else -> "3"
}
