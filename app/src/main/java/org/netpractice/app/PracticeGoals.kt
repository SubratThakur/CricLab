package org.netpractice.app

// Persist physical bowler-end angles. Normalize only when comparing semantic sides
// across different batting hands; individual wheels show the physical field.
internal fun wheelAngle(angle: Double, hand: BattingHand?) =
    normalizeAngle(if (hand == BattingHand.LEFT) -angle else angle)

internal fun wheelOffset(angle: Double, hand: BattingHand?): Pair<Double, Double> {
    val a = Math.toRadians(normalizeAngle(angle))
    return -kotlin.math.sin(a) to kotlin.math.cos(a)
}

internal fun angleAtOffset(dx: Double, dy: Double, hand: BattingHand?) =
    if (dx == 0.0 && dy == 0.0) 0.0
    else normalizeAngle(Math.toDegrees(kotlin.math.atan2(-dx, dy)))

internal val zones = listOf("Straight", "Off side", "Behind", "Leg side")
internal fun wheelZone(angle: Double) = (normalizeAngle(angle + 45) / 90).toInt() % zones.size

// Eight equal regions are relative to the batter, after converting physical angles with wheelAngle.
internal val cricketRegions = listOf("Straight", "Cover", "Point", "Third", "Behind", "Fine leg", "Square leg", "Midwicket")
internal fun cricketRegion(angle: Double): String = cricketRegions[((normalizeAngle(angle + 22.5) / 45).toInt()) % 8]

internal fun practiceField(boundary: Int, deep: Boolean): List<FieldPosition> =
    defaultField(boundary).mapIndexed { i, point ->
        point.copy(distance = minOf(boundary * (if (deep && i%2 == 0) .92 else .47), if (deep) 100.0 else 30.0))
    }

internal fun sameField(first: List<FieldPosition>, second: List<FieldPosition>): Boolean =
    first.size == second.size && first.indices.all { index ->
        val a = first[index]
        val b = second[index]
        a.angle == b.angle && kotlin.math.abs(a.distance - b.distance) < 1e-9
    }

internal fun fieldForBoundary(field: List<FieldPosition>, from: Int, to: Int): List<FieldPosition> = when {
    from == to -> field
    sameField(field, defaultField(from)) -> defaultField(to)
    sameField(field, practiceField(from, deep = false)) -> practiceField(to, deep = false)
    sameField(field, practiceField(from, deep = true)) -> practiceField(to, deep = true)
    else -> field.map { it.copy(distance = (it.distance * to / from).coerceAtMost(to.toDouble())) }
}

internal fun wheelDirectionDescription(hand: BattingHand?) =
    if (hand == BattingHand.LEFT) "Straight down, off right, leg left."
    else "Straight down, off left, leg right."

// Combined wheels align equivalent off/leg sides, in the selected display hand.
internal fun aggregateWheelHand(hands: List<BattingHand?>, preference: BattingHand = BattingHand.RIGHT): BattingHand {
    val known = hands.map { it ?: BattingHand.RIGHT }.distinct()
    return known.singleOrNull() ?: preference
}

internal fun aggregateWheelAngle(angle: Double, sourceHand: BattingHand?, displayHand: BattingHand) =
    wheelAngle(wheelAngle(angle, sourceHand), displayHand)

internal enum class WheelGroup(val title: String, val spoken: String, val results: Set<String>) {
    DOT("0", "Dot balls", setOf("0")),
    RUNS("1–3", "One to three runs", setOf("1", "2", "3")),
    FOUR("4", "Fours", setOf("4")),
    SIX("6", "Sixes", setOf("6")),
    WICKET("W", "Wickets", setOf("W"));

    fun toggled(current: WheelGroup?) = if (current == this) null else this
}

internal fun WheelGroup?.includes(result: String?) = this == null || result in results
