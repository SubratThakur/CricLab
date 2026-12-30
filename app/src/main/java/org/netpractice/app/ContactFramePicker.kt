package org.netpractice.app

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import java.io.File
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** Show decoded video without score, contact hints or annotation overlays. */
internal fun showContactFramePicker(
    activity: Activity, clip: File, title: String, initialMs: Long?,
    applyFrame: (Long?) -> Boolean, allowClear: Boolean = false,
) {
    val density = activity.resources.displayMetrics.density
    fun dp(value: Int) = (value * density + .5f).toInt()
    val state = TextView(activity).apply {
        text = "Loading video frames…"
        accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    val image = ImageView(activity).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        setBackgroundColor(Color.BLACK)
        contentDescription = "Selected video frame"
    }
    val slider = SeekBar(activity).apply {
        isEnabled = false
        contentDescription = "Choose a video frame"
    }
    val row = LinearLayout(activity)
    fun step(label: String, delta: Int): Button = Button(activity).apply {
        text = label
        isAllCaps = false
        isEnabled = false
        minHeight = dp(48)
        setOnClickListener { slider.progress = (slider.progress + delta).coerceIn(0, slider.max) }
        row.addView(this, LinearLayout.LayoutParams(0, dp(48), 1f))
    }
    val back = step("Previous frame", -1)
    val forward = step("Next frame", 1)
    val panel = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(8), dp(16), dp(8))
        addView(image, LinearLayout.LayoutParams(-1, dp(210)))
        addView(state)
        addView(slider, LinearLayout.LayoutParams(-1, dp(48)))
        addView(row)
    }
    val dialog = AlertDialog.Builder(activity).setTitle(title).setView(panel)
        .setPositiveButton("Use frame", null).setNegativeButton("Cancel", null).apply {
            if (allowClear) setNeutralButton("Clear mark", null)
        }.show()
    val useFrame = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
    useFrame.isEnabled = false
    val main = Handler(Looper.getMainLooper())
    val reader = ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, LinkedBlockingQueue())
    var frames = emptyList<Long>()
    var generation = 0
    var closed = false
    fun save(ms: Long?) {
        if (applyFrame(ms)) dialog.dismiss() else state.text = "Couldn’t save this frame. Try again."
    }
    dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener { save(null) }
    useFrame.setOnClickListener {
        val frame = frames.getOrNull(slider.progress) ?: return@setOnClickListener
        save((frame + 500) / 1_000)
    }
    fun loadFrame(index: Int) {
        val time = frames.getOrNull(index) ?: return
        val token = ++generation
        useFrame.isEnabled = false
        back.isEnabled = index > 0
        forward.isEnabled = index < frames.lastIndex
        image.setImageDrawable(null)
        state.text = "Loading frame ${index + 1} of ${frames.size}…"
        reader.queue.clear()
        reader.execute {
            val bitmap = runCatching {
                val metadata = MediaMetadataRetriever()
                try {
                    metadata.setDataSource(clip.absolutePath)
                    if (android.os.Build.VERSION.SDK_INT >= 27)
                        metadata.getScaledFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST, 720, 540)
                    else metadata.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST)
                } finally { metadata.release() }
            }.getOrNull()
            main.post {
                if (closed || generation != token) bitmap?.recycle()
                else if (bitmap == null) state.text = "Frame unavailable"
                else {
                    image.setImageBitmap(bitmap)
                    state.text = String.format(Locale.getDefault(), "Frame %d of %d · %.3f s",
                        index + 1, frames.size, time / 1_000_000.0)
                    useFrame.isEnabled = true
                }
            }
        }
    }
    slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(bar: SeekBar, index: Int, fromUser: Boolean) { loadFrame(index) }
        override fun onStartTrackingTouch(bar: SeekBar) = Unit
        override fun onStopTrackingTouch(bar: SeekBar) = Unit
    })
    dialog.setOnDismissListener {
        closed = true
        reader.shutdownNow()
        image.setImageDrawable(null)
    }
    reader.execute {
        val timestamps = runCatching { contactFrameTimes(clip) }.getOrDefault(emptyList())
        main.post {
            if (closed) return@post
            frames = timestamps
            if (frames.isEmpty()) {
                state.text = "Video frames unavailable"
                return@post
            }
            slider.max = frames.lastIndex
            slider.isEnabled = true
            slider.progress = initialMs?.let { ms -> frames.indices.minByOrNull { abs(frames[it] / 1000 - ms) } } ?: 0
            loadFrame(slider.progress)
        }
    }
}

private fun contactFrameTimes(clip: File): List<Long> {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(clip.absolutePath)
        val video = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
        } ?: return emptyList()
        extractor.selectTrack(video)
        val frames = mutableListOf<Long>()
        while (extractor.sampleTime >= 0 && !Thread.currentThread().isInterrupted) {
            val time = extractor.sampleTime
            if (time / 1_000 > MAX_REVIEW_CONTACT_MS) break
            frames.add(time)
            if (!extractor.advance()) break
        }
        return frames.distinct().sorted()
    } finally { extractor.release() }
}
