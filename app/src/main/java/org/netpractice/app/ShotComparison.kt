package org.netpractice.app

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.AdapterView
import android.view.View
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Compare two saved deliveries at equal offsets from their own estimated events. */
internal fun showShotComparison(activity: Activity, session: PracticeSession, index: Int) {
    val density = activity.resources.displayMetrics.density
    fun dp(n: Int) = (n * density + .5f).toInt()
    fun event(i: Int): Pair<Long, String>? {
        val analysis = session.analysis(i) ?: return null
        return when {
            analysis.contactMs != null -> analysis.contactMs to "estimated contact"
            analysis.deflectionMs != null -> analysis.deflectionMs to "possible deflection"
            analysis.technique != null -> analysis.technique.eventMs to "capture marker"
            else -> null
        }
    }
    val current = if (index in session.clips.indices && session.clips[index].isFile) event(index) else null
    val choices = session.clips.indices.filter { it != index && session.clips[it].isFile && event(it) != null }
    if (current == null || choices.isEmpty()) {
        AlertDialog.Builder(activity).setTitle("Compare deliveries")
            .setMessage(if (current == null) "This delivery has no saved video and event available for comparison."
                else "No other saved delivery in this session has an event available for comparison.")
            .setPositiveButton("Close", null).show()
        return
    }
    val body = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(8), dp(16), dp(12))
    }
    fun text(value: String) = TextView(activity).apply { this.text = value; setPadding(0, dp(4), 0, dp(4)) }
    body.addView(text("Choose a ball to compare with ball ${index + 1}"))
    val picker = Spinner(activity)
    picker.adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item,
        choices.map { "Delivery ${it + 1} · ${event(it)!!.second}" })
    body.addView(picker)
    body.addView(text("Each still is aligned to its own saved event. A capture marker or deflection is not confirmed contact."))
    val buttons = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
    val status = text("Loading stills…")
    val images = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
    fun column(title: String): Pair<TextView, ImageView> {
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val label = text(title)
        val picture = ImageView(activity).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = title
        }
        box.addView(label)
        box.addView(picture, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(220)))
        images.addView(box, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return label to picture
    }
    val (leftLabel, leftImage) = column("Delivery ${index + 1}")
    val (rightLabel, rightImage) = column("Comparison delivery")
    body.addView(buttons)
    body.addView(status)
    body.addView(images)
    val executor = Executors.newSingleThreadExecutor()
    val generation = AtomicInteger(0)
    var selectedOffset = 0L
    var leftBitmap: Bitmap? = null
    var rightBitmap: Bitmap? = null
    val dialog = AlertDialog.Builder(activity).setTitle("Compare deliveries")
        .setView(ScrollView(activity).apply { addView(body) })
        .setPositiveButton("Close", null).create()

    fun decode(file: File, timeMs: Long): Bitmap? {
        if (timeMs < 0 || !file.isFile) return null
        val reader = MediaMetadataRetriever()
        return try {
            reader.setDataSource(file.absolutePath)
            val duration = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            if (duration != null && timeMs >= duration) return null
            if (Build.VERSION.SDK_INT >= 27) {
                var width = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 480
                var height = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 480
                val rotation = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                if (rotation == 90 || rotation == 270) { val swap = width; width = height; height = swap }
                val scale = minOf(1f, 480f / maxOf(width, height, 1))
                reader.getScaledFrameAtTime(timeMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST,
                    (width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1))
            } else {
                val frame = reader.getFrameAtTime(timeMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST) ?: return null
                val scale = minOf(1f, 480f / maxOf(frame.width, frame.height))
                if (scale == 1f) frame else Bitmap.createScaledBitmap(frame,
                    (frame.width * scale).toInt().coerceAtLeast(1),
                    (frame.height * scale).toInt().coerceAtLeast(1), true).also { if (it !== frame) frame.recycle() }
            }
        } catch (_: RuntimeException) { null } finally { runCatching { reader.release() } }
    }
    fun refresh() {
        if (executor.isShutdown || activity.isDestroyed) return
        val other = choices[picker.selectedItemPosition.coerceIn(0, choices.lastIndex)]
        val otherEvent = event(other) ?: return
        val offset = selectedOffset
        val version = generation.incrementAndGet()
        leftLabel.text = "Delivery ${index + 1} · ${current.second}"
        rightLabel.text = "Delivery ${other + 1} · ${otherEvent.second}"
        rightImage.contentDescription = rightLabel.text
        status.text = "Loading stills…"
        leftImage.setImageDrawable(null); rightImage.setImageDrawable(null)
        leftBitmap?.recycle(); rightBitmap?.recycle()
        leftBitmap = null; rightBitmap = null
        executor.execute {
            if (version != generation.get()) return@execute
            val left = decode(session.clips[index], current.first + offset)
            if (version != generation.get()) { left?.recycle(); return@execute }
            val right = decode(session.clips[other], otherEvent.first + offset)
            activity.runOnUiThread {
                if (version != generation.get() || !dialog.isShowing || activity.isFinishing || activity.isDestroyed) {
                    left?.recycle(); right?.recycle()
                } else {
                    leftBitmap = left; rightBitmap = right
                    leftImage.setImageBitmap(left); rightImage.setImageBitmap(right)
                    status.text = if (left == null || right == null) "A still is unavailable at this offset for one or both deliveries."
                        else "${if (offset < 0) "250 ms before" else if (offset > 0) "250 ms after" else "At"} each saved event"
                }
            }
        }
    }
    listOf("Before" to -250L, "At event" to 0L, "After" to 250L).forEach { (label, offset) ->
        buttons.addView(Button(activity).apply {
            text = label
            setOnClickListener { selectedOffset = offset; refresh() }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }
    picker.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) { refresh() }
        override fun onNothingSelected(parent: AdapterView<*>?) = Unit
    }
    dialog.setOnDismissListener {
        picker.onItemSelectedListener = null
        generation.incrementAndGet()
        executor.shutdownNow()
        leftImage.setImageDrawable(null); rightImage.setImageDrawable(null)
        leftBitmap?.recycle(); rightBitmap?.recycle()
        leftBitmap = null; rightBitmap = null
    }
    dialog.show()
}
