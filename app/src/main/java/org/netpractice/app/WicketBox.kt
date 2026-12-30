package org.netpractice.app

/** Rectangle in upright image fractions, independent of the preview's letterboxing. */
internal data class WicketBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    init {
        require(listOf(left, top, right, bottom).all { it.isFinite() && it in 0f..1f })
        require(right - left >= MIN_WIDTH - EPSILON && bottom - top >= MIN_HEIGHT - EPSILON)
    }

    fun toWicket(): Wicket = Wicket(Pin(left, bottom), Pin(right, bottom), Pin((left + right) / 2f, top))

    /** Translate without changing size, stopping at the image edges. */
    fun move(dx: Float, dy: Float): WicketBox {
        require(dx.isFinite() && dy.isFinite())
        val x = dx.coerceIn(-left, 1f - right)
        val y = dy.coerceIn(-top, 1f - bottom)
        return WicketBox(left + x, top + y, right + x, bottom + y)
    }

    /** Move one corner to an absolute image coordinate, keeping its opposite corner fixed. */
    fun resize(corner: WicketCorner, x: Float, y: Float): WicketBox {
        require(x.isFinite() && y.isFinite())
        return when (corner) {
            WicketCorner.TOP_LEFT -> WicketBox(x.coerceIn(0f, (right - MIN_WIDTH).coerceAtLeast(0f)), y.coerceIn(0f, (bottom - MIN_HEIGHT).coerceAtLeast(0f)), right, bottom)
            WicketCorner.TOP_RIGHT -> WicketBox(left, y.coerceIn(0f, (bottom - MIN_HEIGHT).coerceAtLeast(0f)), x.coerceIn((left + MIN_WIDTH).coerceAtMost(1f), 1f), bottom)
            WicketCorner.BOTTOM_LEFT -> WicketBox(x.coerceIn(0f, (right - MIN_WIDTH).coerceAtLeast(0f)), top, right, y.coerceIn((top + MIN_HEIGHT).coerceAtMost(1f), 1f))
            WicketCorner.BOTTOM_RIGHT -> WicketBox(left, top, x.coerceIn((left + MIN_WIDTH).coerceAtMost(1f), 1f), y.coerceIn((top + MIN_HEIGHT).coerceAtMost(1f), 1f))
        }
    }

    companion object {
        private const val MIN_WIDTH = .01f
        private const val MIN_HEIGHT = .021f
        private const val EPSILON = .000001f
        fun centered() = WicketBox(.45f, .55f, .55f, .8f)
        fun fromWicket(wicket: Wicket): WicketBox {
            // Existing guides can have a slanted base and an off-centre top pin.
            // Preserve their full horizontal extent and use the higher base point.
            val left = minOf(wicket.left.x, wicket.top.x)
            val right = maxOf(wicket.right.x, wicket.top.x)
            val base = minOf(wicket.left.y, wicket.right.y)
            val bottom = maxOf(base, wicket.top.y + MIN_HEIGHT).coerceAtMost(1f)
            val top = minOf(wicket.top.y, (bottom - MIN_HEIGHT).coerceAtLeast(0f))
            // Older pin guides allow widths just below the box minimum.
            val adjustedRight = maxOf(right, left + MIN_WIDTH)
            return if (adjustedRight <= 1f) WicketBox(left, top, adjustedRight, bottom)
            else WicketBox(1f - MIN_WIDTH, top, 1f, bottom)
        }
    }
}

internal enum class WicketCorner { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }
