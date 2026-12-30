package org.netpractice.app

import android.content.res.AssetManager

/** Owned by the wicket worker. It never competes for a second camera stream. */
internal class WicketPose(private val assets: AssetManager) {
    private var engine: MoveNet? = null
    private var unavailable = false

    fun infer(pixels: IntArray, width: Int, height: Int): List<Joint>? {
        if (unavailable) return null
        return try {
            val model = engine ?: MoveNet(assets).also { engine = it }
            val size = MoveNet.SIZE
            val side = maxOf(width, height)
            val rgb = ByteArray(size * size * 3)
            // Keep the tile at its original aspect and pad symmetrically with black.
            for (y in 0 until size) {
                val sy = ((2*y + 1)*side - (side-height)*size)
                if (sy !in 0 until 2*size*height) continue
                val row = sy / (2*size) * width
                for (x in 0 until size) {
                    val sx = ((2*x + 1)*side - (side-width)*size)
                    if (sx !in 0 until 2*size*width) continue
                    val pixel = pixels[row + sx / (2*size)]
                    val dst = (y*size + x)*3
                    rgb[dst] = (pixel ushr 16).toByte()
                    rgb[dst+1] = (pixel ushr 8).toByte()
                    rgb[dst+2] = pixel.toByte()
                }
            }
            model.infer(rgb)
        } catch (_: Exception) {
            unavailable = true
            null
        } catch (_: LinkageError) {
            unavailable = true
            null
        }
    }

    fun release() {
        val model = engine ?: return
        engine = null
        model.close()
    }
}
