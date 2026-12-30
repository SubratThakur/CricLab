package org.netpractice.app

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraConstrainedHighSpeedCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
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
    diagnosticFile: File? = null,
) : WicketLens {
    interface Listener {
        fun onStatus(message: String, ready: Boolean)
        fun onPreviewReady() {}
        fun onStability(detail: String) {}
        fun onSaved(file: File)
        fun onSaveFailed(file: File, message: String)
        fun onError(message: String)
        fun onDiagnostic(file: File, state: String, startNanos: Long, durationUs: Long, detail: String) {}
    }

    private class PendingClip(
        val file: File,
        val eventUs: Long,
        val rotation: Int,
        val format: MediaFormat,
        val samples: MutableList<AvcSample>,
    ) {
        val endUs = eventUs + ClipTiming.TAIL_US
        var sizeBytes: Long = samples.sumOf { it.data.size.toLong() }
    }

    private data class ManualClip(val file: File, val output: ClipWriter, val startUs: Long)

    private enum class ZoomControl { CROP, RATIO }

    private class FramingChange(
        val control: ZoomControl,
        val expected: FramingCrop,
        val geometry: SensorFraming?,
        val previousRegion: Rect?,
        val previousRatio: Float?,
        val result: (FramingCrop?) -> Unit,
    ) {
        val tag = Any()
        val confirmation = FramingConfirmation()
        var timestampUs = 0L
        var viewChanged = false
    }

    private val cameraManager = activity.getSystemService(CameraManager::class.java)
    private val displayManager = activity.getSystemService(DisplayManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("netpractice-camera").apply { start() }
    private val worker = Handler(thread.looper)
    private val writer = Executors.newSingleThreadExecutor()
    private val diagnostic = diagnosticFile?.let { destination ->
        DiagnosticRecorder(destination) { file, state, start, duration, detail ->
            main.post { listener.onDiagnostic(file, state, start, duration, detail) }
        }
    }
    private var initialRotation = 0
    private var history = AvcBuffer()
    private var frameRate = EncodedFrameRate()
    private var activeFps = 0
    private val pending = mutableListOf<PendingClip>()
    private var lastSwingUs: Long? = null
    private var writing = 0
    // Accessed exclusively by the camera worker. Manual clips never accumulate in RAM.
    private var manual: ManualClip? = null

    @Volatile private var closed = false
    private var started = false
    private var fittedSize: Size? = null
    private var fittedOrientation = 0
    private var stopped = false
    private var device: CameraDevice? = null
    @Volatile override var framingLimit = 1f
        private set
    @Volatile override var freeformCrop = false
        private set
    private var scalerLimit = 1f
    private var ratioLimit = 1f
    private var supportsRatio = false
    private var scalerFreeform = false
    private var zoomControl: ZoomControl? = null
    private var streamSize: Size? = null
    private var currentCrop = FramingCrop.FULL
    private var framingChange: FramingChange? = null
    private var framingBoundaryUs = Long.MIN_VALUE
    private var streamRequest: CaptureRequest.Builder? = null
    private var requestedStability = CaptureStability.DEFAULT
    private var stabilityCheckUs = 0L
    private var lastStability = ""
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
        initialRotation = currentDisplayRotation()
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

    fun saveClip(destination: File, eventNanos: Long, leadInUs: Long) {
        // Translate the original observation into the encoder clock after any UI / disk work.
        val tappedUs = elapsedUs() - (System.nanoTime() - eventNanos) / 1000L
        val rotation = displayRotation()
        if (closed || !worker.post { queueSave(destination, tappedUs, rotation, leadInUs) }) {
            listener.onSaveFailed(destination, "Start the camera before saving a clip.")
        }
    }

    fun startBall(file: File) {
        val rotation = displayRotation()
        if (closed || !worker.post {
                try {
                    check(!closed && !stopped && manual == null && framingChange == null)
                    val startUs = checkNotNull(lastFrameUs)
                    val output = ClipWriter(file, checkNotNull(format), (sensorOrientation - rotation + 360) % 360)
                    manual = ManualClip(file, output, startUs)
                    // Request a clean decoding boundary. Some encoders wait for the next periodic keyframe.
                    requestKeyframe()
                } catch (_: Exception) { saveFailed(file, "Could not start recording. Check storage and try again.") }
            }) listener.onSaveFailed(file, "Camera unavailable.")
    }

    fun stopBall() {
        worker.post {
            val clip = manual ?: return@post
            manual = null
            val fallback = if (clip.output.hasVideo) emptyList() else history.manualFallback(clip.startUs)
            writeClip(clip.file, "Could not save this ball. Check storage and allow a full swing before stopping.") {
                clip.output.use { it.publish(fallback) }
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
            scalerLimit = camera.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM)
                ?.takeIf { it.isFinite() }?.coerceAtLeast(1f) ?: 1f
            scalerFreeform = camera.get(CameraCharacteristics.SCALER_CROPPING_TYPE) ==
                CameraCharacteristics.SCALER_CROPPING_TYPE_FREEFORM
            if (Build.VERSION.SDK_INT >= 30) {
                val range = camera.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
                if (range != null && 1f in range.lower..range.upper && range.upper.isFinite()) {
                    supportsRatio = true
                    ratioLimit = range.upper.coerceAtLeast(1f)
                }
            }
            sensorOrientation = camera.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
            // Freeze the transform for this session before any encoder or crop request.
            initialRotation = portraitDisplayRotation(sensorOrientation, initialRotation)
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
            streamSize = size
            val preferredControl = when {
                scalerFreeform && scalerLimit > 1f && !mode.highSpeed -> ZoomControl.CROP
                ratioLimit > 1f -> ZoomControl.RATIO
                scalerLimit > 1f -> ZoomControl.CROP
                else -> null
            }
            selectZoomControl(preferredControl)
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
                    (preview.parent as? RecordingFrame)?.setStream(size.width, size.height)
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
                        for (option in stabilityOptions(mode)) {
                            try {
                                val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                                    addTarget(previewSurface)
                                    addTarget(recordingSurface)
                                    applyCaptureSettings(this, mode)
                                    applyStability(this, option)
                                }
                                submit(configured,request.build())
                                streamRequest = request
                                requestedStability = option
                                lastStability = ""
                                stabilityCheckUs = elapsedUs() + 1_000_000
                                break
                            } catch (error: IllegalArgumentException) {
                                if (option == CaptureStability.DEFAULT) throw error
                                Log.w(TAG, "Unsupported stabilization request $option")
                            }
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

    private fun submit(active: CameraCaptureSession, request: CaptureRequest) {
        val captureCallback = callbackFor(active)
        if (active is CameraConstrainedHighSpeedCaptureSession) {
            active.setRepeatingBurst(active.createHighSpeedRequestList(request), captureCallback, worker)
        } else active.setRepeatingRequest(request, captureCallback, worker)
    }

    private fun selectZoomControl(control: ZoomControl?) {
        zoomControl = control
        freeformCrop = control == ZoomControl.CROP && scalerFreeform
        framingLimit = when (control) {
            ZoomControl.CROP -> scalerLimit
            ZoomControl.RATIO -> ratioLimit
            null -> 1f
        }
    }

    /** The preview and AVC surfaces use the same size and the same camera crop request. */
    override fun frameWicket(crop: FramingCrop, result: (FramingCrop?) -> Unit) {
        val rotation = displayRotation()
        if (!worker.post {
                beginFraming(crop, rotation, result)
            }) result(null)
    }

    private fun beginFraming(crop: FramingCrop, rotation: Int, result: (FramingCrop?) -> Unit) {
        val active = session
        val builder = streamRequest
        val control = zoomControl
        if (closed || stopped || active == null || builder == null || control == null ||
            framingChange != null || manual != null || pending.isNotEmpty() ||
            crop.zoom > framingLimit + .001f) {
            main.post { result(null) }
            return
        }
        val geometry = sensorGeometry(builder, rotation)
        val previousRatio = if (Build.VERSION.SDK_INT >= 30) builder.get(CaptureRequest.CONTROL_ZOOM_RATIO) else null
        val previousRegion = builder.get(CaptureRequest.SCALER_CROP_REGION)
        val requested = if (freeformCrop) crop else FramingCrop.centered(crop.zoom)
        val sensorRegion = if (control == ZoomControl.CROP) geometry?.request(requested, scalerLimit) else null
        val expected = if (sensorRegion == null) requested else checkNotNull(geometry).upright(sensorRegion)
        val change = FramingChange(control, expected, geometry, previousRegion, previousRatio, result)
        try {
            when (control) {
                ZoomControl.CROP -> {
                    checkNotNull(sensorRegion)
                    if (Build.VERSION.SDK_INT >= 30 && supportsRatio) builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, 1f)
                    builder.set(CaptureRequest.SCALER_CROP_REGION, Rect(sensorRegion.left, sensorRegion.top,
                        sensorRegion.right, sensorRegion.bottom))
                }
                ZoomControl.RATIO -> if (Build.VERSION.SDK_INT >= 30) {
                    builder.set(CaptureRequest.SCALER_CROP_REGION, null)
                    builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, requested.zoom.coerceAtMost(ratioLimit))
                }
            }
            builder.setTag(change.tag)
            submit(active, builder.build())
            builder.setTag(null)
            framingChange = change
            stabilityCheckUs = elapsedUs() + 1_000_000
            worker.postDelayed({
                if (framingChange === change) {
                    val actual = change.confirmation.settled()
                    if (actual != null && !actual.near(currentCrop, .05f) && actual.contains(change.expected, .04f))
                        finishFraming(change, actual)
                    else rejectFraming(active, builder, change, "Camera did not confirm the requested crop")
                }
            }, FRAMING_TIMEOUT_MS)
        } catch (error: Exception) {
            rejectFraming(active, builder, change, "Camera could not set the requested crop", error)
        }
    }

    private fun sensorGeometry(builder: CaptureRequest.Builder, rotation: Int): SensorFraming? {
        val camera = characteristics ?: return null
        val size = streamSize ?: return null
        val uncorrected = if (Build.VERSION.SDK_INT >= 28 &&
            builder.get(CaptureRequest.DISTORTION_CORRECTION_MODE) == CaptureRequest.DISTORTION_CORRECTION_MODE_OFF)
            camera.get(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE) else null
        val active = uncorrected ?: camera.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return null
        return SensorFraming(SensorRect(active.left, active.top, active.right, active.bottom),
            size.width.toFloat() / size.height, (sensorOrientation - rotation + 360) % 360)
    }

    private fun rejectFraming(active: CameraCaptureSession, builder: CaptureRequest.Builder,
                              change: FramingChange, message: String, error: Exception? = null) {
        framingChange = null
        builder.setTag(null)
        if (Build.VERSION.SDK_INT >= 30 && supportsRatio) builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, change.previousRatio)
        builder.set(CaptureRequest.SCALER_CROP_REGION, change.previousRegion)
        runCatching { submit(active, builder.build()) }
            .onFailure { Log.w(TAG, "The previous framing request could not be restored", it) }
        if (change.viewChanged) resetFramingHistory(0L)
        Log.w(TAG, "$message at $activeFps fps", error)
        if (change.control == ZoomControl.CROP) scalerLimit = 1f else ratioLimit = 1f
        selectZoomControl(when {
            scalerLimit > 1f -> ZoomControl.CROP
            ratioLimit > 1f -> ZoomControl.RATIO
            else -> null
        })
        main.post { change.result(null) }
    }

    private fun finishFraming(change: FramingChange, actual: FramingCrop) {
        framingChange = null
        if (!actual.near(currentCrop, .025f)) {
            currentCrop = actual
            resetFramingHistory(change.timestampUs)
        }
        main.post { change.result(actual) }
    }

    private fun resetFramingHistory(timestampUs: Long) {
        history.clear()
        val last = lastFrameUs ?: 0
        // The encoder can still emit a few buffers from the previous camera request.
        framingBoundaryUs = if (timestampUs > 0L && abs(timestampUs - last) < MAX_CLOCK_DISTANCE_US)
            timestampUs else last + FRAMING_ENCODER_SETTLE_US
        requestKeyframe()
        refreshStatus()
    }

    private fun stabilityOptions(mode: AvcMode): List<CaptureStability> {
        val eis = characteristics?.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
        val ois = characteristics?.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
        return CaptureStability.choices(mode.frameRate, mode.highSpeed,
            Build.VERSION.SDK_INT >= 33 && eis?.contains(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION) == true,
            ois?.contains(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON) == true)
    }

    private fun applyStability(builder: CaptureRequest.Builder, option: CaptureStability) {
        when (option) {
            CaptureStability.PREVIEW -> if (Build.VERSION.SDK_INT >= 33) {
                // Camera2 coordinates the optical hardware for preview stabilization.
                builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION)
            }
            CaptureStability.OPTICAL -> {
                builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
                builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON)
            }
            CaptureStability.DEFAULT -> {
                if (characteristics?.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
                        ?.contains(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF) == true)
                    builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
            }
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

    // Constrained sessions can forward callbacks through a different session wrapper.
    // Bind callbacks to the owner here so results from replaced streams are still discarded.
    private fun callbackFor(owner: CameraCaptureSession) = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
            if (closed || owner !== this@RollingCamera.session) return
            val change = framingChange
            if (change != null && request.tag === change.tag) {
                val actual = when (change.control) {
                    ZoomControl.RATIO -> if (Build.VERSION.SDK_INT >= 30)
                        result.get(CaptureResult.CONTROL_ZOOM_RATIO)?.takeIf { it.isFinite() && it >= 1f }
                            ?.let(FramingCrop::centered) else null
                    ZoomControl.CROP -> result.get(CaptureResult.SCALER_CROP_REGION)
                        ?.takeIf { it.width() > 0 && it.height() > 0 }?.let {
                            change.geometry?.upright(SensorRect(it.left, it.top, it.right, it.bottom))
                        }
                }
                if (actual != null) {
                    if (!actual.near(currentCrop, .025f)) change.viewChanged = true
                    change.timestampUs = (result.get(CaptureResult.SENSOR_TIMESTAMP) ?: 0L) / 1_000
                    change.confirmation.observe(actual, change.timestampUs.takeIf { it > 0L } ?: elapsedUs())
                    val settled = change.confirmation.settled()
                    if (settled != null && settled.near(change.expected, .05f)) finishFraming(change, settled)
                }
            }
            if (elapsedUs() < stabilityCheckUs) return
            stabilityCheckUs = elapsedUs() + 2_000_000
            val video = result.get(CaptureResult.CONTROL_VIDEO_STABILIZATION_MODE)
            val optical = result.get(CaptureResult.LENS_OPTICAL_STABILIZATION_MODE)
            val current = when {
                video == CaptureResult.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION -> "Preview and video"
                video == CaptureResult.CONTROL_VIDEO_STABILIZATION_MODE_ON -> "Video"
                optical == CaptureResult.LENS_OPTICAL_STABILIZATION_MODE_ON -> "Optical"
                video == null && optical == null -> "Unreported"
                else -> "Off"
            }
            if (current == lastStability) return
            lastStability = current
            val message = "Stabilization $current - requested ${requestedStability.label} at $activeFps fps"
            main.post { if (!closed) listener.onStability(message) }
        }

        override fun onCaptureStarted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            timestamp: Long,
            frameNumber: Long,
        ) {
            if (owner === this@RollingCamera.session) {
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
        if (sample.timeUs >= framingBoundaryUs) {
            val hadHistory = history.firstTimeUs != null
            if (history.add(sample)) {
                if (!hasDecodableFrame) {
                    hasDecodableFrame = true
                    main.post { if (!closed) listener.onPreviewReady() }
                }
            } else if (hadHistory) requestKeyframe()
        }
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
            val limit = CaptureRates.historyBytes(activeFps)
            if (clip.sizeBytes > limit) {
                clip.sizeBytes -= clip.samples.dropExtraLead(clip.eventUs)
            }
            if (clip.sizeBytes > limit) {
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
        diagnostic?.let { recorder ->
            val output = format ?: return
            val frameNanos = System.nanoTime() + (sample.timeUs - encoderTimeUs(elapsedUs())) * 1_000L
            recorder.offer(sample, output, (sensorOrientation - initialRotation + 360) % 360, frameNanos)
        }
    }

    private fun encoderTimeUs(elapsed: Long): Long {
        val last = checkNotNull(lastFrameUs)
        return when {
            timestampRealtime && abs(last - lastFrameArrivalUs) < MAX_CLOCK_DISTANCE_US -> elapsed
            lastCaptureArrivalUs != 0L && abs(last - lastCaptureUs) < MAX_CLOCK_DISTANCE_US ->
                lastCaptureUs + (elapsed - lastCaptureArrivalUs)
            else -> last + (elapsed - lastFrameArrivalUs)
        }
    }

    private fun requestKeyframe() {
        runCatching { encoder?.setParameters(android.os.Bundle().apply {
            putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
        }) }
    }

    private fun queueSave(destination: File, tappedUs: Long, displayRotation: Int, leadInUs: Long) {
        val last = lastFrameUs
        val output = format
        if (closed || stopped || last == null || output == null) {
            saveFailed(destination, "The camera is still starting. Try again when it is ready.")
            return
        }
        if (framingChange != null || encoderTimeUs(tappedUs) < framingBoundaryUs) {
            saveFailed(destination, "Camera framing changed. Wait for the next ball.")
            return
        }
        if (pending.size + writing >= MAX_SAVES) {
            saveFailed(destination, "Three clips are already saving. Try again in a moment.")
            return
        }

        val eventUs = encoderTimeUs(tappedUs)
        val samples = history.samplesForClip(eventUs, leadInUs, ClipTiming.TAIL_US).toMutableList()
        if (samples.isEmpty()) {
            saveFailed(destination, "This ball is outside the recording buffer.")
            return
        }
        // Only two independently confirmed bowler swings can shorten a recording.
        // Backup taps, recovery and machine calibration retain their normal windows.
        val swing = destination.name.endsWith("-swing.mp4")
        val previous = lastSwingUs?.takeIf { swing && it < eventUs }
        if (previous != null) samples.startAfterSwing(previous, eventUs)
        val rotation = (sensorOrientation - displayRotation + 360) % 360
        val clip = PendingClip(destination, eventUs, rotation, output, samples)
        if (clip.sizeBytes > CaptureRates.historyBytes(activeFps)) {
            saveFailed(destination, "The clip exceeded the recording buffer. Try saving again.")
            return
        }
        if (previous != null) {
            val prior = pending.firstOrNull { it.eventUs == previous && it.file.name.endsWith("-swing.mp4") }
            if (prior != null && prior.samples.endBeforeSwing(previous, eventUs)) {
                pending.remove(prior)
                export(prior, shortened = true)
            }
        }
        if (swing) lastSwingUs = eventUs
        if (last >= clip.endUs) {
            export(clip)
        } else {
            pending.add(clip)
        }
        refreshStatus()
    }

    private fun export(clip: PendingClip, shortened: Boolean = false) {
        writeClip(clip.file, "The clip could not be saved. Check available storage and try again.") {
            try {
                // Publish the marker before the MP4 becomes visible to the analysis queue.
                if (shortened) {
                    clip.file.swingAnchor.writeText(((clip.eventUs - clip.samples.first().timeUs) / 1_000L).toString())
                }
                writeAvcClip(clip.file, clip.format, clip.rotation, clip.samples)
            } finally {
                if (shortened && !clip.file.isFile) clip.file.swingAnchor.delete()
            }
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
        val warmedUp = format != null && span >= ClipTiming.WARMUP_US
        val message = when {
            warmedUp -> "Ready"
            else -> "Ready in ${((ClipTiming.WARMUP_US - span).coerceAtLeast(1L) + 999_999L) / 1_000_000L} s"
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
        diagnostic?.close()
        val activeSession = session
        session = null
        runCatching { activeSession?.close() }
        runCatching { device?.close() }
        device = null
        releaseStream()
        pending.forEach { saveFailed(it.file, saveFailure) }
        pending.clear()
        lastSwingUs = null
        writer.shutdown()
        thread.quitSafely()
    }

    private fun releaseStream() {
        streamRequest = null
        framingChange?.let { change -> main.post { change.result(null) } }
        framingChange = null
        currentCrop = FramingCrop.FULL
        framingBoundaryUs = Long.MIN_VALUE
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

    private fun displayRotation(): Int = initialRotation

    private fun currentDisplayRotation(): Int = when (preview.display?.rotation) {
        Surface.ROTATION_90 -> 90
        Surface.ROTATION_180 -> 180
        Surface.ROTATION_270 -> 270
        else -> 0
    }

    private fun elapsedUs(): Long = SystemClock.elapsedRealtimeNanos() / 1_000

    private companion object {
        const val TAG = "RollingCamera"
        const val MAX_SAVES = 3
        const val MAX_CLOCK_DISTANCE_US = 1_000_000L
        const val MAX_FRAME_GAP_US = 3_000_000L
        const val STALL_CHECK_MS = 1_000L
        const val OPEN_TIMEOUT_MS = 8_000L
        const val STREAM_TIMEOUT_MS = 5_000L
        const val FRAMING_TIMEOUT_MS = 1_500L
        const val FRAMING_ENCODER_SETTLE_US = 250_000L
    }
}
