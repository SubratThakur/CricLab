package org.netpractice.app

import kotlin.math.abs

/** Compare local luminance differences around the frame perimeter. The centre
 * is deliberately excluded so the striker and most of the swing do not vote. */
internal class MountCheck {
    private var reference: IntArray? = null
    private var streak = 0
    fun reset() { reference = null; streak = 0 }

    fun shifted(rgb: IntArray): Boolean {
        require(rgb.size == WIDTH * HEIGHT)
        val light = IntArray(rgb.size) { i ->
            val c = rgb[i]
            ((c ushr 16 and 255) + 2 * (c ushr 8 and 255) + (c and 255)) / 4
        }
        val base = reference ?: run { reference = light; return false }
        var changed = 0
        var usable = 0
        for (row in 0..3) for (column in 0..3) {
            if (row in 1..2 && column in 1..2) continue
            var textured = 0
            var lost = 0
            for (y in row*16 until row*16+14 step 2) for (x in column*12 until column*12+10 step 2) {
                val i = y * WIDTH + x
                for (other in intArrayOf(i+2,i+2*WIDTH)) {
                    val d = base[i] - base[other]
                    if (abs(d) < 16) continue
                    textured++
                    val now = light[i] - light[other]
                    if (d * now <= 0 || abs(now) < abs(d)/3) lost++
                }
            }
            if (textured < 6) continue
            usable++
            if (lost * 100 >= textured * 44) changed++
        }
        streak = if (usable >= 4 && changed * 3 >= usable * 2) streak + 1 else 0
        return streak >= 3
    }

    companion object { const val WIDTH = 48; const val HEIGHT = 64 }
}
