package org.netpractice.app

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.SystemClock
import android.media.MediaCodecList
import java.io.File

internal const val REEL_W = 720
internal const val REEL_H = 1280

// Prefer Android's software codecs for their predictable CPU-readable YUV420 layouts.
private fun yuvCodec(mime: String, encode: Boolean): MediaCodec {
    val candidates = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter {
        it.isEncoder == encode && mime in it.supportedTypes &&
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible in it.getCapabilitiesForType(mime).colorFormats
    }
    val preferred = candidates.firstOrNull { it.name.startsWith("c2.android.") || it.name.startsWith("OMX.google.") }
    return MediaCodec.createByCodecName((preferred ?: candidates.first()).name)
}

/** One silent AVC track. Each decoder lives for one clip, feeding only explicit image planes. */
internal fun encodeHighlights(
    destination: File, clips: List<Highlight>, checkpoint: () -> Unit, progress: (Int,Int) -> Unit
) {
    require(clips.isNotEmpty())
    val range = wheelReach(clips.maxOf { it.boundary }, clips.mapNotNull { it.shot })
    val mime = MediaFormat.MIMETYPE_VIDEO_AVC
    val format = MediaFormat.createVideoFormat(mime, REEL_W, REEL_H).apply {
        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        setInteger(MediaFormat.KEY_FRAME_RATE, HIGHLIGHT_FPS)
        setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        if (Build.VERSION.SDK_INT >= 29) setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
    }
    val encoder = yuvCodec(mime, true)
    try {
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        HighlightsPixels().use { pixels ->
            encoder.start()
            val muxer = MediaMuxer(destination.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                val writer = HighlightWriter(encoder, muxer, checkpoint)
                var offset = 0L
                for ((index, clip) in clips.withIndex()) {
                    checkpoint()
                    var last = -1
                    fun report(percent: Int) {
                        if (percent != last) { progress(index, percent); last = percent }
                    }
                    report(0)
                    val clock = HighlightClock()
                    val duration = decodeVideo(clip.file, pixels, clock, checkpoint) { frame, time, length ->
                        writer.submit(offset + frame, pixels)
                        if (length > 0) report((time * 80 / length).toInt().coerceIn(0, 80))
                    }
                    offset += clock.cardStart(duration)
                    val card = HighlightsCard(clip, index + 1, clips.size, range)
                    for (frame in 0 until CARD_FRAMES) {
                        checkpoint()
                        pixels.card(card, frame)
                        writer.submit(offset + frame, pixels)
                        report(80 + (frame + 1) * 20 / CARD_FRAMES)
                    }
                    offset += CARD_FRAMES
                }
                writer.submit(offset, null)
                writer.drain(end = true)
                muxer.stop()
            } finally { muxer.release() }
        }
    } finally { encoder.release() }
}

private class HighlightWriter(
    val encoder: MediaCodec, val output: MediaMuxer, val checkpoint: () -> Unit
) {
    private val info = MediaCodec.BufferInfo()
    private var track = -1

    fun submit(tick: Long, pixels: HighlightsPixels?) {
        val deadline = SystemClock.elapsedRealtime() + 15_000
        while (true) {
            drain()
            check(SystemClock.elapsedRealtime() < deadline) { "Encoder input stalled" }
            val slot = encoder.dequeueInputBuffer(5_000L)
            if (slot < 0) continue
            val pts = tick * 1_000_000 / HIGHLIGHT_FPS
            if (pixels == null) {
                encoder.queueInputBuffer(slot, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            } else {
                pixels.write(checkNotNull(encoder.getInputImage(slot)))
                encoder.queueInputBuffer(slot, 0, REEL_W * REEL_H * 3 / 2, pts, 0)
            }
            return
        }
    }

    fun drain(end: Boolean = false) {
        var deadline = SystemClock.elapsedRealtime() + 15_000
        while (true) {
            checkpoint()
            check(SystemClock.elapsedRealtime() < deadline) { "Encoder stalled" }
            when (val slot = encoder.dequeueOutputBuffer(info, if (end) 10_000L else 0L)) {
                MediaCodec.INFO_TRY_AGAIN_LATER -> if (!end) return
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    track = output.addTrack(encoder.outputFormat)
                    output.start()
                }
                else -> if (slot >= 0) {
                    try {
                        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            output.writeSampleData(track, checkNotNull(encoder.getOutputBuffer(slot)), info)
                            deadline = SystemClock.elapsedRealtime() + 15_000
                        }
                    } finally { encoder.releaseOutputBuffer(slot, false) }
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }
}

private fun decodeVideo(
    file: File, pixels: HighlightsPixels, clock: HighlightClock, checkpoint: () -> Unit,
    render: (Long,Long,Long) -> Unit
): Long {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(file.path)
        val track = (0 until extractor.trackCount).first {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
        }
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        val duration = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
        val angle = if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else 0
        format.setInteger(MediaFormat.KEY_ROTATION, 0)
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        val decoder = yuvCodec(checkNotNull(format.getString(MediaFormat.KEY_MIME)), false)
        try {
            decoder.configure(format, null, null, 0)
            decoder.start()
            val info = MediaCodec.BufferInfo()
            var finished = false
            var deadline = SystemClock.elapsedRealtime() + 15_000
            while (true) {
                checkpoint()
                check(SystemClock.elapsedRealtime() < deadline) { "Decoder stalled" }
                if (!finished) {
                    val slot = decoder.dequeueInputBuffer(2_000)
                    if (slot >= 0) {
                        val size = extractor.readSampleData(checkNotNull(decoder.getInputBuffer(slot)), 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(slot, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            finished = true
                        } else {
                            decoder.queueInputBuffer(slot, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val out = decoder.dequeueOutputBuffer(info, 3_000)
                if (out < 0) continue
                deadline = SystemClock.elapsedRealtime() + 15_000
                val frame = if (info.size > 0) clock.frame(info.presentationTimeUs, duration) else null
                try {
                    if (frame != null) checkNotNull(decoder.getOutputImage(out)).use { pixels.video(it, angle) }
                } finally { decoder.releaseOutputBuffer(out, false) }
                if (frame != null) render(frame, info.presentationTimeUs, duration)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return duration
            }
        } finally { decoder.release() }
    } finally { extractor.release() }
}
