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

/** Decode the event window or the entire clip using presentation timestamps. */
internal class ClipDecoder(private val clip: File, private val assets: android.content.res.AssetManager,
    private val progress: ((Int) -> Unit)? = null) {
    private val sampler = PoseSampler(assets)
    private val wicket = WicketHistory.read(checkNotNull(clip.parentFile),
        clip.name.substringBefore('-').toLongOrNull() ?: 0L)
    private var width = 0
    private var height = 0
    private var marker = 0L
    private val begin get() = (marker - ClipTiming.ANALYSIS_LEAD_MS).coerceAtLeast(0)
    private var fullClip = false
    private var alternate: ClipAnalysis? = null
    private var durationMs = 0L
    private val end get() = if (fullClip) durationMs else marker + 800
    private val start get() = if (fullClip) 0L else begin

    /** Populated only after a successful sequential pass; timestamps are decoder output PTS. */
    var frameReport: DecodeFrameReport? = null
        private set

    fun analyze(previous: ClipAnalysis? = null, fullClip: Boolean = false): ClipAnalysis {
        this.fullClip = fullClip
        frameReport = null
        sampler.reset()
        val prior = if (fullClip) null else previous
        val motion = analyzeMotion(previous)
        val analysis = (prior ?: motion).copy(frameAspect = width.toFloat()/height)
        if (analysis.technique?.needsRefresh == false) return analysis
        val poses = if (analysis.technique != null) analysis.poses else try {
            reviewWindow(sampler.infer(width,height), analysis.contactMs ?: analysis.deflectionMs ?: marker)
        } catch (error: RuntimeException) {
            if (fullClip) throw error
            android.util.Log.w("NetPractice", "Local pose inference unavailable", error)
            return analysis
        } catch (error: LinkageError) {
            if (fullClip) throw error
            android.util.Log.w("NetPractice", "Pose runtime unavailable", error)
            return analysis
        }
        // Keep the coaching model on its original cadence while retaining dense review poses.
        val coaching = coachingPoseFrames(poses)
        val reviewed = if (prior == null)
            reviewPadContact(analysis, coaching, wicket, width, height, marker, clip.hasImpactSound()) else analysis
        val technique = analyzeTechnique(coaching, reviewed, wicket, marker, width.toFloat()/height, poses)
        val result = reviewed.copy(technique = technique, poses = poses)
        return if (fullClip) refineSwing(result) else result
    }

    // A close crop can lose the hands during the follow-through. Retry just the
    // swing at a second scale, without substituting old poses or weaker tracks.
    fun refineSwing(first: ClipAnalysis): ClipAnalysis {
        if (first.shot != null || first.contactMs != null || first.deflectionMs != null ||
            first.technique == null || first.poses.isEmpty() || first.hasDirection()) return first
        val second = try {
            ClipDecoder(clip, assets).apply { alternate = first }.analyze()
        } catch (yielded: VisionQueue.Yield) {
            throw yielded
        } catch (_: Exception) {
            return first
        }
        if (second.poses.isEmpty() || second.technique == null) return first
        val candidate = first.copy(poses = second.poses, technique = second.technique)
        return if (candidate.hasDirection()) candidate else first
    }

    private fun ClipAnalysis.hasDirection(): Boolean {
        val motion = observeSwing(this) ?: return false
        return motion.power != null && (motion.bearing != null ||
            motion.suggestion?.family in listOf("Drive", "Sweep", "Defensive block", "Leg glance", "Scoop"))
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
            durationMs = duration
            val manual = clip.nameWithoutExtension.endsWith("-manual")
            val recovered = clip.nameWithoutExtension.substringAfter("-restore-", "").toLongOrNull()
            require(duration > 0 && minOf(width,height) >= 16)
            marker = when {
                recovered != null -> recovered.coerceIn(0L, duration)
                manual -> (duration / 2).also { require(it > 0) }
                else -> clip.automaticMarkerMs(duration)
            }
            // Refresh older coaching from the original observations. Only the upright
            // dimensions and timing require the MP4, so skip decoding and inference.
            if (!fullClip && previous?.technique != null) return previous
            extractor.selectTrack(track)
            if (fullClip) sampler.startStream(width, height, previous?.poses.orEmpty(), marker)
            else {
                alternate?.let { sampler.refocus(it.poses, marker, width, height) }
                extractor.seekTo(start * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }
            val tracker = BallBatTracker(width,height,wicket,clip.ballProfile())
            try {
                decode(extractor,format,rotation,tracker)
            } catch (yielded: VisionQueue.Yield) {
                throw yielded
            } catch (error: Exception) {
                // A complete pass must never silently replace sequential frames with closest-frame retrieval.
                if (fullClip || alternate != null) throw error
                // Some hardware decoders do not expose readable flexible YUV planes.
                sampler.reset()
                extractor.seekTo(start * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                val timestamps = sortedSetOf<Long>()
                while (extractor.sampleTime in 0..(end + 150) * 1000L) {
                    val pts = extractor.sampleTime
                    if (pts / 1000L in begin..end) timestamps.add(pts)
                    if (!extractor.advance()) break
                }
                return scaledFallback(timestamps)
            }
            alternate?.let { return it.copy(technique = null, poses = emptyList()) }
            val result = estimateShot(tracker.ball,tracker.bat,wicket,width,height,marker,clip.hasImpactSound())
            val focus = result.contactMs ?: result.deflectionMs ?: marker
            fun bounded(points: List<TrackPoint>): List<TrackPoint> = if (points.size <= 256) points else
                points.sortedBy { kotlin.math.abs(it.timeMs - focus) }.take(256).sortedBy { it.timeMs }
            return result.copy(ball = bounded(result.ball), bat = bounded(result.bat))
        } finally { sampler.endStream(); extractor.release() }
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
            var inputSamples = 0
            val deadline = SystemClock.elapsedRealtime() + if (fullClip) maxOf(90000L, durationMs * 50L) else if (alternate != null) 90000L else 15000L
            val timestamps = mutableListOf<Long>()
            var lastProgress = -1
            while (true) {
                VisionQueue.checkpoint()
                check(SystemClock.elapsedRealtime() < deadline)
                if (!inputDone) {
                    val slot = codec.dequeueInputBuffer(2000)
                    if (slot >= 0) {
                        val pts = extractor.sampleTime
                        val size = if (pts == -1L || (!fullClip && (pts < 0 || pts > (end + 150) * 1000L))) -1 else
                            extractor.readSampleData(checkNotNull(codec.getInputBuffer(slot)),0)
                        if (size < 0) {
                            codec.queueInputBuffer(slot,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(slot,0,size,pts,0)
                            if (fullClip || pts / 1000L in start..end) inputSamples++
                            extractor.advance()
                        }
                    }
                }
                val out = codec.dequeueOutputBuffer(info,3000)
                if (out < 0) continue
                val ms = info.presentationTimeUs / 1000L
                try {
                    if ((fullClip || ms in start..end) && info.size > 0) {
                        checkNotNull(codec.getOutputImage(out)).use { convert(it,rotation,argb) }
                        if (alternate == null) tracker.add(ms,argb)
                        sampler.add(ms,argb,width,height,wicket)
                        frames++
                        if (fullClip) {
                            timestamps.add(info.presentationTimeUs)
                            val percent = (100L * ms / durationMs).coerceIn(0L,99L).toInt()
                            if (percent / 5 > lastProgress) {
                                lastProgress = percent / 5
                                progress?.invoke(percent)
                            }
                        }
                    }
                } finally { codec.releaseOutputBuffer(out,false) }
                if ((!fullClip && ms > end) || info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            check(frames >= 5)
            check(!fullClip || frames == inputSamples) { "Decoded $frames frames from $inputSamples video samples" }
            if (fullClip) {
                check(sampler.inferredFrames == frames)
                frameReport = DecodeFrameReport(inputSamples, frames, timestamps, tracker.frameEvidence, sampler.inferredFrames)
            }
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

/** Diagnostics for the actual decoder output, not the extractor's sample count. */
internal data class DecodeFrameReport(
    val inputSamples: Int,
    val decodedFrames: Int,
    val presentationTimesUs: List<Long>,
    val evidence: List<TrackerFrameEvidence>,
    val poseInferences: Int,
)
