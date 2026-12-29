package org.netpractice.app

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** Desktop replay of the production detector with user-supplied raw 16 kHz mono PCM. */
fun main(args: Array<String>) {
    require(args.size == 1 || args.size == 8) {
        "Usage: AudioReplayKt input.pcm [calibration.pcm release1 hit1 release2 hit2 release3 hit3] (times in ms)"
    }
    if (args.size == 1) {
        println("time_ms,low_share,high_share,tail_share")
        replay(File(args[0])) { sample ->
            println("${sample.timeNanos / NANOS_PER_MS},${sample.lowShare},${sample.highShare},${sample.tailShare}")
        }
        return
    }

    val training = mutableListOf<ImpactSample>()
    replay(File(args[1])) { training.add(it) }
    val labeled = args.drop(2).map { timestamp ->
        val expected = timestamp.toLong() * NANOS_PER_MS
        val closest = training.minByOrNull { abs(it.timeNanos - expected) }
        checkNotNull(closest?.takeIf { abs(it.timeNanos - expected) <= 30 * NANOS_PER_MS }) {
            "No calibration transient within 30 ms of $timestamp ms"
        }
    }
    val calibration = checkNotNull(AudioCalibration.create(labeled.filterIndexed { i, _ -> i % 2 == 0 },
        labeled.filterIndexed { i, _ -> i % 2 == 1 })) { "Calibration transients were unclear" }
    val detector = ImpactPairDetector(calibration)
    fun expire(timeNanos: Long) {
        detector.takeUnpairedClick(timeNanos)?.let { println("${it / NANOS_PER_MS},") }
    }

    println("release_ms,contact_ms")
    val endNanos = replay(File(args[0])) { sample ->
        expire(sample.timeNanos)
        detector.accept(sample)?.let {
            println("${it.machineTimeNanos / NANOS_PER_MS},${it.batTimeNanos / NANOS_PER_MS}")
        }
    }
    expire(endNanos - ImpulseDetector.LOOKBACK_NANOS)
}

private fun replay(file: File, onImpulse: (ImpactSample) -> Unit): Long {
    val detector = ImpulseDetector()
    val pcm = ShortArray(ImpulseDetector.SAMPLE_RATE / 50)
    val bytes = ByteArray(pcm.size * Short.SIZE_BYTES)
    val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    var timeNanos = 0L
    file.inputStream().buffered().use { input ->
        while (true) {
            val size = input.readNBytes(bytes, 0, bytes.size)
            if (size == 0) break
            require(size % Short.SIZE_BYTES == 0) { "Incomplete PCM sample in ${file.name}" }
            val count = size / Short.SIZE_BYTES
            buffer.rewind()
            for (index in 0 until count) pcm[index] = buffer.short
            detector.accept(pcm, count, timeNanos, onImpulse)
            timeNanos += count * ImpulseDetector.NANOS_PER_SAMPLE
        }
    }
    return timeNanos
}
