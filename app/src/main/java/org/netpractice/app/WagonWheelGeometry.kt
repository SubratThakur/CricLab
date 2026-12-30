package org.netpractice.app

import kotlin.math.hypot
import kotlin.math.sqrt

internal data class WheelPoint(val x: Double, val y: Double)

internal data class WheelTrace(val end: WheelPoint, val lofted: Boolean) {
    /** The visible prefix of the same path used for the final pose. */
    fun at(fraction: Double): WheelTrace {
        val t = fraction.coerceIn(0.0, 1.0)
        return copy(end = WheelPoint(end.x * t, end.y * t))
    }
}

/** All vectors start at the striker. One display unit is the outer chart radius. */
internal class WheelGeometry(val boundary: Int, private val range: Double) {
    val rope = boundary / range
    val strikerInset = rope * .13

    // Positive intersection of the shot ray with a circle centred below the striker.
    private fun reach(dy: Double, radius: Double): Double {
        val along = strikerInset * dy
        return along + sqrt(radius * radius - strikerInset * strikerInset + along * along)
    }

    fun offset(angle: Double, distance: Double, hand: BattingHand?): WheelPoint {
        val (dx, dy) = wheelOffset(angle, hand)
        val toRope = reach(dy, rope)
        val length = if (distance <= boundary || range <= boundary) {
            toRope * distance.coerceIn(0.0, boundary.toDouble()) / boundary
        } else {
            val beyond = (distance.coerceAtMost(range) - boundary) / (range - boundary)
            toRope + beyond * (reach(dy, 1.0) - toRope)
        }
        return WheelPoint(dx * length, dy * length)
    }

    fun location(dx: Double, dy: Double, hand: BattingHand?): Pair<Double, Double> {
        val length = hypot(dx, dy)
        if (length == 0.0) return 0.0 to 0.0
        val directionY = dy / length
        val toRope = reach(directionY, rope)
        val distance = if (length <= toRope || range <= boundary) {
            boundary * (length / toRope).coerceAtMost(1.0)
        } else {
            val beyond = (length - toRope) / (reach(directionY, 1.0) - toRope)
            boundary + beyond.coerceAtMost(1.0) * (range - boundary)
        }
        return angleAtOffset(dx, dy, hand) to distance
    }

    fun trace(shot: Shot, hand: BattingHand?) =
        WheelTrace(offset(shot.angle, shot.distance, hand), shot.aerial)
}

internal fun wheelReach(boundary: Int, shots: List<Shot>): Double =
    maxOf(boundary.toDouble(), shots.filter(Shot::isValid).maxOfOrNull(Shot::distance) ?: 0.0)
