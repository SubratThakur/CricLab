package org.netpractice.app

import android.graphics.Bitmap
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.SystemClock
import java.io.File
import kotlin.math.roundToInt

/** Decode a short window sequentially using real presentation timestamps, without retaining frames. */
internal class ClipDecoder(private val clip: File, assets: android.content.res.AssetManager) {
    private val sampler = PoseSampler(assets)
    private val wicket = WicketHistory.read(checkNotNull(clip.parentFile),
        clip.name.substringBefore('-').toLongOrNull() ?: 0L)
    private var width = 0
    private var height = 0
    private var marker = 0L
    private val begin get() = (marker - 1200).coerceAtLeast(0)
    private val end get() = marker + 800

    fun analyze(previous: ClipAnalysis? = null): ClipAnalysis {
        val motion = analyzeMotion(previous)
        val analysis = (previous ?: motion).copy(frameAspect = width.toFloat()/height)
        if (analysis.technique?.needsRefresh == false) return analysis
        val poses = if (analysis.technique != null) analysis.poses else try {
            sampler.infer(width,height)
        } catch (error: RuntimeException) {
            android.util.Log.w("NetPractice", "Local pose inference unavailable", error)
            return analysis
        } catch (error: LinkageError) {
            android.util.Log.w("NetPractice", "Pose runtime unavailable", error)
            return analysis
        }
        // Keep the coaching model on its original cadence while retaining dense review poses.
        val coaching = ArrayList<PoseFrame>()
        for (pose in poses) {
            if (coaching.isEmpty() || pose.timeMs - coaching.last().timeMs >= 60) coaching.add(pose)
        }
        val reviewed = if (previous == null)
            reviewPadContact(analysis, coaching, wicket, width, height, marker, clip.hasImpactSound()) else analysis
        val technique = analyzeTechnique(coaching, reviewed, wicket, marker, width.toFloat()/height, poses)
        return reviewed.copy(technique = technique, poses = poses)
    }

    private fun analyzeMotion(previous: ClipAnalysis?): ClipAnalysis {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(clip.absolutePath)
            val track = (0 until extractor.trackCount).first {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            }
            val format = extractor.getTrackFormat(track)
            val rotation = if (format.containsKey(MediaFormat.KEY_ROTATION))
                format.getInteger(MediaFormat.KEY_ROTATION) else 0
            val rawWidth = format.getInteger(MediaFormat.KEY_WIDTH)
            val rawHeight = format.getInteger(MediaFormat.KEY_HEIGHT)
            val scale = minOf(1.0, 640.0 / maxOf(rawWidth, rawHeight))
            width = ((if (rotation % 180 == 0) rawWidth else rawHeight) * scale).roundToInt()
            height = ((if (rotation % 180 == 0) rawHeight else rawWidth) * scale).roundToInt()
            // Start/stop recordings have no impact timestamp. Use their midpoint as the search anchor.
            val duration = format.getLong(MediaFormat.KEY_DURATION) / 1000L
            val manual = clip.nameWithoutExtension.endsWith("-manual")
            marker = if (manual) duration / 2 else duration - 3000
            require((if (manual) marker > 0 else marker in 1500..12000) && minOf(width,height) >= 16)
            // Refresh older coaching from the original observations. Only the upright
            // dimensions and timing require the MP4, so skip decoding and inference.
            if (previous?.technique != null) return previous
            extractor.selectTrack(track)
            extractor.seekTo(begin * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val tracker = BallBatTracker(width,height,wicket,clip.ballProfile())
            try {
                decode(extractor,format,rotation,tracker)
            } catch (yielded: VisionQueue.Yield) {
                throw yielded
            } catch (_: Exception) {
                // Some hardware decoders do not expose readable flexible YUV planes.
                sampler.reset()
                extractor.seekTo(begin * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                val timestamps = sortedSetOf<Long>()
                while (extractor.sampleTime in 0..(end + 150) * 1000L) {
                    val pts = extractor.sampleTime
                    if (pts / 1000L in begin..end) timestamps.add(pts)
                    if (!extractor.advance()) break
                }
                return scaledFallback(timestamps)
            }
            return estimateShot(tracker.ball,tracker.bat,wicket,width,height,marker,clip.hasImpactSound())
        } finally { extractor.release() }
    }

    private fun decode(extractor: MediaExtractor, format: MediaFormat, rotation: Int, tracker: BallBatTracker) {
        val codec = MediaCodec.createDecoderByType(checkNotNull(format.getString(MediaFormat.KEY_MIME)))
        try {
            format.setInteger(MediaFormat.KEY_ROTATION, 0)
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            codec.configure(format,null,null,0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            val argb = IntArray(width*height)
            var inputDone = false
            var frames = 0
            val deadline = SystemClock.elapsedRealtime() + 15000
            while (true) {
                VisionQueue.checkpoint()
                check(SystemClock.elapsedRealtime() < deadline)
                if (!inputDone) {
                    val slot = codec.dequeueInputBuffer(2000)
                    if (slot >= 0) {
                        val pts = extractor.sampleTime
                        val size = if (pts < 0 || pts > (end + 150) * 1000L) -1 else
                            extractor.readSampleData(checkNotNull(codec.getInputBuffer(slot)),0)
                        if (size < 0) {
                            codec.queueInputBuffer(slot,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(slot,0,size,pts,0)
                            extractor.advance()
                        }
                    }
                }
                val out = codec.dequeueOutputBuffer(info,3000)
                if (out < 0) continue
                val ms = info.presentationTimeUs / 1000L
                try {
                    if (ms in begin..end && info.size > 0) {
                        checkNotNull(codec.getOutputImage(out)).use { convert(it,rotation,argb) }
                        tracker.add(ms,argb)
                        sampler.add(ms,argb,width,height,wicket)
                        frames++
                    }
                } finally { codec.releaseOutputBuffer(out,false) }
                if (ms > end || info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            check(frames >= 5)
        } finally { codec.release() }
    }

    private fun convert(image: Image, rotation: Int, pixels: IntArray) {
        val crop = image.cropRect
        val planes = image.planes
        val yPlane = planes[0]; val uPlane = planes[1]; val vPlane = planes[2]
        val ys = yPlane.buffer; val us = uPlane.buffer; val vs = vPlane.buffer
        val yStart = ys.position(); val uStart = us.position(); val vStart = vs.position()
        val yr = yPlane.rowStride; val ur = uPlane.rowStride; val vr = vPlane.rowStride
        val yp = yPlane.pixelStride; val up = uPlane.pixelStride; val vp = vPlane.pixelStride
        val w = if (rotation % 180 == 0) width else height
        val h = if (rotation % 180 == 0) height else width
        for (j in 0 until h) {
            val sy = crop.top + j*crop.height()/h
            val yLine = yStart + sy*yr
            val uLine = uStart + (sy/2)*ur
            val vLine = vStart + (sy/2)*vr
            for (i in 0 until w) {
                val sx = crop.left + i*crop.width()/w
                val y = ((ys.get(yLine + sx*yp).toInt() and 255)-16)*298
                val u = (us.get(uLine + (sx/2)*up).toInt() and 255)-128
                val v = (vs.get(vLine + (sx/2)*vp).toInt() and 255)-128
                val r = ((y + 409*v + 128) shr 8).coerceIn(0,255)
                val g = ((y - 100*u - 208*v + 128) shr 8).coerceIn(0,255)
                val b = ((y + 516*u + 128) shr 8).coerceIn(0,255)
                val index = when(rotation) {
                    90 -> i*h + h-1-j
                    180 -> (h-1-j)*w + w-1-i
                    270 -> (w-1-i)*h + j
                    else -> j*w+i
                }
                pixels[index] = (255 shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    private fun scaledFallback(timestamps: Set<Long>): ClipAnalysis {
        val reader = MediaMetadataRetriever()
        val tracker = BallBatTracker(width,height,wicket,clip.ballProfile())
        val pixels = IntArray(width*height)
        var count = 0
        try {
            reader.setDataSource(clip.absolutePath)
            for (pts in timestamps) {
                VisionQueue.checkpoint()
                val ms = pts / 1000L
                if (!clip.exists()) break
                val frame = (if (Build.VERSION.SDK_INT >= 27)
                    reader.getScaledFrameAtTime(pts, MediaMetadataRetriever.OPTION_CLOSEST,width,height)
                else reader.getFrameAtTime(pts, MediaMetadataRetriever.OPTION_CLOSEST)) ?: continue
                val resized = Bitmap.createScaledBitmap(frame,width,height,true)
                resized.getPixels(pixels,0,width,0,0,width,height)
                if (resized !== frame) resized.recycle()
                frame.recycle()
                tracker.add(ms,pixels)
                sampler.add(ms,pixels,width,height,wicket)
                count++
            }
        } finally { reader.release() }
        check(count >= 5)
        return estimateShot(tracker.ball,tracker.bat,wicket,width,height,marker,clip.hasImpactSound())
    }
}
