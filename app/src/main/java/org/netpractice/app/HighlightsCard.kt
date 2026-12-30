package org.netpractice.app

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import java.util.Locale
import kotlin.math.roundToInt

/** Portrait broadcast card using the field and result frozen at selection. */
internal class HighlightsCard(
    private val clip: Highlight,
    private val index: Int,
    private val count: Int,
    range: Double
) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val drawing = WagonWheelDrawing()
    private val lime = Color.rgb(197, 250, 103)
    private val ink = Color.rgb(9, 23, 27)
    private val muted = Color.rgb(171, 194, 194)
    private val accent = wheelResultColor(clip.result.rayCode)
    private val shot = clip.shot?.takeIf { it.distance > 0 }
    private val geometry = WheelGeometry(clip.boundary, range)
    private val trace = shot?.let { geometry.trace(it, clip.hand) }

    fun draw(canvas: Canvas, fraction: Float) {
        fun text(value: String, y: Float, size: Float, color: Int, x: Float = 360f, bold: Boolean = true) {
            paint.color = color
            paint.textSize = size
            paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            paint.textAlign = Paint.Align.CENTER
            if (paint.measureText(value) > 648f) paint.textSize *= 648f / paint.measureText(value)
            canvas.drawText(value, x, y, paint)
        }
        canvas.drawColor(ink)
        text("CRICLABS    /    HIGHLIGHTS     $index  OF  $count", 90f, 26f, lime)
        text("Ball ${clip.ball}" + (clip.stroke?.let { "   ·   $it" } ?: ""), 175f, 52f, Color.WHITE)
        text(listOfNotNull(clip.hand?.label, "${clip.boundary} m boundary").joinToString("   ·   "),
            224f, 30f, muted, bold = false)

        val cx = 360f
        val cy = 590f
        val radius = 250f
        val strikerY = cy - (radius * geometry.strikerInset).toFloat()
        drawing.ground(canvas, cx, cy, radius, geometry, 2.7f, clip.boundary)
        val left = clip.hand == BattingHand.LEFT
        text("BEHIND", 306f, 24f, muted)
        text("STRAIGHT", 892f, 24f, muted)
        text(if (left) "LEG" else "OFF", strikerY + 9, 24f, muted, 58f)
        text(if (left) "OFF" else "LEG", strikerY + 9, 24f, muted, 662f)
        for (fielder in clip.field) {
            val (dx, dy) = geometry.offset(fielder.angle, fielder.distance, clip.hand)
            val x = cx + (dx * radius).toFloat()
            val y = strikerY + (dy * radius).toFloat()
            paint.color = Color.rgb(34, 65, 51)
            canvas.drawCircle(x, y, 10f, paint)
            paint.color = Color.rgb(169, 207, 173)
            canvas.drawCircle(x, y, 6f, paint)
        }

        val travel = 1f - (1f - fraction) * (1f - fraction)
        trace?.let {
            drawing.ray(canvas, cx, strikerY, radius, it.at(travel.toDouble()), accent, 3.8f,
                landed = fraction >= 1f)
        }
        val details = shot?.let {
            val distance = if (clip.projected) "Projected ${it.distance.roundToInt()} m" else "${it.distance.roundToInt()} m"
            "${it.flightLabel}   ·   ${cricketRegion(wheelAngle(it.angle, clip.hand))}   ·   $distance"
        } ?: "No shot path available"
        text(details, 970f, 32f, Color.WHITE, bold = false)
        text(clip.outcome.uppercase(Locale.ROOT), 1090f + (1f - travel) * 26f, 82f, accent)
        if (clip.result.code != null) text(clip.result.source, 1150f, 34f, muted, bold = false)
        paint.color = Color.rgb(38, 66, 69)
        canvas.drawRoundRect(72f, 1210f, 648f, 1217f, 4f, 4f, paint)
        paint.color = lime
        canvas.drawRoundRect(72f, 1210f, 72f + 576f * index / count, 1217f, 4f, 4f, paint)
    }
}
