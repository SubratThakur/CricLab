package org.netpractice.app

fun main() {
    check(zones == listOf("Straight","Off side","Behind","Leg side"))
    for (hand in listOf(null, BattingHand.RIGHT, BattingHand.LEFT)) {
        val angles = listOf(0.0,90.0,180.0,270.0)
        val axes = listOf(0 to 1, -1 to 0, 0 to -1, 1 to 0)
        for ((i, axis) in axes.withIndex()) {
            val angle = angleAtOffset(axis.first.toDouble(),axis.second.toDouble(),hand)
            check(angle == angles[i])
            val expectedZone = if (hand == BattingHand.LEFT && i % 2 == 1) 4 - i else i
            check(wheelZone(wheelAngle(angle, hand)) == expectedZone)
        }
        for (i in 0..359) {
            val (x,y) = wheelOffset(i.toDouble(),hand)
            val roundTrip = angleAtOffset(x*45, y*45, hand)
            check(kotlin.math.abs(roundTrip - i) < .000001)
        }
        check(angleAtOffset(0.0,0.0,hand) == 0.0)
    }
    check(wheelOffset(90.0,BattingHand.RIGHT).first < 0)
    check(wheelOffset(90.0,BattingHand.LEFT).first < 0)
    check(wheelOffset(270.0,BattingHand.LEFT).first > 0)
    check(wheelZone(wheelAngle(angleAtOffset(1.0, 0.0, BattingHand.LEFT), BattingHand.LEFT)) == 1)
    check(wheelDirectionDescription(BattingHand.LEFT) == "Straight down, off right, leg left.")
    check(wheelDirectionDescription(BattingHand.RIGHT) == "Straight down, off left, leg right.")
    check(aggregateWheelHand(listOf(BattingHand.LEFT, BattingHand.LEFT)) == BattingHand.LEFT)
    check(aggregateWheelHand(listOf(BattingHand.LEFT, BattingHand.RIGHT)) == BattingHand.RIGHT)
    check(aggregateWheelHand(listOf(null)) == BattingHand.RIGHT)
    check(aggregateWheelHand(listOf(BattingHand.LEFT, BattingHand.RIGHT), BattingHand.LEFT) == BattingHand.LEFT)
    check(aggregateWheelHand(listOf(BattingHand.RIGHT), BattingHand.LEFT) == BattingHand.RIGHT)
    check(aggregateWheelAngle(270.0, BattingHand.LEFT, BattingHand.RIGHT) == 90.0)
    check(aggregateWheelAngle(270.0, BattingHand.LEFT, BattingHand.LEFT) == 270.0)
    check(aggregateWheelAngle(90.0, BattingHand.RIGHT, BattingHand.RIGHT) == 90.0)
    check(listOf(-1,0,44,45,134,135,224,225,314,315,360).map { wheelZone(it.toDouble()) } ==
        listOf(0,0,0,1,1,2,2,3,3,0,0))
    check(listOf(0.0, 45.0, 90.0, 135.0, 180.0, 225.0, 270.0, 315.0).map(::cricketRegion) == cricketRegions)
    check(cricketRegion(22.49) == "Straight" && cricketRegion(22.5) == "Cover")
    check(cricketRegion(wheelAngle(315.0, BattingHand.LEFT)) == "Cover")
    for (boundary in boundaries) for (deep in listOf(false,true)) {
        val field = practiceField(boundary,deep)
        check(field.size == 9 && validField(field,boundary))
        if (!deep) check(field.all { it.distance <= 30 })
    }
    for (from in boundaries) for (to in boundaries) {
        check(fieldForBoundary(defaultField(from), from, to) == defaultField(to))
        for (deep in listOf(false, true)) {
            check(fieldForBoundary(practiceField(from, deep), from, to) == practiceField(to, deep))
        }
    }
    val custom = listOf(FieldPosition(120.25, 37.5))
    check(fieldForBoundary(custom, 75, 85) == listOf(FieldPosition(120.25, 42.5)))
    check(fieldForBoundary(emptyList(), 75, 85).isEmpty())
    val roundedPreset = defaultField(75).map { it.copy(distance = it.distance + 1e-11) }
    check(sameField(roundedPreset, defaultField(75)))
    check(!sameField(custom, defaultField(75)))
    println("PASS: handed wheel orientation, sector edges and field presets")
}
