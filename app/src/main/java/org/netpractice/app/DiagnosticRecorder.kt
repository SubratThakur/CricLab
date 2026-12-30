package org.netpractice.app

import android.media.MediaFormat
import android.util.Log
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore

/** Single camera-worker producer. Disk I/O and finalization run separately from delivery exports. */
internal class DiagnosticRecorder(
    private val file: File,
    private val report: (File, String, Long, Long, String) -> Unit,
) {
    companion object {
        private val pending = java.util.concurrent.ConcurrentHashMap.newKeySet<File>()
        fun writing(session: File) = pending.any { it.parentFile?.parentFile == session }
    }
    init { pending.add(file) }
    private val writer = Executors.newSingleThreadExecutor()
    private val bytes = Semaphore(4 * 1024 * 1024)
    private val slots = Semaphore(240)
    private var closing = false
    private var started = false
    @Volatile private var done = false

    // Writer-thread state only.
    private var output: ClipWriter? = null
    private var startNanos = 0L
    private var firstUs = 0L
    private var durationUs = 0L
    private var nextCheckUs = 0L

    fun offer(sample: AvcSample, format: MediaFormat, rotation: Int, frameNanos: Long) {
        if (closing || done || (!started && !sample.keyframe)) return
        if (!slots.tryAcquire() || !bytes.tryAcquire(sample.data.size)) {
            close("Storage could not keep up with the session video.")
            return
        }
        started = true
        writer.execute {
            try {
                if (done) return@execute
                val directory = checkNotNull(file.parentFile)
                if (output == null) {
                    // Never recreate a deleted session.
                    check(directory.isDirectory || directory.mkdir() || directory.isDirectory)
                    firstUs = sample.timeUs
                }
                if (output == null || sample.timeUs >= nextCheckUs) {
                    if (directory.usableSpace < 192L * 1024 * 1024) {
                        finish("Session video stopped to reserve space for clips.")
                        return@execute
                    }
                    nextCheckUs = sample.timeUs + 1_000_000
                }
                val first = output == null
                val clip = output ?: ClipWriter(file, format, rotation).also { output = it }
                clip.append(sample)
                durationUs = sample.timeUs - firstUs
                if (first) {
                    startNanos = frameNanos
                    report(file, "started", startNanos, 0, "")
                }
            } catch (error: Exception) {
                Log.w("DiagnosticRecorder", "Session video write failed", error)
                finish("Could not write session video.", publish = false)
            } finally {
                bytes.release(sample.data.size)
                slots.release()
            }
        }
    }

    fun close(detail: String = "") {
        if (closing) return
        closing = true
        writer.execute { finish(detail) }
        writer.shutdown()
    }

    private fun finish(detail: String, publish: Boolean = true) {
        if (done) return
        done = true
        var saved = false
        var message = detail
        try {
            output.use {
                if (publish && it != null && it.hasVideo) {
                    it.publish()
                    saved = true
                } else if (message.isEmpty()) {
                    message = "Too few frames for session video."
                }
            }
        } catch (error: Exception) {
            Log.w("DiagnosticRecorder", "Session video finalization failed", error)
            message = "Could not finalize session video."
        }
        output = null
        pending.remove(file)
        report(file, if (saved) "saved" else "failed", startNanos, durationUs, message)
    }
}
