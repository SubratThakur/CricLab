package org.netpractice.app

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.ProgressBar
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import java.io.File
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Still-frame review uses saved pose timestamps; both image and indicators change together. */
internal fun showFrameReview(activity: Activity, clip: File, poses: List<PoseFrame>, aspect: Float) {
    val frames = motionFrames(poses, aspect).sortedBy { it.timeMs }
    if (frames.isEmpty()) return
    val density = activity.resources.displayMetrics.density
    fun dp(n: Int) = (n * density + .5f).toInt()
    val fg = Color.rgb(244, 249, 245)
    val muted = Color.rgb(171, 194, 194)
    val lime = Color.rgb(197, 250, 103)
    fun label(value: String, size: Float, color: Int = fg) = TextView(activity).apply {
        text = value; textSize = size; setTextColor(color)
    }
    val content = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(8), dp(16), dp(16))
        setBackgroundColor(Color.rgb(19, 40, 45))
    }
    val image = ImageView(activity).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        setBackgroundColor(Color.BLACK)
        contentDescription = "Selected video frame"
    }
    content.addView(image, LinearLayout.LayoutParams(-1, dp(200)))
    val status = label("Loading frame…", 14f, lime)
    content.addView(status)
    val slider = SeekBar(activity).apply {
        max = frames.lastIndex
        contentDescription = "Choose a sampled frame"
    }
    val blue = Color.rgb(104, 199, 247)
    val timeline = object : View(activity) {
        private val pen = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: android.graphics.Canvas) {
            val span = (frames.last().timeMs - frames.first().timeMs).coerceAtLeast(1L)
            fun x(f: MotionFrame) = paddingLeft + (width-paddingLeft-paddingRight) *
                ((f.timeMs-frames.first().timeMs).toFloat()/span)
            pen.color = Color.rgb(61, 84, 87)
            pen.strokeWidth = density
            canvas.drawLine(0f,height*.5f,width.toFloat(),height*.5f,pen)
            fun trace(color: Int, read: (MotionFrame) -> Int?) {
                pen.color = color
                pen.strokeWidth = density*1.6f
                var last: MotionFrame? = null
                var lastY = 0f
                for (f in frames) {
                    val value = read(f)
                    if (value == null) { last = null; continue }
                    val y = height*(.94f-.88f*value/100)
                    val prior = last
                    if (prior != null && f.timeMs-prior.timeMs <= 100)
                        canvas.drawLine(x(prior),lastY,x(f),y,pen)
                    canvas.drawCircle(x(f),y,density*1.6f,pen)
                    last = f
                    lastY = y
                }
            }
            trace(blue) { it.leftPercent }
            trace(lime) { it.swingPercent }
            pen.color = fg
            val cursor = x(frames[slider.progress])
            canvas.drawLine(cursor,0f,cursor,height.toFloat(),pen)
        }
    }
    timeline.setPadding(slider.paddingLeft,0,slider.paddingRight,0)
    timeline.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    content.addView(timeline, LinearLayout.LayoutParams(-1,dp(58)))
    content.addView(slider, LinearLayout.LayoutParams(-1,dp(48)))
    val actions = LinearLayout(activity).apply { gravity = Gravity.CENTER; orientation = LinearLayout.HORIZONTAL }
    fun stepButton(title: String, description: String, step: Int) = label(title, 15f).apply {
        gravity = Gravity.CENTER
        minHeight = dp(48)
        contentDescription = description
        isClickable = true; isFocusable = true
        setOnClickListener { slider.progress = (slider.progress + step).coerceIn(0, frames.lastIndex) }
    }
    actions.addView(stepButton("‹ Previous", "Previous sampled frame", -1), LinearLayout.LayoutParams(0, dp(48), 1f))
    val peak = frames.indexOfFirst { it.swingPercent == 100 }
    if (peak >= 0) actions.addView(stepButton("Peak", "Go to peak wrist speed", 0).apply {
        setTextColor(lime)
        setOnClickListener { slider.progress = peak }
    }, LinearLayout.LayoutParams(0, dp(48), 1f))
    actions.addView(stepButton("Next ›", "Next sampled frame", 1), LinearLayout.LayoutParams(0, dp(48), 1f))
    content.addView(actions)
    val balance = label("", 15f, blue)
    val swing = label("", 15f, lime)
    fun indicator(track: Int) = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 100
        progressTintList = android.content.res.ColorStateList.valueOf(lime)
        progressBackgroundTintList = android.content.res.ColorStateList.valueOf(track)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        visibility = View.INVISIBLE
    }
    val balanceBar = indicator(Color.rgb(69, 95, 99)).apply { progressTintList = android.content.res.ColorStateList.valueOf(blue) }
    val swingBar = indicator(Color.rgb(69, 95, 99))
    content.addView(balance)
    content.addView(balanceBar, LinearLayout.LayoutParams(-1, dp(18)))
    content.addView(swing)
    content.addView(swingBar, LinearLayout.LayoutParams(-1, dp(18)))
    content.addView(label("Blue tracks left-side hip balance between the ankles. Green shows wrist speed relative to the shoulders. Gaps mean uncertain tracking. These estimates cannot measure foot pressure or shot power.", 12f, muted).apply {
        setPadding(0, dp(8), 0, 0)
    })
    val dialog = AlertDialog.Builder(activity).setTitle("Frame review")
        .setView(ScrollView(activity).apply { addView(content) })
        .setNegativeButton("Close", null).create()
    val executor = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, LinkedBlockingQueue<Runnable>())
    val main = Handler(Looper.getMainLooper())
    var generation = 0
    var closed = false
    fun load(index: Int) {
        timeline.invalidate()
        val frame = frames[index]
        val request = ++generation
        status.text = "Loading frame ${index + 1} of ${frames.size}…"
        image.setImageDrawable(null)
        balance.text = "Hip balance · —"
        swing.text = "Wrist speed · —"
        balanceBar.visibility = View.INVISIBLE
        swingBar.visibility = View.INVISIBLE
        executor.queue.clear()
        executor.execute {
            val bitmap = try {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(clip.absolutePath)
                    retriever.getFrameAtTime(frame.timeMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
                } finally { retriever.release() }
            } catch (_: Exception) { null }
            main.post {
                if (closed || request != generation) {
                    bitmap?.recycle()
                } else if (bitmap == null) {
                    status.text = "Frame unavailable"
                } else {
                    image.setImageBitmap(bitmap)
                    status.text = String.format(Locale.US, "Frame %d of %d · %.3f s", index + 1, frames.size, frame.timeMs / 1000.0)
                    frame.leftPercent?.let { balanceBar.progress = it; balanceBar.visibility = View.VISIBLE }
                    frame.swingPercent?.let { swingBar.progress = it; swingBar.visibility = View.VISIBLE }
                    balance.text = frame.leftPercent?.let { "Hip balance · Left $it%  /  Right ${100 - it}%" } ?: "Hip balance · unavailable"
                    swing.text = frame.swingPercent?.let { "Wrist speed · $it% of window peak" } ?: "Wrist speed · unavailable"
                }
            }
        }
    }
    slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) { load(progress) }
        override fun onStartTrackingTouch(bar: SeekBar) = Unit
        override fun onStopTrackingTouch(bar: SeekBar) = Unit
    })
    dialog.setOnDismissListener { closed = true; generation++; executor.shutdownNow(); image.setImageDrawable(null) }
    dialog.show()
    load(0)
}
