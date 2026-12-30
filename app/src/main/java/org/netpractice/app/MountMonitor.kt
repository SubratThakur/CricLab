package org.netpractice.app

import android.graphics.Bitmap
import android.view.TextureView

/** Samples an upright inset of the actual preview, excluding letterbox bars. */
internal class MountMonitor(
    private val view: TextureView,
    private val holding: () -> Boolean,
    private val moved: () -> Unit,
) : Runnable {
    private val check = MountCheck()
    private val pixels = IntArray(MountCheck.WIDTH * MountCheck.HEIGHT)
    private val frame = Bitmap.createBitmap(96,144,Bitmap.Config.ARGB_8888)
    private val full = IntArray(frame.width*frame.height)
    private var stamp = Long.MIN_VALUE
    val settling get() = check.settling
    fun start() { stop(); view.post(this) }
    fun stop() { view.removeCallbacks(this); check.interrupt() }
    fun reset() { check.reset(); stamp = Long.MIN_VALUE }
    override fun run() {
        if (sample()) {
            stop()
            moved()
        } else view.postDelayed(this, check.intervalMs)
    }

    private fun sample(): Boolean {
        if (!view.isAvailable || view.width == 0 || view.height == 0) return false
        if (holding()) {
            check.interrupt()
            return false
        }
        val current = view.surfaceTexture?.timestamp ?: return false
        if (current == stamp) return false
        stamp = current
        if (try { view.getBitmap(frame) !== frame } catch (_: IllegalStateException) { true }) return false
        val area = view.imageArea()
        frame.getPixels(full,0,frame.width,0,0,frame.width,frame.height)
        for (y in 0 until MountCheck.HEIGHT) {
            val sy = ((area.top + (y+.5f)*area.height()/MountCheck.HEIGHT)*frame.height/view.height).toInt().coerceIn(0,frame.height-1)
            for (x in 0 until MountCheck.WIDTH) {
                val sx = ((area.left + (x+.5f)*area.width()/MountCheck.WIDTH)*frame.width/view.width).toInt().coerceIn(0,frame.width-1)
                pixels[y*MountCheck.WIDTH+x] = full[sy*frame.width+sx]
            }
        }
        return check.shifted(pixels, android.os.SystemClock.elapsedRealtime())
    }
}
