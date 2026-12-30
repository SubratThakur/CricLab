package org.netpractice.app

import kotlin.math.abs

fun main() {
    fun near(a: Float, b: Float) = check(abs(a - b) < .00001f) { "$a != $b" }
    val box = WicketBox.centered()
    val guide = box.toWicket()
    check(WicketBox.fromWicket(guide) == box)
    val moved = box.move(-3f, 3f)
    near(moved.left, 0f)
    near(moved.bottom, 1f)
    near(moved.right - moved.left, box.right - box.left)
    near(moved.bottom - moved.top, box.bottom - box.top)
    val a = box.resize(WicketCorner.TOP_LEFT, -1f, -1f)
    near(a.left, 0f); near(a.top, 0f); near(a.right, box.right); near(a.bottom, box.bottom)
    val b = box.resize(WicketCorner.TOP_RIGHT, 2f, 2f)
    near(b.right, 1f); near(b.bottom, box.bottom); near(b.top, box.bottom - .021f)
    val c = box.resize(WicketCorner.BOTTOM_LEFT, 2f, 2f)
    near(c.left, box.right - .01f); near(c.bottom, 1f)
    val d = box.resize(WicketCorner.BOTTOM_RIGHT, -1f, -1f)
    near(d.right, box.left + .01f); near(d.bottom, box.top + .021f)
    listOf(a, b, c, d, moved).forEach { it.toWicket() }
    val narrow = Wicket(Pin(.98f, .021f), Pin(.989f, .021f), Pin(.984f, 0f))
    WicketBox.fromWicket(narrow).toWicket()
    // Translation can introduce one-ulp size differences at either edge.
    val minimum = WicketBox(.5f, .5f, .51f, .521f)
    for (edge in listOf(minimum.move(-1f, -1f), minimum.move(1f, 1f))) {
        for (corner in WicketCorner.entries) {
            val resized = edge.resize(corner, .5f, .5f)
            check(resized.left >= 0f && resized.top >= 0f && resized.right <= 1f && resized.bottom <= 1f)
            resized.toWicket()
        }
    }
    check(runCatching { box.move(Float.NaN, 0f) }.isFailure)
    check(runCatching { box.resize(WicketCorner.TOP_LEFT, Float.POSITIVE_INFINITY, 0f) }.isFailure)
    println("PASS: wicket box conversion, translation, resizing and bounds")
}
