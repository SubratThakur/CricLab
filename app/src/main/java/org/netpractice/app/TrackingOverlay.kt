package org.netpractice.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.VideoView
import kotlin.math.roundToInt

/** Draws only detections at or before the displayed playback position. */
internal class TrackingOverlay(
    context: Context,
    private val analysis: ClipAnalysis,
    private val video: VideoView
) : View(context) {
    private val density = resources.displayMetrics.density
    // COCO-17 shoulders, elbows, wrists, hips, knees and ankles.
    private val bones = intArrayOf(5,6, 5,7, 7,9, 6,8, 8,10, 5,11, 6,12, 11,12, 11,13, 13,15, 12,14, 14,16)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val refresh = object : Runnable {
        override fun run() {
            invalidate()
            postDelayed(this, 80)
        }
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isClickable = false
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        removeCallbacks(refresh)
        post(refresh)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(refresh)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (video.width <= 0 || video.height <= 0) return
        val time = try { video.currentPosition.toLong() } catch (_: IllegalStateException) { return }
        // VideoView measures itself to the video aspect ratio, so its actual bounds
        // are the letterboxed image area within the shared frame.
        val left = video.left.toFloat() - this.left
        val top = video.top.toFloat() - this.top
        // Never extend a stale pose over a missed detection or a gap in sampling.
        val pose = analysis.poses.lastOrNull { it.timeMs in (time - 120)..time }
        if (pose != null) {
            fun joint(index: Int) = pose.joints.getOrNull(index)?.takeIf {
                it.confidence in .40f..1f && it.x in 0f..1f && it.y in 0f..1f
            }
            paint.color = Color.rgb(255, 185, 108)
            paint.strokeWidth = 1.6f * density
            paint.style = Paint.Style.FILL
            for (i in bones.indices step 2) {
                val a = joint(bones[i]) ?: continue
                val b = joint(bones[i + 1]) ?: continue
                val x = left + a.x * video.width
                val y = top + a.y * video.height
                val endX = left + b.x * video.width
                val endY = top + b.y * video.height
                canvas.drawLine(x, y, endX, endY, paint)
                canvas.drawCircle(x, y, 2.3f * density, paint)
                canvas.drawCircle(endX, endY, 2.3f * density, paint)
            }
            paint.strokeWidth = 2.5f * density
        }
        fun drawTrack(points: List<TrackPoint>, color: Int) {
            val visible = points.filter {
                it.timeMs in (time - 600)..time && it.x.isFinite() && it.y.isFinite() &&
                    it.x in 0f..1f && it.y in 0f..1f
            }.sortedBy { it.timeMs }
            if (visible.isEmpty()) return
            paint.color = color
            paint.style = Paint.Style.STROKE
            val path = Path()
            visible.forEachIndexed { i, p ->
                val x = left + p.x * video.width
                val y = top + p.y * video.height
                // Do not join detections across large gaps.
                if (i == 0 || p.timeMs - visible[i - 1].timeMs > 200) path.moveTo(x, y) else path.lineTo(x, y)
            }
            canvas.drawPath(path, paint)
            val last = visible.last()
            canvas.drawCircle(left + last.x * video.width, top + last.y * video.height, 5f * density, paint)
        }
        drawTrack(analysis.ball, Color.rgb(197, 250, 103))
        drawTrack(analysis.bat, Color.rgb(102, 200, 255))
    }
}

/** Text alternative for the visual overlay and a plain-language account of its evidence. */
internal fun trackingSummary(context: Context, analysis: ClipAnalysis): View {
    val density = context.resources.displayMetrics.density
    fun dp(value: Int) = (value * density + .5f).toInt()
    val box = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(8))
    }
    fun label(value: String, color: Int, size: Float) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color)
        setPadding(0, dp(2), 0, dp(2))
    }
    val confidence = if (analysis.confidence.isFinite())
        "${(analysis.confidence.coerceIn(0f, 1f) * 100).roundToInt()}/100" else "unavailable"
    val headline = if (analysis.shot == null) "No shot estimate" else "Track fit  ·  $confidence"
    box.addView(label(headline, Color.rgb(197, 250, 103), 15f))
    box.addView(label(analysis.reason, Color.WHITE, 14f))
    val contact = analysis.contactMs?.let { " · Contact at ${it.coerceAtLeast(0)} ms" } ?: ""
    if (analysis.ball.isNotEmpty() || analysis.bat.isNotEmpty()) {
        box.addView(label("Ball frames  ·  ${analysis.ball.size}    Bat frames  ·  ${analysis.bat.size}$contact", Color.rgb(187, 206, 205), 13f))
        box.addView(label("The lime path follows the ball and the blue path follows the bat.", Color.rgb(187, 206, 205), 13f))
    }
    if (analysis.poses.isNotEmpty()) {
        box.addView(label("Orange lines connect visible joints near the marker. Open Technique for movement details.", Color.rgb(187, 206, 205), 13f))
    }
    if (analysis.shot != null) {
        box.addView(label("The fit score measures consistency with the motion model. Check the direction and simulated distance before confirming.", Color.rgb(187, 206, 205), 13f))
    }
    return box
}
