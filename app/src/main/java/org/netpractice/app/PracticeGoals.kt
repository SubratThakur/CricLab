package org.netpractice.app

/** Attempts are fixed by the saved target, never by a prediction or the eventual label. */
internal data class DrillSet(val target: String, val balls: List<Int>, val labelled: Int, val matched: Int) {
    val summary get() = "$target  ·  ${balls.size}/12 played  ·  $matched matched  ·  ${balls.size-labelled} to label"
}

internal fun drillSets(targets: List<String?>, labels: List<String?>): List<DrillSet> {
    require(targets.size == labels.size)
    val sets = mutableListOf<DrillSet>()
    var start = 0
    while (start < targets.size) {
        val target = targets[start]
        var end = start + 1
        while (end < targets.size && targets[end] == target && end-start < 12) end++
        if (target in calibrationShots && target != null) {
            val range = (start until end).toList()
            sets.add(DrillSet(target,range,range.count { labels[it] != null },range.count { labels[it] == target }))
        }
        start = end
    }
    return sets
}

internal fun PracticeSession.practiceSets(): List<DrillSet> {
    val dir = clips.firstOrNull()?.parentFile ?: return emptyList()
    if (guest || dir.verificationMode || clips.none { it.drillTarget != null }) return emptyList()
    val labels = dir.shotLabels()
    return drillSets(clips.map { it.drillTarget }, clips.map { labels[it.name] })
}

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

internal fun practiceField(boundary: Int, deep: Boolean): List<FieldPosition> =
    defaultField(boundary).mapIndexed { i, point ->
        point.copy(distance = minOf(boundary * (if (deep && i%2 == 0) .92 else .47), if (deep) 100.0 else 30.0))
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
