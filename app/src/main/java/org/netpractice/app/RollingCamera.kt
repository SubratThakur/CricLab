package org.netpractice.app

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraConstrainedHighSpeedCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.display.DisplayManager
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.Size
import android.view.Surface
import android.view.TextureView
import android.view.View
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.min

/** A foreground camera with a bounded in-memory AVC history and silent MP4 export. */
internal class RollingCamera(
    activity: Activity,
    private val preview: TextureView,
    private val listener: Listener,
    private val requestedFps: Int = 30,
) {
    interface Listener {
        fun onStatus(message: String, ready: Boolean)
        fun onSaved(file: File)
        fun onSaveFailed(file: File, message: String)
        fun onError(message: String)
    }

    private class PendingClip(
        val file: File,
        val endUs: Long,
        val rotation: Int,
        val format: MediaFormat,
        val samples: MutableList<AvcSample>,
    ) {
        var sizeBytes: Long = samples.sumOf { it.data.size.toLong() }
    }

    private data class ManualClip(val file: File, val output: ClipWriter)

    private val cameraManager = activity.getSystemService(CameraManager::class.java)
    private val displayManager = activity.getSystemService(DisplayManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("netpractice-camera").apply { start() }
    private val worker = Handler(thread.looper)
    private val writer = Executors.newSingleThreadExecutor()
    private var history = AvcBuffer()
    private var frameRate = EncodedFrameRate()
    private var activeFps = 0
    private val pending = mutableListOf<PendingClip>()
    private var writing = 0
    // Accessed exclusively by the camera worker. Manual clips never accumulate in RAM.
    private var manual: ManualClip? = null

    @Volatile private var closed = false
    private var started = false
    private var fittedSize: Size? = null
    private var fittedOrientation = 0
    private var stopped = false
    private var device: CameraDevice? = null
    private var characteristics: CameraCharacteristics? = null
    private var modes = emptyList<AvcMode>()
    private var nextMode = 0
    private var surface: Surface? = null
    private var session: CameraCaptureSession? = null
    private var encoder: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var format: MediaFormat? = null
    private var sensorOrientation = 0
    private var timestampRealtime = false
    private var hasDecodableFrame = false
    private var lastFrameUs: Long? = null
    private var lastFrameArrivalUs = 0L
    private var lastCaptureUs = 0L
    private var lastCaptureArrivalUs = 0L
    private var lastStatus: Pair<String, Boolean>? = null

    private val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fitPreview() }
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (preview.display?.displayId == displayId) fitPreview()
        }
    }

    // The activity calls these entry points from the main thread.
    fun start() {
        if (closed || started) return
        started = true
        val texture = preview.surfaceTexture
        if (texture == null) {
            listener.onError("The camera preview is unavailable. Try starting again.")
            close()
            return
        }
        preview.addOnLayoutChangeListener(layoutListener)
        displayManager.registerDisplayListener(displayListener, main)
        worker.post { open(texture) }
    }

    fun saveClip(destination: File, eventNanos: Long) {
        // Translate the original observation into the encoder clock after any UI / disk work.
        val tappedUs = elapsedUs() - (System.nanoTime() - eventNanos) / 1000L
        val rotation = displayRotation()
        if (closed || !worker.post { queueSave(destination, tappedUs, rotation) }) {
            listener.onSaveFailed(destination, "Start the camera before saving a clip.")
        }
    }

    fun startBall(file: File) {
        val rotation = displayRotation()
        if (closed || !worker.post {
                try {
                    check(!closed && !stopped && manual == null)
                    val output = ClipWriter(file, checkNotNull(format), (sensorOrientation - rotation + 360) % 360)
                    manual = ManualClip(file, output)
                    // Request a clean decoding boundary. Some encoders wait for the next periodic keyframe.
                    requestKeyframe()
                } catch (_: Exception) { saveFailed(file, "Could not start recording. Check storage and try again.") }
            }) listener.onSaveFailed(file, "Camera unavailable.")
    }

    fun stopBall() {
        worker.post {
            val clip = manual ?: return@post
            manual = null
            writeClip(clip.file, "Could not save this ball. Check storage and allow a full swing before stopping.") {
                clip.output.use { it.publish() }
            }
        }
    }

    fun close() {
        if (closed) return
        closed = true
        preview.removeOnLayoutChangeListener(layoutListener)
        displayManager.unregisterDisplayListener(displayListener)
        worker.post { stop("The camera stopped before the clip was complete.") }
    }

    @SuppressLint("MissingPermission")
    private fun open(texture: SurfaceTexture) {
        if (closed) return
        status("Starting rear camera…", false)
        try {
            val id = CameraChoices.rearId(cameraManager)
            if (id == null) {
                fail("This device has no rear camera.")
                return
            }
            val camera = cameraManager.getCameraCharacteristics(id)
            characteristics = camera
            sensorOrientation = camera.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
            timestampRealtime = camera.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE) ==
                CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME
            modes = AvcMode.supportedBy(camera).filter { it.frameRate <= requestedFps }
            if (modes.isEmpty()) {
                fail("The rear camera has no compatible AVC recording mode.")
                return
            }
            cameraManager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (!worker.post {
                            if (closed || stopped) {
                                camera.close()
                            } else {
                                device = camera
                                configure(texture)
                            }
                        }) camera.close()
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    worker.post { fail("The rear camera disconnected. Try starting again.") }
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    Log.w(TAG, "Camera device error $error")
                    worker.post { fail("The rear camera is unavailable. Close other camera apps and try again.") }
                }
            }, main)
            worker.postDelayed({
                if (device == null) fail("The rear camera took too long to open. Try starting again.")
            }, OPEN_TIMEOUT_MS)
        } catch (error: SecurityException) {
            fail("Allow camera access to record practice clips.", error)
        } catch (error: Exception) {
            fail("The rear camera could not start. Try starting again.", error)
        }
    }

    @Suppress("DEPRECATION")
    private fun configure(texture: SurfaceTexture) {
        if (closed || stopped) return
        val camera = device ?: return
        releaseStream()
        val mode = modes.getOrNull(nextMode++)
        if (mode == null) {
            fail("The rear camera could not start a video stream. Try starting again.")
            return
        }

        try {
            activeFps = mode.frameRate
            history = AvcBuffer(maxBytes = CaptureRates.historyBytes(activeFps))
            frameRate = EncodedFrameRate()
            val size = mode.size
            texture.setDefaultBufferSize(size.width, size.height)
            val previewSurface = Surface(texture).also { surface = it }
            val codec = MediaCodec.createByCodecName(mode.codecName).also { encoder = it }
            codec.setCallback(codecCallback(texture), worker)
            codec.configure(mode.format(), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val recordingSurface = codec.createInputSurface().also { inputSurface = it }
            codec.start()
            val orientation = sensorOrientation
            main.post {
                if (!closed) {
                    fittedSize = size
                    fittedOrientation = orientation
                    fitPreview()
                }
            }

            val outputs = listOf(previewSurface, recordingSurface)
            val callback = object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(configured: CameraCaptureSession) {
                    if (closed || stopped || encoder !== codec) {
                        configured.close()
                        return
                    }
                    session = configured
                    try {
                        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                            addTarget(previewSurface)
                            addTarget(recordingSurface)
                            applyCaptureSettings(this, mode)
                        }
                        if (mode.highSpeed) {
                            val fast = configured as CameraConstrainedHighSpeedCaptureSession
                            val burst = fast.createHighSpeedRequestList(request.build())
                            fast.setRepeatingBurst(burst, captureCallback, worker)
                        } else {
                            configured.setRepeatingRequest(request.build(), captureCallback, worker)
                        }
                        refreshStatus()
                    } catch (error: Exception) {
                        retryStream(texture, "Could not start capture", error)
                    }
                }

                override fun onConfigureFailed(configured: CameraCaptureSession) {
                    configured.close()
                    if (encoder === codec) retryStream(texture, "Could not configure camera surfaces")
                }
            }
            if (mode.highSpeed) {
                camera.createConstrainedHighSpeedCaptureSession(outputs, callback, worker)
            } else {
                camera.createCaptureSession(outputs, callback, worker)
            }

            worker.postDelayed({
                if (encoder === codec && !hasDecodableFrame) {
                    retryStream(texture, "Encoder produced no decodable frames")
                }
            }, STREAM_TIMEOUT_MS)
        } catch (error: Exception) {
            retryStream(texture, "Could not open ${mode.size} AVC stream", error)
        }
    }

    private fun applyCaptureSettings(request: CaptureRequest.Builder, mode: AvcMode) {
        request.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, mode.fpsRange)
        val modes = characteristics?.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
        if (modes?.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO) == true) {
            request.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
        }
        if (Build.VERSION.SDK_INT >= 31 &&
            characteristics?.get(CameraCharacteristics.SCALER_AVAILABLE_ROTATE_AND_CROP_MODES)
                ?.contains(CaptureRequest.SCALER_ROTATE_AND_CROP_NONE) == true
        ) {
            request.set(CaptureRequest.SCALER_ROTATE_AND_CROP, CaptureRequest.SCALER_ROTATE_AND_CROP_NONE)
        }
    }

    private val captureCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureStarted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            timestamp: Long,
            frameNumber: Long,
        ) {
            if (session === this@RollingCamera.session) {
                lastCaptureUs = timestamp / 1_000
                lastCaptureArrivalUs = elapsedUs()
            }
        }
    }

    private fun codecCallback(texture: SurfaceTexture) = object : MediaCodec.Callback() {
        override fun onInputBufferAvailable(codec: MediaCodec, index: Int) = Unit

        override fun onOutputFormatChanged(codec: MediaCodec, outputFormat: MediaFormat) {
            if (encoder === codec) format = outputFormat
        }

        override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
            if (closed || encoder !== codec) return
            val sample = try {
                try {
                    if (info.size <= 0 || info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) return
                    val bytes = checkNotNull(codec.getOutputBuffer(index)).duplicate()
                    bytes.clear()
                    bytes.limit(info.offset + info.size)
                    bytes.position(info.offset)
                    val data = ByteArray(info.size).also { bytes.get(it) }
                    AvcSample(info.presentationTimeUs, data, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0)
                } finally {
                    codec.releaseOutputBuffer(index, false)
                }
            } catch (error: Exception) {
                encoderError(codec, error)
                return
            }
            acceptSample(sample)
        }

        override fun onError(codec: MediaCodec, error: MediaCodec.CodecException) = encoderError(codec, error)

        private fun encoderError(codec: MediaCodec, error: Exception) {
            if (encoder !== codec || closed) return
            if (!hasDecodableFrame) {
                retryStream(texture, "AVC encoder could not start", error)
            } else {
                fail("Recording stopped because the video encoder failed. Try starting again.", error)
            }
        }
    }

    private fun retryStream(texture: SurfaceTexture, reason: String, error: Exception? = null) {
        Log.w(TAG, reason, error)
        configure(texture)
    }

    private fun acceptSample(sample: AvcSample) {
        val previous = lastFrameUs
        if (previous != null && sample.timeUs <= previous) return
        lastFrameUs = sample.timeUs
        lastFrameArrivalUs = elapsedUs()
        if (previous == null) worker.postDelayed(stallCheck, STALL_CHECK_MS)
        frameRate.add(sample.timeUs)
        val hadHistory = history.firstTimeUs != null
        if (history.add(sample)) hasDecodableFrame = true
        else if (hadHistory) requestKeyframe()
        manual?.let { clip ->
            try { clip.output.append(sample) } catch (_: Exception) {
                manual = null
                runCatching { clip.output.close() }
                saveFailed(clip.file, "Ball recording interrupted. Check available storage.")
            }
        }

        val iterator = pending.iterator()
        while (iterator.hasNext()) {
            val clip = iterator.next()
            clip.sizeBytes += sample.data.size
            if (clip.sizeBytes > CaptureRates.historyBytes(activeFps)) {
                iterator.remove()
                saveFailed(clip.file, "The clip exceeded the recording buffer. Try saving again.")
            } else {
                clip.samples.add(sample)
                if (sample.timeUs >= clip.endUs) {
                    iterator.remove()
                    export(clip)
                }
            }
        }
        refreshStatus()
    }

    private fun requestKeyframe() {
        runCatching { encoder?.setParameters(android.os.Bundle().apply {
            putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
        }) }
    }

    private fun queueSave(destination: File, tappedUs: Long, displayRotation: Int) {
        val last = lastFrameUs
        val output = format
        if (closed || stopped || last == null || output == null) {
            saveFailed(destination, "The camera is still starting. Try again when it is ready.")
            return
        }
        if (pending.size + writing >= MAX_SAVES) {
            saveFailed(destination, "Three clips are already saving. Try again in a moment.")
            return
        }

        val eventUs = when {
            timestampRealtime && abs(last - lastFrameArrivalUs) < MAX_CLOCK_DISTANCE_US -> tappedUs
            lastCaptureArrivalUs != 0L && abs(last - lastCaptureUs) < MAX_CLOCK_DISTANCE_US ->
                lastCaptureUs + (tappedUs - lastCaptureArrivalUs)
            else -> last + (tappedUs - lastFrameArrivalUs)
        }
        val endUs = eventUs + CLIP_HALF_US
        val samples = history.samplesForClip(eventUs, CLIP_HALF_US).toMutableList()
        if (samples.isEmpty()) {
            saveFailed(destination, "This ball is outside the recording buffer.")
            return
        }
        val rotation = (sensorOrientation - displayRotation + 360) % 360
        val clip = PendingClip(destination, endUs, rotation, output, samples)
        if (clip.sizeBytes > CaptureRates.historyBytes(activeFps)) {
            saveFailed(destination, "The clip exceeded the recording buffer. Try saving again.")
            return
        }
        if (last >= endUs) {
            export(clip)
        } else {
            pending.add(clip)
        }
        refreshStatus()
    }

    private fun export(clip: PendingClip) {
        writeClip(clip.file, "The clip could not be saved. Check available storage and try again.") {
            writeAvcClip(clip.file, clip.format, clip.rotation, clip.samples)
        }
    }

    private fun writeClip(file: File, failureMessage: String, write: () -> Unit) {
        writing++
        writer.execute {
            val saved = try {
                write()
                true
            } catch (error: Exception) {
                Log.w(TAG, "Could not write clip", error)
                false
            }
            val complete = Runnable {
                if (saved) listener.onSaved(file) else listener.onSaveFailed(file, failureMessage)
            }
            if (!worker.post {
                    writing--
                    refreshStatus()
                    main.post(complete)
                }) main.post(complete)
        }
    }

    private val stallCheck = object : Runnable {
        override fun run() {
            if (closed || stopped || lastFrameUs == null) return
            if (elapsedUs() - lastFrameArrivalUs > MAX_FRAME_GAP_US) {
                fail("No video is coming from the camera. Try starting again.")
            } else {
                worker.postDelayed(this, STALL_CHECK_MS)
            }
        }
    }

    private fun refreshStatus() {
        if (closed || stopped) return
        val span = (history.lastTimeUs ?: 0) - (history.firstTimeUs ?: 0)
        val warmedUp = format != null && span >= CLIP_HALF_US
        val message = when {
            warmedUp -> "Ready"
            else -> "Buffering video"
        }
        val measured = frameRate.fps?.let { "$it fps" } ?: "… fps"
        val target = if (activeFps == requestedFps) "target $activeFps" else "fallback $activeFps"
        status("$message · $measured · $target", warmedUp)
    }

    private fun status(message: String, ready: Boolean) {
        val value = message to ready
        if (lastStatus == value) return
        lastStatus = value
        main.post { if (!closed) listener.onStatus(message, ready) }
    }

    private fun saveFailed(file: File, message: String) {
        main.post { listener.onSaveFailed(file, message) }
    }

    private fun fail(message: String, error: Exception? = null) {
        if (closed || stopped) return
        if (error != null) Log.w(TAG, message, error)
        stop("Recording stopped before the clip was complete.")
        main.post { if (!closed) listener.onError(message) }
    }

    private fun stop(saveFailure: String) {
        if (stopped) return
        stopped = true
        val activeSession = session
        session = null
        runCatching { activeSession?.close() }
        runCatching { device?.close() }
        device = null
        releaseStream()
        pending.forEach { saveFailed(it.file, saveFailure) }
        pending.clear()
        writer.shutdown()
        thread.quitSafely()
    }

    private fun releaseStream() {
        manual?.let { clip ->
            manual = null
            runCatching { clip.output.close() }
            saveFailed(clip.file, "Camera stopped before the ball could be saved.")
        }
        worker.removeCallbacks(stallCheck)
        runCatching { session?.close() }
        session = null
        val codec = encoder
        encoder = null
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        inputSurface?.release()
        inputSurface = null
        surface?.release()
        surface = null
        format = null
        hasDecodableFrame = false
        lastFrameUs = null
        lastCaptureArrivalUs = 0
        history.clear()
    }

    private fun fitPreview() {
        val size = fittedSize ?: return
        val width = preview.width.toFloat()
        val height = preview.height.toFloat()
        if (width == 0f || height == 0f) return

        // TextureView compensates sensor orientation. Undo its stretch, then rotate for the display.
        val naturalWidth = if (fittedOrientation % 180 == 0) size.width.toFloat() else size.height.toFloat()
        val naturalHeight = if (fittedOrientation % 180 == 0) size.height.toFloat() else size.width.toFloat()
        val rotation = displayRotation()
        val swapsAxes = rotation % 180 != 0
        val rotatedWidth = if (swapsAxes) naturalHeight else naturalWidth
        val rotatedHeight = if (swapsAxes) naturalWidth else naturalHeight
        val scale = min(width / rotatedWidth, height / rotatedHeight)
        val matrix = Matrix().apply {
            postScale(naturalWidth * scale / width, naturalHeight * scale / height, width / 2, height / 2)
            postRotate(-rotation.toFloat(), width / 2, height / 2)
        }
        preview.setTransform(matrix)
    }

    private fun displayRotation(): Int = when (preview.display?.rotation) {
        Surface.ROTATION_90 -> 90
        Surface.ROTATION_180 -> 180
        Surface.ROTATION_270 -> 270
        else -> 0
    }

    private fun elapsedUs(): Long = SystemClock.elapsedRealtimeNanos() / 1_000

    private companion object {
        const val TAG = "RollingCamera"
        const val CLIP_HALF_US = 3_000_000L
        const val MAX_SAVES = 3
        const val MAX_CLOCK_DISTANCE_US = 1_000_000L
        const val MAX_FRAME_GAP_US = 3_000_000L
        const val STALL_CHECK_MS = 1_000L
        const val OPEN_TIMEOUT_MS = 8_000L
        const val STREAM_TIMEOUT_MS = 5_000L
    }
}
