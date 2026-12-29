package org.netpractice.app

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import kotlin.math.max

/** Own this only while the user is in a foreground capture or calibration screen. */
internal class AudioMonitor(
    private val listener: Listener,
    private val readyAtRelease: (Long) -> Boolean,
) {
    interface Listener {
        fun onAudioReady()
        fun onAudioFailed(message: String)
        fun onCalibrationTrial(pairs: List<CalibrationPair>)
        fun onImpact(pair: ImpactPair)
        fun onUnpairedClick(machineTimeNanos: Long)
    }

    private data class Sampling(val startNanos: Long, val endNanos: Long)
    private data class Mode(val calibration: AudioCalibration? = null, val request: Sampling? = null)

    private val main = Handler(Looper.getMainLooper())
    private val lifecycleLock = Any()
    @Volatile private var mode = Mode()
    @Volatile private var closed = false
    private var started = false
    private var activeRecord: AudioRecord? = null

    fun start() {
        synchronized(lifecycleLock) {
            if (started || closed) return
            started = true
        }
        Thread(::record, "CricLabs microphone").start()
    }

    /** Call on the main thread. A newer command supersedes a previous sampling command. */
    fun sampleTrial() {
        val now = System.nanoTime()
        mode = mode.copy(request = Sampling(now + TAP_GUARD_NANOS, now + SAMPLE_TIMEOUT_NANOS))
    }

    /** Call on the main thread. Passing null cancels sampling and switches off matching. */
    fun useCalibration(calibration: AudioCalibration?) {
        mode = Mode(calibration)
    }

    fun close() {
        synchronized(lifecycleLock) {
            if (closed) return
            closed = true
            activeRecord?.let(::stopRecording)
        }
    }

    @SuppressLint("MissingPermission")
    private fun record() {
        val scratch = ShortArray(READ_SAMPLES)
        var record: AudioRecord? = null
        try {
            if (closed) return
            record = openRecord()
            synchronized(lifecycleLock) {
                if (closed) return
                record.startRecording()
                check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                activeRecord = record
            }
            post { listener.onAudioReady() }
            readAudio(record, scratch)
        } catch (_: SecurityException) {
            post { listener.onAudioFailed("Microphone permission is needed for automatic detection.") }
        } catch (_: RuntimeException) {
            post { listener.onAudioFailed("Microphone unavailable. You can still mark balls manually.") }
        } finally {
            scratch.fill(0)
            synchronized(lifecycleLock) {
                if (record != null) {
                    stopRecording(record)
                    record.release()
                }
                activeRecord = null
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun openRecord(): AudioRecord {
        val minimum = AudioRecord.getMinBufferSize(
            ImpulseDetector.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        check(minimum > 0)
        val bufferBytes = max(minimum, READ_SAMPLES * 2 * 4)
        for (source in intArrayOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)) {
            val record = try {
                AudioRecord(source, ImpulseDetector.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, bufferBytes)
            } catch (_: IllegalArgumentException) {
                continue
            }
            if (record.state == AudioRecord.STATE_INITIALIZED) return record
            record.release()
        }
        error("AudioRecord initialization failed")
    }

    private fun stopRecording(record: AudioRecord) {
        try {
            if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) record.stop()
        } catch (_: IllegalStateException) {
            // The audio service may already have stopped this stream.
        }
    }

    private fun readAudio(record: AudioRecord, scratch: ShortArray) {
        val impulses = ImpulseDetector()
        var previousMode: Mode? = null
        var calibrationTrial: CalibrationTrial? = null
        var pairDetector: ImpactPairDetector? = null
        var reported = false
        var nextSampleNanos: Long? = null

        while (!closed) {
            val count = record.read(scratch, 0, scratch.size, AudioRecord.READ_BLOCKING)
            if (closed) break
            check(count > 0) { "AudioRecord read failed: $count" }
            val duration = count * ImpulseDetector.NANOS_PER_SAMPLE
            val now = System.nanoTime()
            val expected = nextSampleNanos
            // Recover if the input stream was interrupted or the worker fell far behind.
            val interrupted = expected != null && now - (expected + duration) > CLOCK_GAP_NANOS
            val first = if (expected == null || interrupted) {
                now - duration
            } else expected
            val end = first + duration
            nextSampleNanos = end

            val current = mode
            val request = current.request
            if (current !== previousMode || interrupted) {
                previousMode = current
                reported = false
                calibrationTrial = if (request != null) CalibrationTrial(readyAtRelease) else null
                pairDetector = if (request == null) current.calibration?.let { ImpactPairDetector(it, readyAtRelease) } else null
            }

            impulses.accept(scratch, count, first) { sample ->
                if (request != null) {
                    if (!reported && sample.timeNanos in request.startNanos..request.endNanos) {
                        calibrationTrial?.accept(sample)
                    }
                } else {
                    pairDetector?.takeUnpairedClick(sample.timeNanos)?.let { machineTime ->
                        post(current) { listener.onUnpairedClick(machineTime) }
                    }
                    pairDetector?.accept(sample)?.let { pair ->
                        post(current) { listener.onImpact(pair) }
                    }
                }
            }
            // A candidate that begins now needs the remainder of its analysis window.
            val processedThrough = end - ImpulseDetector.LOOKBACK_NANOS
            if (request != null && !reported) {
                calibrationTrial?.finishThrough(processedThrough, request.endNanos)?.let { pairs ->
                    reported = true
                    post(current) {
                        mode = current.copy(request = null)
                        listener.onCalibrationTrial(pairs)
                    }
                }
            }
            pairDetector?.takeUnpairedClick(processedThrough)?.let { machineTime ->
                post(current) { listener.onUnpairedClick(machineTime) }
            }
        }
    }

    private fun post(current: Mode? = null, callback: () -> Unit) {
        main.post {
            if (!closed && (current == null || current === mode)) callback()
        }
    }

    private companion object {
        const val READ_SAMPLES = ImpulseDetector.SAMPLE_RATE / 50
        const val TAP_GUARD_NANOS = 350 * NANOS_PER_MS
        const val SAMPLE_TIMEOUT_NANOS = 15_000 * NANOS_PER_MS
        const val CLOCK_GAP_NANOS = 200 * NANOS_PER_MS
    }
}
