package org.netpractice.app

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

fun main() {
    checkImpulseDetection()
    checkWeakClickUnderMotorHum()
    checkStreamDiscontinuity()
    checkCalibrationPairs()
    checkCalibrationAgainstCompetingSounds()
    checkScoring()
    checkReadyRelease()
    println("PASS: impulse filtering, three-pair calibration, timing, hit and miss classification")
}

private fun checkImpulseDetection() {
    val sampleRate = ImpulseDetector.SAMPLE_RATE
    val pcm = ShortArray(sampleRate * 3)
    val random = Random(15)
    for (index in pcm.indices) pcm[index] = random.nextInt(-32, 33).toShort()

    fun burst(ms: Int, lengthMs: Int, frequency: Double, amplitude: Double, tailMs: Double?) {
        val start = ms * sampleRate / 1000
        repeat(lengthMs * sampleRate / 1000) { i ->
            val timeMs = i * 1000.0 / sampleRate
            val envelope = if (tailMs == null) 1.0 else exp(-timeMs / tailMs)
            val wave = sin(i * 2 * PI * frequency / sampleRate)
            pcm[start + i] = (pcm[start + i] + amplitude * wave * envelope)
                .toInt().coerceIn(-32768, 32767).toShort()
        }
    }

    burst(300, 180, 1300.0, 1200.0, null) // sustained motor or voice tone
    burst(850, 20, 4100.0, 7200.0, 2.0) // click
    burst(1390, 38, 420.0, 9500.0, 5.5) // bat
    burst(2080, 30, 3000.0, 140_000.0, 13.0) // overloaded input

    val detector = ImpulseDetector()
    val found = mutableListOf<ImpactSample>()
    for (offset in pcm.indices step 203) {
        val end = minOf(offset + 203, pcm.size)
        val part = pcm.copyOfRange(offset, end)
        detector.accept(part, part.size, offset * ImpulseDetector.NANOS_PER_SAMPLE) { found += it }
    }
    check(found.size == 2) { "Detected onsets (ms): ${found.map { it.timeNanos / NANOS_PER_MS }}" }
    check(found[0].timeNanos / NANOS_PER_MS in 845..855)
    check(found[1].timeNanos / NANOS_PER_MS in 1385..1395)
    check(found[0].highShare > found[1].highShare + 0.3)
    check(found[1].lowShare > found[0].lowShare + 0.4)
}

private fun checkStreamDiscontinuity() {
    val detector = ImpulseDetector()
    val found = mutableListOf<ImpactSample>()
    val frame = ImpulseDetector.SAMPLE_RATE / 200
    val silence = ShortArray(frame * 20)
    detector.accept(silence, silence.size, 0) { found += it }
    // Start an impulse but interrupt its 40 ms analysis window.
    val impulse = ShortArray(frame) { i -> if (i % 2 == 0) 8000 else -8000 }
    detector.accept(impulse, impulse.size, silence.size * ImpulseDetector.NANOS_PER_SAMPLE) { found += it }
    detector.accept(silence, silence.size, 2_000 * NANOS_PER_MS) { found += it }
    check(found.isEmpty()) { "An interrupted impulse must not cross a stream gap" }
    var rejected = false
    try { detector.accept(silence, silence.size + 1, 3_000 * NANOS_PER_MS) {} }
    catch (_: IllegalArgumentException) { rejected = true }
    check(rejected)
}

private fun checkWeakClickUnderMotorHum() {
    val rate = ImpulseDetector.SAMPLE_RATE
    val pcm = ShortArray(rate * 2) { index ->
        val hum = 750 * sin(index * 2 * PI * 310 / rate)
        val elapsed = index * 1000.0 / rate - 650
        val click = if (elapsed >= 0) 4750 * sin(elapsed * 2 * PI * 4.1) * exp(-elapsed / 2) else 0.0
        (hum + click).toInt().toShort()
    }
    val found = mutableListOf<ImpactSample>()
    ImpulseDetector().accept(pcm, pcm.size, 0) { found += it }
    check(found.size == 1 && found.single().timeNanos / NANOS_PER_MS in 645..655) { "$found" }
    check(found.single().highShare > 0.55)
}

private fun event(ms: Long, low: Double, high: Double, tail: Double = 0.04) =
    ImpactSample(ms * NANOS_PER_MS, low, high, tail)

private fun click(ms: Long) = event(ms, 0.09, 0.71)
private fun hit(ms: Long) = event(ms, 0.77, 0.07)
private fun noise(ms: Long) = event(ms, 0.36, 0.35, 0.27)

private fun checkCalibrationPairs() {
    val collector = CalibrationTrial { it == 100 * NANOS_PER_MS }
    collector.accept(click(100))
    collector.accept(hit(99))
    collector.accept(noise(170)) // too early for contact
    collector.accept(hit(510))
    collector.accept(hit(2800)) // outside this trial
    check(collector.finishThrough(1600 * NANOS_PER_MS, Long.MAX_VALUE) == null)
    check(collector.finishThrough(1601 * NANOS_PER_MS, Long.MAX_VALUE) == listOf(CalibrationPair(click(100), hit(510))))

    val crowded = CalibrationTrial()
    repeat(9) { crowded.accept(click(200 + it * 100L)) }
    check(crowded.finishThrough(1800 * NANOS_PER_MS, Long.MAX_VALUE)?.isEmpty() == true)
}

private fun checkCalibrationAgainstCompetingSounds() {
    val trials = (0L..2L).map { trial ->
        val origin = trial * 3200
        val release = origin + 430
        val collector = CalibrationTrial { it <= release * NANOS_PER_MS }
        collector.accept(event(origin + 100, 0.30 + trial * 0.21, 0.13 + trial * 0.18)) // taps before release
        collector.accept(click(release))
        collector.accept(event(origin + 720, 0.38 + trial * 0.20, 0.27 - trial * 0.10)) // variable bounces
        collector.accept(hit(origin + 880 + trial * 10))
        checkNotNull(collector.finishThrough((origin + 2000) * NANOS_PER_MS, Long.MAX_VALUE))
    }
    val profile = checkNotNull(AudioCalibration.fromTrials(trials))
    check(profile.travelNanos == 460 * NANOS_PER_MS)
    check(profile.classify(click(10_000)) == ImpactKind.MACHINE)
    check(profile.classify(hit(10_460)) == ImpactKind.BAT)

    val ambiguous = (0L..2L).map { trial ->
        val origin = trial * 3200
        listOf(CalibrationPair(click(origin + 100), hit(origin + 500)), CalibrationPair(click(origin + 100), hit(origin + 700)))
    }
    check(AudioCalibration.fromTrials(ambiguous) == null)
}

private fun checkScoring() {
    val release = listOf(click(100), event(1000, 0.11, 0.69), click(2000))
    val contact = listOf(hit(480), hit(1430), event(2460, 0.78, 0.08))
    val profile = checkNotNull(AudioCalibration.create(release, contact))
    check(AudioCalibration.create(release, release) == null)
    check(AudioCalibration.create(release, contact.take(2)) == null)
    check(AudioCalibration.create(release, contact + hit(4000)) == null)
    check(AudioCalibration.create(release, listOf(hit(110), hit(1430), hit(2460))) == null)
    check(AudioCalibration.create(release, listOf(hit(480), hit(1430), noise(2460))) == null)
    check(profile.classify(noise(5000)) == null)
    val detector = ImpactPairDetector(profile)
    check(detector.accept(hit(3000)) == null)
    check(detector.accept(click(3600)) == null)
    check(detector.accept(click(3640)) == null) // machine echo must not replace release
    check(detector.accept(hit(3680)) == null) // too soon
    check(detector.accept(click(3800)) == null) // competing machine-like impulse
    check(detector.accept(noise(4000)) == null)
    check(detector.accept(hit(4050))?.delayMs == 450)
    check(detector.accept(hit(4090)) == null)
    check(detector.takeUnpairedClick(4900 * NANOS_PER_MS) == null)
    check(detector.accept(click(5000)) == null)
    check(detector.takeUnpairedClick(5640 * NANOS_PER_MS) == null) // exact upper boundary
    check(detector.takeUnpairedClick(5641 * NANOS_PER_MS) == 5000 * NANOS_PER_MS)
    check(detector.takeUnpairedClick(5700 * NANOS_PER_MS) == null)
    check(detector.accept(hit(5750)) == null)
    val weakClick = event(6000, 0.17, 0.66)
    check(profile.classify(weakClick) == ImpactKind.MACHINE)
    check(!profile.isStrongMachine(weakClick))
    check(detector.accept(weakClick) == null)
    check(detector.takeUnpairedClick(6700 * NANOS_PER_MS) == null)
    val ringingClick = event(7000, 0.09, 0.71, tail = 0.13)
    check(profile.classify(ringingClick) == ImpactKind.MACHINE)
    check(!profile.isStrongMachine(ringingClick))
    check(detector.accept(ringingClick) == null)
    check(detector.takeUnpairedClick(7700 * NANOS_PER_MS) == null)
}

private fun checkReadyRelease() {
    val ready: (Long) -> Boolean = { time -> time == 4000 * NANOS_PER_MS }
    val trial = CalibrationTrial(ready)
    trial.accept(click(3800))
    trial.accept(click(4000))
    trial.accept(hit(4400))
    check(trial.finishThrough(5600 * NANOS_PER_MS, Long.MAX_VALUE) == listOf(CalibrationPair(click(4000), hit(4400))))

    val calibration = checkNotNull(AudioCalibration.create(
        listOf(click(100), click(1000), click(2000)),
        listOf(hit(500), hit(1400), hit(2400)),
    ))
    val detector = ImpactPairDetector(calibration, ready)
    check(detector.accept(click(3800)) == null)
    check(detector.accept(click(4000)) == null)
    check(detector.accept(hit(4400)) == ImpactPair(4000 * NANOS_PER_MS, 4400 * NANOS_PER_MS))
    check(detector.accept(click(5000)) == null)
    check(detector.takeUnpairedClick(6000 * NANOS_PER_MS) == null)
}
