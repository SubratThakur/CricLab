package org.netpractice.app

import java.io.File
import java.io.IOException
import kotlin.math.abs

/** Image fractions in the upright video frame. Coordinates are independent of preview letterboxing. */
internal data class Pin(val x: Float, val y: Float)
internal data class Wicket(val left: Pin, val right: Pin, val top: Pin) {
    init {
        require(listOf(left, right, top).all { it.x in 0f..1f && it.y in 0f..1f })
        val width = right.x - left.x
        require(width >= .009f && abs(right.y - left.y) <= width * .65f)
        require(top.y < minOf(left.y, right.y) - .02f)
        require(abs(top.x - (left.x + right.x) / 2f) < width)
    }
    fun encode() = listOf(left, right, top).joinToString(" ") { "${it.x} ${it.y}" }
}

/** A remount changes the guide from that instant onward. Earlier clips retain their original guide. */
internal object WicketHistory {
    fun read(dir: File, at: Long = Long.MAX_VALUE): Wicket? {
        val file = File(dir, "wicket.txt")
        if (!file.isFile) return null
        return try {
            file.useLines { lines ->
                var current: Wicket? = null
                lines.forEach { line ->
                    val fields = line.split(' ')
                    val time = fields.firstOrNull()?.toLongOrNull() ?: return@forEach
                    if (time > at) return@forEach
                    if (fields.size == 2 && fields[1] == "clear") current = null
                    if (fields.size != 7) return@forEach
                    fun point(i: Int) = Pin(fields[i].toFloat(), fields[i + 1].toFloat())
                    try { current = Wicket(point(1), point(3), point(5)) } catch (_: IllegalArgumentException) { }
                }
                current
            }
        } catch (_: IOException) { null }
    }

    fun save(dir: File, wicket: Wicket?, at: Long = System.currentTimeMillis()) {
        val file = File(dir, "wicket.txt")
        val temp = File(dir, "wicket.txt.new")
        try {
            temp.writeText((if (file.isFile) file.readText() else "") + "$at ${wicket?.encode() ?: "clear"}\n")
            if (!temp.renameTo(file)) throw IOException("Could not publish wicket reference")
        } finally {
            temp.delete()
        }
    }
}
