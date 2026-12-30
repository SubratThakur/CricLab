package org.netpractice.app

import kotlin.math.abs

/** Compare perimeter detail only. A displaced but still moving scene is not a new mount. */
internal class MountCheck {
    private var reference: IntArray? = null
    private var candidate: IntArray? = null
    private var since = 0L
    private var last = 0L
    private var samples = 0

    val settling get() = candidate != null
    // A subsecond burst only while the perimeter is changing. On a stationary
    // camera the relatively expensive preview readback stays at five Hz.
    val intervalMs get() = if (settling) 85L else 200L

    fun reset() {
        reference = null
        interrupt()
    }

    // A delivery interrupts the decision, never the original reference.
    fun interrupt() {
        candidate = null
        samples = 0
    }

    fun shifted(rgb: IntArray, nowMs: Long): Boolean {
        require(rgb.size == WIDTH * HEIGHT)
        val light = IntArray(rgb.size) { i ->
            val c = rgb[i]
            ((c ushr 16 and 255) + 2 * (c ushr 8 and 255) + (c and 255)) / 4
        }
        if (nowMs <= last || nowMs - last > 500) interrupt()
        last = nowMs
        val base = reference
        if (base == null) {
            if (textured(light)) reference = light
            return false
        }
        if (matches(base, light, 2, 3) || !textured(light)) {
            interrupt()
            return false
        }
        val proposed = candidate
        if (proposed == null || !matches(proposed, light, 1, 1)) {
            candidate = light
            samples = 1
            since = nowMs
            return false
        }
        samples++
        return samples >= 9 && nowMs - since >= 650L
    }

    // One common offset must explain detail across the frame. Allow a few percent
    // of handheld drift in either direction, without following a continuous pan.
    private fun matches(base: IntArray, current: IntArray, rx: Int, ry: Int): Boolean {
        // Try zero displacement first on a tripod.
        for (y in 0..2*ry) for (x in 0..2*rx) {
            val dy = if (y%2 == 0) y/2 else -(y+1)/2
            val dx = if (x%2 == 0) x/2 else -(x+1)/2
            var usable = 0
            var same = 0
            for (origin in blocks) {
                val score = block(base,current,origin,dy*WIDTH+dx)
                if (score >= 0) {
                    usable++
                    if (score >= 56) same++
                }
            }
            if (usable >= 4 && same * 3 > usable) return true
        }
        return false
    }

    private fun textured(frame: IntArray) =
        blocks.count { block(frame,frame,it,0) >= 0 } >= 4

    private fun block(base: IntArray, current: IntArray, origin: Int, offset: Int): Int {
        var edges = 0
        var retained = 0
        for (row in 0..6 step 2) for (column in 0..4 step 2) {
            val i = origin + row*WIDTH + column
            for (step in steps) {
                val contrast = base[i] - base[i+step]
                if (abs(contrast) < 16) continue
                edges++
                val now = current[i+offset] - current[i+offset+step]
                if (contrast*now > 0 && abs(now)*3 >= abs(contrast)) retained++
            }
        }
        return if (edges < 6) -1 else retained*100/edges
    }

    companion object {
        const val WIDTH = 48
        const val HEIGHT = 64
        private val steps = intArrayOf(2,2*WIDTH)
        // Leave a search margin inside the thumbnail, even for the four corners.
        private val blocks = (0..15).filterNot { it%4 in 1..2 && it/4 in 1..2 }.map {
            (it/4*16+3)*WIDTH + it%4*12+2
        }.toIntArray()
    }
}

internal class DeliveryProtection {
    private var until = Long.MIN_VALUE
    fun protect(nowMs: Long) { until = maxOf(until, nowMs + 4500L) }
    fun active(nowMs: Long, clipBusy: Boolean) = clipBusy || nowMs < until
}
