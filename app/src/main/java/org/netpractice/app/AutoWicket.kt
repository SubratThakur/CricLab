package org.netpractice.app

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.Executors
import kotlin.math.roundToInt

internal interface WicketLens {
    val framingLimit: Float
    val freeformCrop: Boolean
    fun frameWicket(crop: FramingCrop, result: (FramingCrop?) -> Unit)
}

/** One foreground camera lifetime. Only the UI thread touches the preview and controls. */
internal class AutoWicket(
    private val screen: CaptureScreen,
    private val camera: WicketLens,
    private val mayZoom: () -> Boolean,
    private val onZoom: (Boolean) -> Unit,
    private val save: (Wicket, Long) -> Boolean,
    private val log: (String) -> Unit
) {
    private val view = screen.preview
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val pose = WicketPose(view.context.assets)
    private var revision = 0
    private var closed = false
    private var search = FramingSearch(false)
    private var freshFrames = 0
    private var crop = FramingCrop.FULL
    private var previousStamp = Long.MIN_VALUE
    var adjusting = false
        private set

    fun close() {
        if (closed) return
        cancel()
        closed = true
        // Drain a pending sample before releasing its bitmap and interpreter.
        worker.shutdown()
    }

    fun cancel() {
        if (closed) return
        revision++
        handler.removeCallbacksAndMessages(null)
        worker.execute { pose.release() }
    }

    fun start(resetZoom: Boolean = false) {
        if (closed || adjusting) return
        cancel()
        search = FramingSearch(resetZoom && crop != FramingCrop.FULL && camera.framingLimit > 1f)
        scan()
    }

    /** A manual guide is already saved. Reproject it when the camera confirms a new crop. */
    fun fitManual(wicket: Wicket) {
        if (closed || adjusting || !mayZoom()) return
        cancel()
        val area = view.imageArea()
        if (area.width() < 1 || area.height() < 1) return
        val aspect = area.width() / area.height()
        val from = crop
        stable(WicketWindow.FULL) { visible ->
            val batter = visible?.batter?.takeIf { it.near(wicket, aspect) }
            val sight = WicketSight(WicketObservation(wicket, batter, aspect, false), batter, aspect)
            applyFit(sight, manual = wicket) { actual ->
                if (actual != null) from.map(wicket, actual)?.let { save(it, System.currentTimeMillis()) }
                cancel()
            }
        }
    }

    private fun scan() {
        if (closed) return
        if (!mayZoom()) return scheduleScan(200L)
        freshFrames = 0
        stable(search.window) { sight ->
            if (!mayZoom()) return@stable scheduleScan(200L)
            when (search.observe(sight, freshFrames)) {
                FramingSearch.Decision.WAIT -> scheduleScan(100L)
                FramingSearch.Decision.NEXT -> scheduleScan(search.delayMs)
                FramingSearch.Decision.FIT -> {
                    if (sight?.batter != null) log("Batter aligned")
                    fit(checkNotNull(sight))
                }
                FramingSearch.Decision.WIDEN -> {
                    // A confirmed move may have placed the striker outside the old crop.
                    // Reacquire from the full view once. Never hunt on a blocked preview.
                    log("Searching wider view")
                    zoom(FramingCrop.FULL) {
                        search = FramingSearch(false)
                        scan()
                    }
                }
            }
        }
    }

    private fun scheduleScan(delayMs: Long) {
        handler.postDelayed(::scan, delayMs)
    }

    private fun applyFit(sight: WicketSight, manual: Wicket? = null, retry: Boolean = true,
                         after: (FramingCrop?) -> Unit) {
        val limit = camera.framingLimit
        val freeform = camera.freeformCrop
        val target = WicketFraming.crop(sight, crop, limit, freeform)
        if (target == crop || !mayZoom() || limit <= 1f) return after(null)
        // Do not trade a manually marked guide for a crop that cannot represent it.
        if (manual != null && crop.map(manual, target) == null) return after(null)
        zoom(target) { actual ->
            if (actual == null && retry && (freeform != camera.freeformCrop || limit != camera.framingLimit))
                applyFit(sight, manual, retry = false, after = after)
            else after(actual)
        }
    }

    private fun fit(sight: WicketSight) {
        val before = crop
        val wicket = sight.measuredWicket
        applyFit(sight) { actual ->
            when {
                actual != null && actual != before -> {
                    // Verify the guide in the settled image because the physical lens can change.
                    val mapped = wicket?.let { before.map(it, actual) }
                    findGuide(mapped, WicketWindow.FULL)
                }
                wicket != null && mayZoom() -> {
                    save(wicket, System.currentTimeMillis())
                    cancel()
                }
                sight.batter != null && mayZoom() -> findGuide(null, WicketWindow.FULL)
                else -> scheduleScan(200L)
            }
        }
    }

    private fun findGuide(mapped: Wicket?, window: WicketWindow) {
        if (!mayZoom()) return cancel()
        stable(window) { fresh ->
            if (!mayZoom()) return@stable cancel()
            val found = fresh?.measuredWicket
            val guide = found?.takeIf { mapped == null || WicketFraming.agreesAfterCrop(mapped, it) }
            if (guide != null) {
                save(guide, System.currentTimeMillis())
                cancel()
            } else if (window == WicketWindow.FULL) {
                findGuide(mapped, WicketWindow.CENTER)
            } else {
                // Keep the confirmed view when the batter hides the guide.
                cancel()
            }
        }
    }

    private fun zoom(target: FramingCrop, after: (FramingCrop?) -> Unit) {
        val token = revision
        adjusting = true
        onZoom(true)
        camera.frameWicket(target) { actual ->
            if (actual != null) crop = actual
            if (closed) return@frameWicket
            log(if (actual != null) "Camera zoom ${actual.zoom}" else "Camera crop unavailable")
            // This callback must finish even when the current search has been cancelled.
            view.postDelayed({
                if (!closed) {
                    adjusting = false
                    onZoom(false)
                    if (token == revision) after(actual)
                }
            }, if (actual != null) 140L else 0L)
        }
    }

    /** Use at most three distinct frames, so one missed observation cannot end a scan. */
    private fun stable(window: WicketWindow, result: (WicketSight?) -> Unit) {
        val start = SystemClock.uptimeMillis()
        sample(window) { first ->
            // Count inference time toward the sample spacing instead of sleeping after it.
            handler.postAtTime({
                val secondStart = SystemClock.uptimeMillis()
                sample(window) { second ->
                    val match = second?.let { first?.stableWith(it) }
                    // One more frame cannot establish agreement if both observations are absent.
                    if (match != null || (first == null && second == null)) result(match)
                    else handler.postAtTime({
                        sample(window) { third ->
                            result(third?.let { second?.stableWith(it) ?: first?.stableWith(it) })
                        }
                    }, secondStart + SAMPLE_INTERVAL_MS)
                }
            }, start + SAMPLE_INTERVAL_MS)
        }
    }

    private fun sample(window: WicketWindow, result: (WicketSight?) -> Unit) {
        val stamp = view.surfaceTexture?.timestamp
        if (!view.isAvailable || stamp == null || previousStamp == stamp || view.width < 1 || view.height < 1)
            return result(null)
        val area = view.imageArea()
        if (area.width() < 1 || area.height() < 1) return result(null)
        val tile = window.frame(area.width() / area.height())
        val longest = maxOf(area.width() * tile.width, area.height() * tile.height)
        val scale = minOf(PROCESS_SIZE / longest, MAX_SNAPSHOT_SIZE.toFloat() / maxOf(view.width, view.height))
        val width = (view.width * scale).roundToInt().coerceIn(1, MAX_SNAPSHOT_SIZE)
        val height = (view.height * scale).roundToInt().coerceIn(1, MAX_SNAPSHOT_SIZE)
        val bitmap: Bitmap = try { view.getBitmap(width, height) } catch (_: IllegalStateException) { null }
            ?: return result(null)
        previousStamp = stamp
        val image = Rect(
            (area.left * width / view.width).roundToInt(), (area.top * height / view.height).roundToInt(),
            (area.right * width / view.width).roundToInt(), (area.bottom * height / view.height).roundToInt()
        )
        if (!image.intersect(0, 0, width, height)) {
            bitmap.recycle()
            return result(null)
        }
        val x = (tile.x * image.width()).roundToInt()
        val y = (tile.y * image.height()).roundToInt()
        val w = (tile.width * image.width()).roundToInt().coerceAtMost(minOf(PROCESS_SIZE, image.width() - x))
        val h = (tile.height * image.height()).roundToInt().coerceAtMost(minOf(PROCESS_SIZE, image.height() - y))
        val token = revision
        worker.execute {
            var processed = false
            val found = try {
                val pixels = IntArray(w * h)
                bitmap.getPixels(pixels, 0, w, image.left + x, image.top + y, w, h)
                WicketFraming.sight(pixels, w, h, x, y, image.width(), image.height()) { pose.infer(pixels, w, h) }
                    .also { processed = true }
            } catch (_: RuntimeException) {
                null
            } finally {
                bitmap.recycle()
            }
            handler.post {
                if (!closed && revision == token) {
                    if (processed) freshFrames++
                    result(found)
                }
            }
        }
    }

    private companion object {
        const val PROCESS_SIZE = 640
        const val MAX_SNAPSHOT_SIZE = 1152
        const val SAMPLE_INTERVAL_MS = 65L
    }
}
