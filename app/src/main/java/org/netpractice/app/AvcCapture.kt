package org.netpractice.app

import android.app.Activity
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.util.Range
import android.util.Size
import java.io.File
import java.nio.ByteBuffer

internal data class AvcMode(
    val size: Size,
    val codecName: String,
    val bitrate: Int,
    val frameRate: Int,
    val fpsRange: Range<Int>,
    val highSpeed: Boolean,
    val profile: Int?,
) {
    fun format(): MediaFormat = MediaFormat.createVideoFormat(MIME, size.width, size.height).apply {
        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
        setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        profile?.let { setInteger(MediaFormat.KEY_PROFILE, it) }
        if (Build.VERSION.SDK_INT >= 29) setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
    }

    companion object {
        private const val MIME = MediaFormat.MIMETYPE_VIDEO_AVC

        fun supportedBy(camera: CameraCharacteristics): List<AvcMode> {
            val map = camera.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                ?: return emptyList()
            val preview = map.getOutputSizes(SurfaceTexture::class.java)?.toSet().orEmpty()
            val sizes = map.getOutputSizes(MediaCodec::class.java).orEmpty()
                .filter { it in preview && it.width <= 1920 && it.height <= 1080 }
                .sortedWith(compareBy<Size> { sizeRank(it) }.thenByDescending { it.width * it.height })

            val ranges = camera.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                .orEmpty().map { it.lower..it.upper }
            val highSpeed = camera.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                ?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO) == true
            val fastSizes = if (highSpeed) runCatching { map.highSpeedVideoSizes.toSet() }
                .getOrDefault(emptySet()) else emptySet()
            val encoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filter { info -> info.isEncoder && info.supportedTypes.any { it.equals(MIME, true) } }
                .filter { Build.VERSION.SDK_INT < 29 || !it.isAlias }
                .sortedByDescending { Build.VERSION.SDK_INT >= 29 && it.isHardwareAccelerated }
                .mapNotNull { info -> runCatching { info.name to info.getCapabilitiesForType(MIME) }.getOrNull() }
                .filter { (_, caps) -> MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface in caps.colorFormats }

            // Keep a sub-30 mode for legacy cameras. Never infer 60/120 from resolution alone.
            val rates = CaptureRates.targets + listOfNotNull(ranges.map { it.last }.filter { it in 1..29 }.maxOrNull())
            val modes = mutableListOf<AvcMode>()
            for (size in sizes) {
                val duration = runCatching {
                    maxOf(map.getOutputMinFrameDuration(MediaCodec::class.java, size),
                        map.getOutputMinFrameDuration(SurfaceTexture::class.java, size))
                }.getOrDefault(0L)
                val fastRanges = if (size in fastSizes) runCatching {
                    map.getHighSpeedVideoFpsRangesFor(size).map { it.lower..it.upper }
                }.getOrDefault(emptyList()) else emptyList()
                for (fps in rates) {
                    val standard = CaptureRates.regularRange(fps, ranges, duration)
                    val fast = CaptureRates.highSpeedRange(fps, fastRanges)
                    if (standard == null && fast == null) continue
                    val (name, caps) = encoders.firstOrNull { (_, caps) ->
                        runCatching {
                            caps.videoCapabilities?.areSizeAndRateSupported(size.width, size.height, fps.toDouble()) == true
                        }.getOrDefault(false)
                    } ?: continue
                    val profile = listOf(
                        MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline,
                        MediaCodecInfo.CodecProfileLevel.AVCProfileConstrainedBaseline,
                    ).firstOrNull { candidate -> caps.profileLevels.any { it.profile == candidate } }
                    val megabits = when {
                        size.width >= 1920 -> if (fps >= 120) 16 else if (fps >= 60) 10 else 6
                        size.width >= 1280 -> if (fps >= 120) 12 else if (fps >= 60) 7 else 4
                        else -> if (fps >= 120) 6 else if (fps >= 60) 4 else 2
                    }
                    val bitrate = checkNotNull(caps.videoCapabilities).bitrateRange.clamp(megabits * 1_000_000)
                    fun add(range: IntRange, constrained: Boolean) {
                        modes.add(AvcMode(size, name, bitrate, fps, Range(range.first, range.last), constrained, profile))
                    }
                    if (standard?.first == fps) add(standard, false)
                    if (fast != null) add(fast, true)
                    if (standard != null && standard.first != fps) add(standard, false)
                }
            }
            return rates.flatMap { rate -> modes.filter { it.frameRate == rate }.take(5) }
        }

        private fun sizeRank(size: Size): Int = when (size) {
            Size(1920, 1080) -> 0
            Size(1280, 720) -> 1
            Size(640, 480) -> 2
            else -> 3
        }
    }
}

internal object CameraChoices {
    fun rearId(manager: CameraManager): String? = manager.cameraIdList.firstOrNull { id ->
        manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) ==
            CameraCharacteristics.LENS_FACING_BACK
    }

    // The settings dialog asks once per label. Probe once per camera / permission state.
    // Recording always rechecks capabilities on the camera worker before opening a stream.
    private data class Catalog(val id: String, val permission: Int, val modes: List<AvcMode>)
    private var catalog: Catalog? = null

    private fun modes(activity: Activity): List<AvcMode> = runCatching {
        val manager = activity.getSystemService(CameraManager::class.java)
        val id = rearId(manager) ?: return emptyList()
        val permission = activity.checkSelfPermission(android.Manifest.permission.CAMERA)
        catalog?.takeIf { it.id == id && it.permission == permission }?.let { return it.modes }
        AvcMode.supportedBy(manager.getCameraCharacteristics(id)).also {
            if (it.isNotEmpty()) catalog = Catalog(id, permission, it)
        }
    }.getOrDefault(emptyList())

    fun supportedFps(activity: Activity): List<Int> {
        val rates = modes(activity).map { it.frameRate }.distinct()
        return rates.filter { it in CaptureRates.targets }.ifEmpty { rates }
    }

    fun describe(activity: Activity, fps: Int): String {
        val size = modes(activity).firstOrNull { it.frameRate == fps }?.size ?: return "$fps fps unavailable"
        return "${size.width} × ${size.height} · $fps fps"
    }
}

/** Stream encoded frames into a private temporary file, publishing only a closed MP4. */
internal class ClipWriter(
    private val destination: File,
    private val format: MediaFormat,
    private val rotation: Int
) : java.io.Closeable {
    private val temporary = File.createTempFile(".pending-", ".mp4.tmp", checkNotNull(destination.parentFile))
    private var muxer: MediaMuxer? = null
    private var track = -1
    private var firstTimeUs = 0L
    private var frames = 0
    val hasVideo: Boolean get() = frames >= 2
    private val info = MediaCodec.BufferInfo()

    fun append(sample: AvcSample) {
        if (frames == 0) {
            if (!sample.keyframe) return
            firstTimeUs = sample.timeUs
            val output = MediaMuxer(temporary.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = output
            output.setOrientationHint(rotation)
            track = output.addTrack(format)
            output.start()
        }
        val flags = if (sample.keyframe) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
        info.set(0, sample.data.size, sample.timeUs - firstTimeUs, flags)
        checkNotNull(muxer).writeSampleData(track, ByteBuffer.wrap(sample.data), info)
        frames++
    }

    fun publish(fallback: List<AvcSample> = emptyList()): File {
        if (!hasVideo && fallback.isNotEmpty()) {
            // A one-frame mux cannot be rewound. Start a fresh temporary file.
            close()
            muxer = null
            writeAvcClip(destination, format, rotation, fallback)
            return destination
        }
        check(hasVideo)
        val output = checkNotNull(muxer)
        output.stop()
        muxer = null
        output.release()
        check(!destination.exists() && temporary.renameTo(destination))
        return destination
    }

    override fun close() {
        try { muxer?.release() } finally { temporary.delete() }
    }
}

internal fun writeAvcClip(destination: File, format: MediaFormat, rotation: Int, samples: List<AvcSample>) {
    check(samples.size >= 2 && samples.first().keyframe)
    ClipWriter(destination,format,rotation).use { output ->
        samples.forEach(output::append)
        output.publish()
    }
}
