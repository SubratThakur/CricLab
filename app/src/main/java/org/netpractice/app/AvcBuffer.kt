package org.netpractice.app

internal data class AvcSample(val timeUs: Long, val data: ByteArray, val keyframe: Boolean)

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
    fun samplesForClip(eventUs: Long, halfUs: Long): List<AvcSample> {
        val first = firstTimeUs ?: return emptyList()
        if (eventUs < first) return emptyList()
        val startUs = maxOf(first, eventUs - halfUs)
        val keyframe = keyframes.last { it <= startUs }
        val endUs = eventUs + halfUs
        return samples.filter { it.timeUs in keyframe..endUs }
    }

    fun clear() {
        samples.clear()
        keyframes.clear()
        sizeBytes = 0
    }
}
