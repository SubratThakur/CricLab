package org.netpractice.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.Image
import java.io.Closeable
import kotlin.math.roundToInt

/** Reuse one complete I420 frame. No display surfaces or screen contents enter this path. */
internal class HighlightsPixels : Closeable {
    private val bitmap = Bitmap.createBitmap(REEL_W, REEL_H, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap)
    private val rgb = IntArray(REEL_W * REEL_H)
    private val yuv = arrayOf(ByteArray(rgb.size), ByteArray(rgb.size/4), ByteArray(rgb.size/4))

    fun video(image: Image, rotation: Int) {
        val crop = image.cropRect
        val swap = rotation == 90 || rotation == 270
        val width = if (swap) crop.height() else crop.width()
        val height = if (swap) crop.width() else crop.height()
        val scale = minOf(REEL_W.toDouble()/width, REEL_H.toDouble()/height)
        val drawW = (width * scale / 2).roundToInt() * 2
        val drawH = (height * scale / 2).roundToInt() * 2
        require(drawW > 0 && drawH > 0)
        for (channel in 0..2) {
            val plane = image.planes[channel]
            val src = plane.buffer
            val step = if (channel == 0) 1 else 2
            val dst = yuv[channel]
            val stride = REEL_W / step
            val w = drawW / step
            val h = drawH / step
            val start = ((REEL_H - drawH) / 2 / step) * stride + (REEL_W - drawW) / 2 / step
            if (drawW < REEL_W || drawH < REEL_H) dst.fill(if (channel == 0) 16 else -128)
            val col = plane.pixelStride
            val row = plane.rowStride
            val origin = src.position() + crop.top / step * row + crop.left / step * col
            // Offsets in source-plane bytes for a clockwise rotation and centred aspect fit.
            val right = (crop.width() / step - 1) * col
            val bottom = (crop.height() / step - 1) * row
            val base = origin + when (rotation) { 90 -> bottom; 180 -> right + bottom; 270 -> right; else -> 0 }
            val dx = when (rotation) { 90 -> -row; 180 -> -col; 270 -> row; else -> col }
            val dy = when (rotation) { 90 -> col; 180 -> -row; 270 -> -col; else -> row }
            val columns = IntArray(w) { it * (width / step) / w * dx }
            for (y in 0 until h) {
                val at = base + (y * (height / step) / h) * dy
                val out = start + y * stride
                for (x in 0 until w) dst[out + x] = src.get(at + columns[x])
            }
        }
    }

    fun card(card: HighlightsCard, frame: Int) {
        if (frame > HIGHLIGHT_FPS) return // the final pose holds
        card.draw(canvas, frame.toFloat()/HIGHLIGHT_FPS)
        bitmap.getPixels(rgb, 0, REEL_W, 0, 0, REEL_W, REEL_H)
        val luma = yuv[0]
        val cb = yuv[1]
        val cr = yuv[2]
        var uv = 0
        for (y in 0 until REEL_H) {
            for (x in 0 until REEL_W) {
                val i = y * REEL_W + x
                val pixel = rgb[i]
                val r = pixel shr 16 and 255
                val g = pixel shr 8 and 255
                val b = pixel and 255
                luma[i] = (((66*r + 129*g + 25*b + 128) shr 8) + 16).toByte()
                if ((x or y) and 1 == 0) {
                    cb[uv] = (((-38*r - 74*g + 112*b + 128) shr 8) + 128).toByte()
                    cr[uv++] = (((112*r - 94*g - 18*b + 128) shr 8) + 128).toByte()
                }
            }
        }
    }

    fun write(image: Image) {
        require(image.width == REEL_W && image.height == REEL_H)
        for (channel in 0..2) {
            val plane = image.planes[channel]
            val src = yuv[channel]
            val dst = plane.buffer
            val stride = plane.rowStride
            val step = plane.pixelStride
            val w = if (channel == 0) REEL_W else REEL_W / 2
            if (step == 1 && stride == w) {
                dst.put(src)
            } else {
                val origin = dst.position()
                for (y in 0 until src.size / w) {
                    val at = origin + stride * y
                    if (step == 1) {
                        dst.position(at)
                        dst.put(src, y*w, w)
                    } else {
                        for (x in 0 until w) dst.put(at+x*step,src[y*w+x])
                    }
                }
            }
        }
    }

    override fun close() = bitmap.recycle()
}
