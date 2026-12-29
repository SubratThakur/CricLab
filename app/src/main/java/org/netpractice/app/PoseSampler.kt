package org.netpractice.app

import android.content.res.AssetManager
import kotlin.math.roundToInt

/** Capture only small RGB windows while the decoder is running. Infer after releasing the codec. */
internal class PoseSampler(private val assets: AssetManager) {
    private data class Sample(val time: Long, val square: ByteArray)
    private val samples = ArrayList<Sample>(32)
    private var left = 0
    private var top = 0
    private var side = 0

    fun reset() = samples.clear()

    fun add(time: Long, frame: IntArray, width: Int, height: Int, wicket: Wicket?) {
        if (samples.size >= 255 || (samples.isNotEmpty() && time <= samples.last().time)) return
        if (samples.isEmpty()) {
            // A square centered just above the stumps gives shoulders, hips and feet room to move.
            val base = if (wicket != null) (wicket.left.y + wicket.right.y) * height * .5f else 0f
            val stump = if (wicket != null) base - wicket.top.y * height else 0f
            if (wicket != null && stump >= 14) {
                side = (stump * 3.85f).roundToInt().coerceIn(96,maxOf(96,maxOf(width,height)))
                left = (((wicket.left.x+wicket.right.x)*width - side)*.5f).roundToInt()
                top = (base - side*.82f).roundToInt()
            } else {
                side = maxOf(width,height)
                left = (width - side)/2
                top = (height - side)/2
            }
        }
        val rgb = ByteArray(SIZE*SIZE*3)
        for (y in 0 until SIZE) {
            val sy = top + ((2*y+1)*side)/(SIZE*2)
            if (sy !in 0 until height) continue
            for (x in 0 until SIZE) {
                val sx = left + ((2*x+1)*side)/(SIZE*2)
                if (sx !in 0 until width) continue
                val pixel = frame[sy*width+sx]
                val p = (y*SIZE+x)*3
                rgb[p] = (pixel ushr 16).toByte()
                rgb[p+1] = (pixel ushr 8).toByte()
                rgb[p+2] = pixel.toByte()
            }
        }
        samples.add(Sample(time,rgb))
    }

    fun infer(width: Int, height: Int): List<PoseFrame> {
        if (samples.isEmpty()) return emptyList()
        return MoveNet(assets).use { engine ->
            samples.mapNotNull { sample ->
                VisionQueue.checkpoint()
                val joints = engine.infer(sample.square).map { point ->
                    val x = (left + side*point.x)/width
                    val y = (top + side*point.y)/height
                    if (x !in 0f..1f || y !in 0f..1f || point.confidence !in 0f..1f) Joint(0f,0f,0f)
                    else Joint(x,y,point.confidence)
                }
                // Reject isolated phantom joints in frames without a coherent upper body.
                val torso = listOf(5,6,11,12).count { joints[it].confidence >= .35f }
                if (torso >= 2 && joints.count { it.confidence >= .35f } >= 5)
                    PoseFrame(sample.time,joints) else null
            }
        }
    }
    private companion object { const val SIZE = MoveNet.SIZE }
}
