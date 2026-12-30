package org.netpractice.app

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import java.io.File

/** Offline spot checks only. A decoded frame cannot establish a sustained stance or a swing. */
internal object DiagnosticAudit {
    private const val UNAVAILABLE = "Frame check unavailable. Review the video and event times manually."
    private val labels = linkedMapOf(
        DiagnosticEvent.STANCE_NOT_SEEN to "stance missed",
        DiagnosticEvent.CANDIDATE_SKIPPED to "skipped",
        DiagnosticEvent.STANCE_SEEN to "stance ready",
        DiagnosticEvent.MARK_ACCEPTED to "accepted",
        DiagnosticEvent.MARK_TAPPED to "mark tapped",
        DiagnosticEvent.MANUAL_START to "manual start",
        DiagnosticEvent.MANUAL_STOP to "manual stop",
        DiagnosticEvent.STANCE_HINT to "framing hint"
    )

    fun inspect(context: Context, video: File, startNanos: Long, events: List<DiagnosticEntry>): String {
        if (Thread.currentThread().isInterrupted) return ""
        var reader: MediaMetadataRetriever? = null
        var model: MoveNet? = null
        try {
            val decoder = MediaMetadataRetriever()
            reader = decoder
            decoder.setDataSource(video.absolutePath)
            val duration = decoder.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.takeIf { it > 0 } ?: return UNAVAILABLE
            val targets = linkedMapOf<Long, String>()
            if (startNanos > 0) {
                // Include a range of outcomes, even when one event dominates the log.
                for ((event, label) in labels) {
                    val time = events.asSequence().filter { it.event == event && it.nanos >= startNanos }
                        .map { (it.nanos - startNanos) / 1_000_000L }
                        .firstOrNull { it < duration && it !in targets } ?: continue
                    targets[time] = label
                    if (targets.size >= 6) break
                }
            }
            val linked = targets.isNotEmpty()
            if (targets.size < 3) for (i in 1..3) targets.putIfAbsent(duration * i / 4, "sample")
            if (Thread.currentThread().isInterrupted) return ""
            model = try { MoveNet(context.assets) } catch (_: LinkageError) { null } catch (_: Exception) { null }
            val lines = mutableListOf<String>()
            val hints = mutableListOf<String>()
            for ((ms, label) in targets.toSortedMap()) {
                if (Thread.currentThread().isInterrupted) return ""
                val frame = try {
                    if (Build.VERSION.SDK_INT >= 27)
                        decoder.getScaledFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST, 640, 640)
                    else decoder.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
                } catch (_: Exception) { null } ?: continue
                try {
                    if (Thread.currentThread().isInterrupted) return ""
                    val rgb = ByteArray(MoveNet.SIZE * MoveNet.SIZE * 3)
                    val wicket = video.parentFile?.parentFile?.let {
                        val wall = video.name.substringBefore('-').toLongOrNull()
                        val opened = video.nameWithoutExtension.substringAfterLast('-').toLongOrNull()
                        val firstMs = if (wall != null && opened != null) wall + (startNanos - opened) / 1_000_000L
                            else video.lastModified() - duration
                        WicketHistory.read(it, firstMs + ms)
                    }
                    val light = sample(frame, wicket, rgb)
                    val pose = try { model?.let { PoseFrame(ms, it.infer(rgb)) } }
                        catch (_: LinkageError) { null } catch (_: Exception) { null }
                    val hint = framingHint(pose ?: PoseFrame(ms, emptyList()), light)
                    if (hint != null && (pose != null || light !in 37..236)) hints.add(hint)
                    val evidence = when {
                        pose == null -> "pose unavailable"
                        (5..6).none { pose.visibleJoint(it, .28f) != null } ||
                            (11..12).none { pose.visibleJoint(it, .28f) != null } -> "torso unclear"
                        (15..16).none { pose.visibleJoint(it, .28f) != null } -> "feet unclear"
                        (9..10).none { pose.visibleJoint(it, .28f) != null } -> "gloves unclear"
                        else -> "torso, ankle and glove seen"
                    }
                    lines.add("${ms/1000}.${ms%1000/100}s · $label · light $light/255 · $evidence")
                } finally {
                    frame.recycle()
                }
            }
            if (lines.isEmpty()) return UNAVAILABLE
            val advice = hints.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
                ?: "Check wicket alignment and hold your stance still during recalibration."
            val title = if (linked) "Frames near logged events" else "Video samples · no matching event times"
            return "$title\n${lines.joinToString("\n")}\n$advice"
        } catch (_: Exception) {
            return UNAVAILABLE
        } finally {
            runCatching { model?.close() }
            runCatching { reader?.release() }
        }
    }

    /** Same square crop, padding and brightness weights as StanceMonitor, in upright image space. */
    private fun sample(frame: Bitmap, wicket: Wicket?, rgb: ByteArray): Int {
        val size = MoveNet.SIZE
        val window = batterWindow(0f, 0f, frame.width.toFloat(), frame.height.toFloat(), wicket)
        val pixels = IntArray(frame.width * frame.height)
        frame.getPixels(pixels, 0, frame.width, 0, 0, frame.width, frame.height)
        var light = 0
        var count = 0
        for (y in 0 until size) {
            val py = window.y + (y + .5f) * window.size / size
            if (py < 0 || py >= frame.height) continue
            for (x in 0 until size) {
                val px = window.x + (x + .5f) * window.size / size
                if (px < 0 || px >= frame.width) continue
                val pixel = pixels[py.toInt() * frame.width + px.toInt()]
                val offset = (y * size + x) * 3
                rgb[offset] = (pixel ushr 16).toByte()
                rgb[offset + 1] = (pixel ushr 8).toByte()
                rgb[offset + 2] = pixel.toByte()
                light += ((pixel ushr 16 and 255) + 2 * (pixel ushr 8 and 255) + (pixel and 255)) / 4
                count++
            }
        }
        return light / count.coerceAtLeast(1)
    }
}
