package org.netpractice.app

import android.content.res.AssetManager
import kotlin.math.roundToInt

/** Ordinary capture defers inference. An explicit full pass streams each frame through one
 * interpreter, retaining joint coordinates rather than a clip-sized stack of RGB images. */
internal class PoseSampler(private val assets: AssetManager) {
    private data class Sample(val time: Long, val square: ByteArray)
    private val samples = ArrayList<Sample>(32)
    private var left = 0
    private var top = 0
    private var side = 0
    private var engine: MoveNet? = null
    private val streamed = mutableListOf<PoseFrame>()
    private val buffer = ByteArray(SIZE*SIZE*3)
    var inferredFrames = 0
        private set

    fun reset() {
        samples.clear()
        streamed.clear()
        inferredFrames = 0
        side = 0
    }

    // A stable crop from the last pass ensures a foreground bowler doesn't replace a
    // distant batter. No old landmarks or shot labels enter the new measurements.
    fun startStream(width: Int, height: Int, prior: List<PoseFrame>, marker: Long) {
        engine = MoveNet(assets)
        val crop = batterCrop(prior, marker, width, height) ?: return
        left = crop.left
        top = crop.top
        side = crop.side
    }

    fun refocus(poses: List<PoseFrame>, marker: Long, width: Int, height: Int) {
        val detail = batterCrop(poses, marker, width, height, detail = true) ?: return
        left = detail.left
        top = detail.top
        side = detail.side
    }

    fun endStream() { engine?.close(); engine = null }

    fun add(time: Long, frame: IntArray, width: Int, height: Int, wicket: Wicket?) {
        val model = engine
        if (model == null && (samples.size >= 255 || samples.lastOrNull()?.let { time <= it.time } == true)) return
        if (side == 0) {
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
        val rgb = if (model == null) ByteArray(SIZE*SIZE*3) else buffer.also { it.fill(0) }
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
        val sample = Sample(time, rgb)
        if (model == null) samples.add(sample) else {
            inferOne(model, sample, width, height)?.let { if (it.timeMs >= 0) streamed.add(it) }
            inferredFrames++
        }
    }

    fun infer(width: Int, height: Int): List<PoseFrame> {
        if (samples.isEmpty()) return streamed
        return MoveNet(assets).use { model ->
            samples.mapNotNull { sample ->
                VisionQueue.checkpoint()
                inferOne(model, sample, width, height)
            }
        }
    }

    private fun inferOne(engine: MoveNet, sample: Sample, width: Int, height: Int): PoseFrame? {
        val joints = engine.infer(sample.square).map { point ->
            val x = (left + side*point.x)/width
            val y = (top + side*point.y)/height
            if (x !in 0f..1f || y !in 0f..1f || point.confidence !in 0f..1f) Joint(0f,0f,0f)
            else Joint(x,y,point.confidence)
        }
        // A partial profile is usable when one shoulder and hip support the same body.
        val pose = PoseFrame(sample.time, joints)
        val shoulders = (5..6).mapNotNull { pose.visibleJoint(it, .35f) }
        val hips = (11..12).mapNotNull { pose.visibleJoint(it, .35f) }
        if (shoulders.isEmpty() || hips.isEmpty() || joints.count { it.confidence >= .35f } < 5)
            return null
        val torsoHeight = hips.map { it.y }.average() - shoulders.map { it.y }.average()
        return pose.takeIf { torsoHeight * height / side >= .025 }
    }
    private companion object { const val SIZE = MoveNet.SIZE }
}
