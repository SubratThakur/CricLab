package org.netpractice.app

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.TextureView
import java.util.concurrent.Executors
import android.os.SystemClock

/** Samples the displayed preview independently of camera recording. */
internal class StanceMonitor(
    private val preview: TextureView,
    private val onStatus: (String) -> Unit,
    private val onReady: (timeNanos: Long, observed: Boolean, displayed: Boolean) -> Unit,
    private val onFailure: (String) -> Unit,
    private var wicket: Wicket?,
    private val onSwing: ((Long, Long) -> Unit)? = null,
) : Runnable {
    private val size = MoveNet.SIZE
    private val sampleSize = size * 2
    private val frame = Bitmap.createBitmap(sampleSize, sampleSize, Bitmap.Config.ARGB_8888)
    private val pixels = IntArray(sampleSize * sampleSize)
    private val rgb = ByteArray(size * size * 3)
    private var matcher = StanceMatcher(detectSwing = onSwing != null)
    // The camera encoder stays independent. Never queue another pose while one is in flight.
    private val intervalMs = if (onSwing == null) 250L else 63L
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "CricLabs stance") }
    private val assets = preview.context.assets
    private var engine: MoveNet? = null // Owned by worker.
    private var busy = false
    private var hint: String? = null
    private var repeated = 0
    private var ready = false
    private var lastMessage = ""
    private var closed = false
    private var lastFrame = Long.MIN_VALUE
    private var lastObservation: Long? = null
    private var lastReadyNanos: Long? = null

    private var reframing = false
    fun framing(active: Boolean, value: Wicket?) {
        reframing = active
        align(value)
    }

    private var changedAt = 0L
    fun align(value: Wicket?) {
        if (closed) return
        changedAt = System.nanoTime()
        wicket = value
        matcher = StanceMatcher(detectSwing = onSwing != null)
        lastObservation = null
        lastReadyNanos = null
        ready = false
        onReady(changedAt, false, false)
    }

    fun start() {
        if (closed) return
        main.post(this)
    }

    fun close() {
        if (closed) return
        closed = true
        main.removeCallbacks(this)
        frame.recycle()
        // Cleanup is queued after an in-flight inference. Never recycle its arrays early.
        worker.execute {
            try {
                engine?.close()
            } finally {
                engine = null
                pixels.fill(0)
                rgb.fill(0)
            }
        }
        worker.shutdown()
    }

    private fun report(text: String) {
        if (closed || text == lastMessage) return
        lastMessage = text
        onStatus(text)
    }

    override fun run() {
        if (closed) return
        main.postDelayed(this, intervalMs)
        val now = System.nanoTime()
        val observation = lastObservation
        if (ready && observation != null && now - observation > MAX_AGE_NANOS) {
            ready = false
            onReady(now, false, false)
            report("Waiting for live camera")
        }
        if (busy || reframing) return
        val width = preview.width
        val height = preview.height
        val stamp = preview.surfaceTexture?.timestamp
        if (width <= 0 || height <= 0 || stamp == null || stamp == lastFrame || !preview.isAvailable) return
        val area = preview.imageArea()
        if (area.width() < 1 || area.height() < 1) return
        val window = batterWindow(area.left,area.top,area.width(),area.height(),wicket)
        val captureNanos = frameTime(stamp,System.nanoTime(),SystemClock.elapsedRealtimeNanos())
        if (captureNanos <= (lastObservation ?: 0L)) return
        val captured = try {
            preview.getBitmap(frame) === frame
        } catch (_: IllegalStateException) {
            false
        }
        if (!captured) return
        lastFrame = stamp
        frame.getPixels(pixels, 0, sampleSize, 0, 0, sampleSize, sampleSize)
        busy = true
        worker.execute { infer(captureNanos, width, height, window, area) }
    }

    private fun infer(captureNanos: Long, width: Int, height: Int, window: BatterWindow, area: android.graphics.RectF) {
        try {
            val brightness = sample(width, height, window, area)
            val model = engine ?: MoveNet(assets).also { engine = it }
            val pose = PoseFrame(captureNanos / NANOS_PER_MS, model.infer(rgb))
            val advice = framingHint(pose, brightness)
            main.post { observation(captureNanos, pose, advice) }
        } catch (error: Exception) {
            android.util.Log.w("NetPractice", "Live pose inference failed", error)
            main.post { fail() }
        } catch (error: LinkageError) {
            android.util.Log.w("NetPractice", "Live pose runtime unavailable", error)
            main.post { fail() }
        }
    }

    private fun fail() {
        if (closed) return
        close()
        onFailure("On-device pose detection unavailable. Mark balls manually.")
    }

    private fun observation(captureNanos: Long, pose: PoseFrame, advice: String?) {
        if (closed) return
        busy = false
        if (reframing || captureNanos <= changedAt || System.nanoTime() - captureNanos > MAX_AGE_NANOS) return
        val previous = lastObservation
        lastObservation = captureNanos
        val observed = matcher.update(pose, pose.timeMs)
        if (observed) lastReadyNanos = captureNanos
        // Bridge brief glove occlusion for the human-bowler indicator only. Do not
        // extend the actual stance gate used to authorize a delivery.
        ready = observed || (onSwing != null && !matcher.swung &&
            lastReadyNanos?.let { captureNanos - it <= 250 * NANOS_PER_MS } == true)
        onReady(captureNanos, observed, ready)
        if (matcher.swung) {
            lastReadyNanos?.let { release ->
                val before = maxOf(previous ?: release, release)
                val estimate = before + (captureNanos - before) / 2
                onSwing?.invoke(release, estimate)
            }
            lastReadyNanos = null
        }
        repeated = if (hint == advice) repeated+1 else 1
        hint = advice
        report(when {
            ready -> "Stance ready"
            advice != null && repeated >= 4 && !matcher.swung -> advice
            matcher.learned -> "Return to your batting stance"
            else -> "Hold your batting stance · full body in view"
        })
    }

    private fun sample(width: Int, height: Int, window: BatterWindow, area: android.graphics.RectF): Int {
        rgb.fill(0)
        var light = 0
        var count = 0
        for (y in 0 until size) {
            val py = window.y + (y+.5f)*window.size/size
            if (py < area.top || py >= area.bottom) continue
            val row = (py*sampleSize/height).toInt().coerceIn(0,sampleSize-1)*sampleSize
            for (x in 0 until size) {
                val px = window.x + (x+.5f)*window.size/size
                if (px < area.left || px >= area.right) continue
                val pixel = pixels[row+(px*sampleSize/width).toInt().coerceIn(0,sampleSize-1)]
                val target = (y*size+x)*3
                rgb[target] = (pixel ushr 16).toByte()
                rgb[target+1] = (pixel ushr 8).toByte()
                rgb[target+2] = pixel.toByte()
                light += ((pixel ushr 16 and 255) + 2*(pixel ushr 8 and 255) + (pixel and 255))/4
                count++
            }
        }
        return light / count.coerceAtLeast(1)
    }

    private companion object {
        const val MAX_AGE_NANOS = 750 * NANOS_PER_MS
    }
}
