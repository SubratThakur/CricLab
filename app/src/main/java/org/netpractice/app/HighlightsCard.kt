package org.netpractice.app

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import java.util.Locale
import kotlin.math.roundToInt

/** Portrait broadcast card. Use the physical field and the effective score frozen at selection. */
internal class HighlightsCard(private val clip: Highlight, private val index: Int, private val count: Int) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lime = Color.rgb(197,250,103)
    private val ink = Color.rgb(9,23,27)
    private val muted = Color.rgb(171,194,194)
    private val accent = wheelResultColor(clip.result.code)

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
        val r = 250f
        paint.color = Color.rgb(23,86,71)
        canvas.drawCircle(cx,cy,r,paint)
        paint.color = Color.rgb(29,99,79)
        for (i in 0..7) canvas.drawArc(cx-r,cy-r,cx+r,cy+r,45f*i - 11.25f,22.5f,true,paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.color = Color.rgb(168,222,185)
        canvas.drawCircle(cx,cy,r,paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(211,194,143)
        canvas.drawRoundRect(cx-10f,cy-10f,cx+10f,cy+48f,3f,3f,paint)
        val left = clip.hand == BattingHand.LEFT
        text("BEHIND", 310f, 24f, muted)
        text("STRAIGHT", 890f, 24f, muted)
        text(if (left) "LEG" else "OFF", cy+9, 24f, muted, 55f)
        text(if (left) "OFF" else "LEG", cy+9, 24f, muted, 665f)
        for (fielder in clip.field) {
            val (dx,dy) = wheelOffset(fielder.angle, clip.hand)
            val d = r * (fielder.distance / clip.boundary).toFloat()
            paint.color = lime
            canvas.drawCircle(cx + dx.toFloat()*d, cy + dy.toFloat()*d, 10f, paint)
        }
        val shot = clip.shot
        val travel = 1f - (1f-fraction)*(1f-fraction)
        if (shot != null && shot.distance > 0) {
            val (dx,dy) = wheelOffset(shot.angle, clip.hand)
            val d = r * (shot.distance / clip.boundary).coerceAtMost(1.0).toFloat() * travel
            val tx = cx + dx.toFloat()*d
            val ty = cy + dy.toFloat()*d
            paint.color = accent
            paint.strokeWidth = 8f
            canvas.drawLine(cx,cy,tx,ty,paint)
            canvas.drawCircle(tx,ty,15f,paint)
            paint.color = ink
            canvas.drawCircle(tx,ty,6f,paint)
        } else {
            // Pulse at the crease without inventing a shot direction.
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 5f
            paint.color = accent
            paint.alpha = (255f * (1f-fraction)).roundToInt()
            canvas.drawCircle(cx,cy,r*travel,paint)
            paint.style = Paint.Style.FILL
        }
        val details = if (shot == null || shot.distance <= 0) "No direction recorded"
            else "${shot.flightLabel}   ·   ${zones[wheelZone(wheelAngle(shot.angle,clip.hand))]}   ·   ${shot.distance.roundToInt()} m"
        text(details, 970f, 32f, Color.WHITE, bold = false)
        text(clip.outcome.uppercase(Locale.ROOT), 1090f + (1f-travel)*26f, 82f, accent)
        if (clip.result.code != null) text(clip.result.source, 1150f, 34f, muted, bold = false)
        paint.color = Color.rgb(38,66,69)
        canvas.drawRoundRect(72f,1210f,648f,1217f,4f,4f,paint)
        paint.color = lime
        canvas.drawRoundRect(72f,1210f,72f+576f*index/count,1217f,4f,4f,paint)
    }
}
