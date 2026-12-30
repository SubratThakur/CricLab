package org.netpractice.app

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import java.nio.file.Files
import android.util.Log
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID

/** Extracts a silent AVC clip from a session backup. Call only on a worker thread. */
object DiagnosticRecovery {
    private const val WINDOW_US = 3_000_000L
    private const val MAX_SAMPLE_BYTES = 16 * 1024 * 1024

    fun extract(source: File, target: File, centerMs: Long, publishAs: (Long) -> File = { target }): Boolean {
        val parent = target.parentFile ?: return false
        var extractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        var temp: File? = null
        var started = false
        fun failed(reason: String): Boolean {
            Log.w("BallRecovery", reason)
            return false
        }
        try {
            // Android can alias the app data root. Reject links at the session and file,
            // while allowing the OS to resolve its own parent directories.
            if (!parent.isDirectory || Files.isSymbolicLink(parent.toPath()) ||
                Files.isSymbolicLink(target.toPath()) || target.exists() ||
                !source.isFile || Files.isSymbolicLink(source.toPath()) || source.canonicalFile == target.canonicalFile) return failed("Invalid source or destination")
            val safeCenter = centerMs.coerceIn(0L, (Long.MAX_VALUE - WINDOW_US) / 1000L) * 1000L
            val startUs = (safeCenter - WINDOW_US).coerceAtLeast(0L)
            val endUs = safeCenter + WINDOW_US
            extractor = MediaExtractor().apply { setDataSource(source.absolutePath) }
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) == "video/avc"
            } ?: return failed("No video track")
            val format = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val firstUs = extractor.sampleTime
            if (firstUs < 0 || firstUs > endUs) return failed("No keyframe")

            temp = File(parent, ".pending-${UUID.randomUUID()}.mp4.tmp")
            if (!temp.createNewFile()) return failed("Temporary file unavailable")
            muxer = MediaMuxer(temp.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val rotation = rotation(source)
            if (rotation in listOf(0, 90, 180, 270)) muxer.setOrientationHint(rotation)
            val outputTrack = muxer.addTrack(format)
            muxer.start()
            started = true
            val buffer = ByteBuffer.allocateDirect(MAX_SAMPLE_BYTES)
            val info = MediaCodec.BufferInfo()
            var samples = 0
            var previousUs = -1L
            while (true) {
                val sampleUs = extractor.sampleTime
                if (sampleUs < 0 || sampleUs > endUs) break
                val relativeUs = sampleUs - firstUs
                if (relativeUs < 0 || relativeUs < previousUs) return failed("Out of order frames")
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                if (size == 0 || size > MAX_SAMPLE_BYTES) return failed("Invalid sample size")
                val flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                info.set(0, size, relativeUs, flags)
                muxer.writeSampleData(outputTrack, buffer, info)
                previousUs = relativeUs
                samples++
                if (!extractor.advance()) break
            }
            if (samples == 0) return failed("No frames")
            muxer.stop()
            started = false
            muxer.release()
            muxer = null
            // Android app sandboxes can reject hard links. Move within the same
            // private directory, with a unique clip ID and no REPLACE_EXISTING.
            val actual = publishAs(((safeCenter - firstUs) / 1000L).coerceAtLeast(0))
            if (actual.parentFile != parent || actual.exists()) return failed("Invalid output")
            Files.move(temp.toPath(), actual.toPath())
            return true
        } catch (error: Exception) {
            return failed("Extraction failed (${error.javaClass.simpleName}, ${error.stackTrace.firstOrNull()?.lineNumber})")
        } finally {
            if (started) try { muxer?.stop() } catch (_: Exception) { }
            try { muxer?.release() } catch (_: Exception) { }
            try { extractor?.release() } catch (_: Exception) { }
            try { temp?.delete() } catch (_: Exception) { }
        }
    }

    private fun rotation(source: File): Int {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(source.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        } catch (_: Exception) {
            0
        } finally {
            try { retriever.release() } catch (_: Exception) { }
        }
    }
}
