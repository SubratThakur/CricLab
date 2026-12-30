package org.netpractice.app

import java.io.File

internal data class AvcSample(val timeUs: Long, val data: ByteArray, val keyframe: Boolean)

internal object ClipTiming {
    const val WARMUP_US = 1_500_000L
    const val LEAD_US = 3_000_000L
    const val MAX_LEAD_US = 5_000_000L
    // The normal tail also defines the anchor for legacy clips.
    const val TAIL_US = 3_000_000L
    const val ANALYSIS_LEAD_MS = 1_200L

    // Near startup a preview timestamp can be slightly older than the frame that
    // unlocked capture. Accept it when the full analysis window is available.
    fun automaticMarkerMs(durationMs: Long): Long {
        val marker = durationMs - TAIL_US / 1_000L
        require(marker in ANALYSIS_LEAD_MS..12_000L)
        return marker
    }

}

internal val File.swingAnchor get() = File(parentFile, "$name.anchor")

internal fun File.automaticMarkerMs(durationMs: Long): Long {
    if (!name.endsWith("-swing.mp4") || !swingAnchor.isFile) return ClipTiming.automaticMarkerMs(durationMs)
    val marker = swingAnchor.readText().toLong()
    require(marker in ClipTiming.ANALYSIS_LEAD_MS..12_000L && durationMs - marker >= 800L)
    return marker
}

/** Trim only at a sync frame. Preserve the full analysis lead even if a very
 * short interval or a missing keyframe forces part of the preceding shot to remain. */
internal fun MutableList<AvcSample>.startAfterSwing(previousUs: Long, eventUs: Long) {
    val latest = eventUs - ClipTiming.ANALYSIS_LEAD_MS * 1_000L
    val first = indexOfFirst { it.keyframe && it.timeUs in (previousUs + 500_000L)..latest }
    var start = if (first >= 0) first else indexOfLast { it.keyframe && it.timeUs in (previousUs + 1)..latest }
    // A missed delivery can leave a long gap between marks. Avoid carrying its
    // swing into the next clip when a later sync frame still gives 3 s of setup.
    if (start >= 0 && eventUs - this[start].timeUs > ClipTiming.LEAD_US + 1_500_000L) {
        val normal = indexOfLast { it.keyframe && it.timeUs <= eventUs - ClipTiming.LEAD_US }
        if (normal > start) start = normal
    }
    if (start > 0) subList(0, start).clear()
}

/** The next bowler mark can arrive during follow-through. Keep the full analysis
 * window, with a margin, and avoid trimming across dropped frames. */
internal fun MutableList<AvcSample>.endBeforeSwing(firstUs: Long, nextUs: Long): Boolean {
    val gap = nextUs - firstUs
    if (gap !in 1_250_000L..ClipTiming.TAIL_US || isEmpty() ||
        firstUs - first().timeUs < ClipTiming.ANALYSIS_LEAD_MS * 1_000L) return false
    val cut = firstUs + maxOf(1_000_000L, gap / 2)
    val end = indexOfFirst { it.timeUs >= cut }
    if (end < 0 || this[end].timeUs >= nextUs - 125_000L) return false
    subList(end + 1, size).clear()
    return true
}

/** Under bitrate pressure, give back only whole GOPs added by the longer lead-in. */
internal fun MutableList<AvcSample>.dropExtraLead(eventUs: Long): Long {
    val baseline = indexOfLast { it.keyframe && it.timeUs <= eventUs - ClipTiming.LEAD_US }
    if (baseline <= 0) return 0
    val extra = subList(0, baseline)
    val bytes = extra.sumOf { it.data.size.toLong() }
    extra.clear()
    return bytes
}

/** Encoded history. Evict complete groups of pictures so the head always decodes. */
internal class AvcBuffer(
    private val maxDurationUs: Long = 8_000_000,
    private val maxBytes: Int = 12 * 1024 * 1024,
) {
    private val samples = ArrayDeque<AvcSample>()
    private val keyframes = ArrayDeque<Long>()
    private var sizeBytes = 0L

    val firstTimeUs: Long? get() = samples.firstOrNull()?.timeUs
    val lastTimeUs: Long? get() = samples.lastOrNull()?.timeUs

    fun add(sample: AvcSample): Boolean {
        val last = lastTimeUs
        if (last == null && !sample.keyframe || last != null && sample.timeUs <= last) return false

        samples.addLast(sample)
        sizeBytes += sample.data.size
        if (sample.keyframe) keyframes.addLast(sample.timeUs)

        val cutoff = sample.timeUs - maxDurationUs
        while (keyframes.size > 1 && (keyframes[1] <= cutoff || sizeBytes > maxBytes)) {
            keyframes.removeFirst()
            val firstKeyframe = keyframes.first()
            while (samples.first().timeUs < firstKeyframe) {
                sizeBytes -= samples.removeFirst().data.size
            }
        }
        if (sizeBytes > maxBytes) clear()
        return samples.isNotEmpty()
    }

    /** A late observation can use the retained pre-roll as long as the delivery is still present. */
    fun samplesForClip(eventUs: Long, leadUs: Long, tailUs: Long = leadUs): List<AvcSample> {
        val first = firstTimeUs ?: return emptyList()
        if (eventUs < first) return emptyList()
        val startUs = maxOf(first, eventUs - leadUs)
        val keyframe = keyframes.last { it <= startUs }
        val endUs = eventUs + tailUs
        return samples.filter { it.timeUs in keyframe..endUs }
    }

    /** Recover a short manual recording when the requested sync frame arrived too late. */
    fun manualFallback(startUs: Long): List<AvcSample> {
        val end = lastTimeUs ?: return emptyList()
        if (end <= startUs) return emptyList()
        val sync = keyframes.lastOrNull { it <= startUs } ?: return emptyList()
        if (startUs - sync > 2_000_000L) return emptyList()
        return samples.filter { it.timeUs >= sync }
    }

    fun clear() {
        samples.clear()
        keyframes.clear()
        sizeBytes = 0
    }
}
