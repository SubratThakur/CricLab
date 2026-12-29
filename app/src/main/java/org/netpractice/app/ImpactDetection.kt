package org.netpractice.app

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

internal enum class ImpactKind { MACHINE, BAT }

internal data class ImpactSample(
    val timeNanos: Long,
    val lowShare: Double,
    val highShare: Double,
    val tailShare: Double,
) {
    fun distance(other: ImpactSample): Double {
        val low = (lowShare - other.lowShare) / 0.18
        val high = (highShare - other.highShare) / 0.18
        val tail = (tailShare - other.tailShare) / 0.22
        return sqrt(low * low + high * high + tail * tail)
    }
}

internal data class ImpactPair(val machineTimeNanos: Long, val batTimeNanos: Long) {
    val delayMs: Int get() = ((batTimeNanos - machineTimeNanos) / NANOS_PER_MS).toInt()
}

internal const val NANOS_PER_MS = 1_000_000L
private const val MIN_TRAVEL_MS = 100
private const val MAX_TRAVEL_MS = 1_500
private const val PAIR_REFRACTORY_MS = 220L
internal const val CALIBRATION_TRIAL_COUNT = 3
private const val MAX_CALIBRATION_IMPULSES = 8
private const val MAX_CALIBRATION_DELAY_SPREAD_MS = 170
private const val CALIBRATION_AMBIGUITY_MARGIN = 0.35
private const val ECHO_TOLERANCE_NANOS = 75 * NANOS_PER_MS

internal data class CalibrationPair(val release: ImpactSample, val contact: ImpactSample) {
    val delayMs: Int get() = ((contact.timeNanos - release.timeNanos) / NANOS_PER_MS).toInt()
}

internal class AudioCalibration private constructor(
    private val machine: Profile,
    private val bat: Profile,
    private val firstDelayMs: Int,
    private val lastDelayMs: Int,
    val travelNanos: Long,
) {
    private data class Profile(val center: ImpactSample, val radius: Double)
    private data class Fit(val score: Double, val pairs: List<CalibrationPair>, val calibration: AudioCalibration)

    fun classify(sample: ImpactSample): ImpactKind? {
        val machineDistance = sample.distance(machine.center)
        val batDistance = sample.distance(bat.center)
        return when {
            machineDistance <= machine.radius && machineDistance + 0.32 < batDistance -> ImpactKind.MACHINE
            batDistance <= bat.radius && batDistance + 0.32 < machineDistance -> ImpactKind.BAT
            else -> null
        }
    }

    fun acceptsDelay(delayNanos: Long): Boolean =
        delayNanos in firstDelayMs * NANOS_PER_MS..lastDelayMs * NANOS_PER_MS

    fun isTooLate(delayNanos: Long): Boolean = delayNanos > lastDelayMs * NANOS_PER_MS

    fun isStrongMachine(sample: ImpactSample): Boolean {
        val distance = sample.distance(machine.center)
        // A click alone needs closer agreement because no contact corroborates it.
        return distance <= machine.radius * 0.60 && distance + 0.50 < sample.distance(bat.center)
    }

    companion object {
        fun fromTrials(trials: List<List<CalibrationPair>>): AudioCalibration? {
            if (trials.size != CALIBRATION_TRIAL_COUNT) return null
            var bestScore = Double.POSITIVE_INFINITY
            val contenders = mutableListOf<Fit>()
            for (first in trials[0]) for (second in trials[1]) {
                val difference = difference(first, second) ?: continue
                for (third in trials[2]) {
                    val secondDifference = difference(first, third) ?: continue
                    val thirdDifference = difference(second, third) ?: continue
                    val score = difference + secondDifference + thirdDifference
                    if (score > bestScore + CALIBRATION_AMBIGUITY_MARGIN) continue
                    val pairs = listOf(first, second, third)
                    val calibration = create(pairs.map { it.release }, pairs.map { it.contact }) ?: continue
                    if (score < bestScore) bestScore = score
                    contenders.add(Fit(score, pairs, calibration))
                }
            }
            val best = contenders.minByOrNull { it.score } ?: return null
            val ambiguous = contenders.any { fit ->
                fit.score <= bestScore + CALIBRATION_AMBIGUITY_MARGIN &&
                    best.pairs.zip(fit.pairs).any { (a, b) ->
                        abs(a.release.timeNanos - b.release.timeNanos) > ECHO_TOLERANCE_NANOS ||
                            abs(a.contact.timeNanos - b.contact.timeNanos) > ECHO_TOLERANCE_NANOS
                    }
            }
            return best.calibration.takeUnless { ambiguous }
        }

        private fun difference(first: CalibrationPair, second: CalibrationPair): Double? {
            val delay = abs(first.delayMs - second.delayMs)
            if (delay > MAX_CALIBRATION_DELAY_SPREAD_MS) return null
            val release = first.release.distance(second.release)
            val contact = first.contact.distance(second.contact)
            if (release > 1.35 || contact > 1.35) return null
            return release + contact + delay.toDouble() / MAX_CALIBRATION_DELAY_SPREAD_MS
        }

        fun create(machine: List<ImpactSample>, bat: List<ImpactSample>): AudioCalibration? {
            if (machine.size != CALIBRATION_TRIAL_COUNT || bat.size != CALIBRATION_TRIAL_COUNT) return null
            val machineProfile = profile(machine) ?: return null
            val batProfile = profile(bat) ?: return null
            if (machineProfile.center.distance(batProfile.center) <
                max(machineProfile.radius, batProfile.radius) + 0.45) return null

            val delays = machine.zip(bat) { release, contact -> ImpactPair(release.timeNanos, contact.timeNanos).delayMs }
            if (delays.any { it !in MIN_TRAVEL_MS..MAX_TRAVEL_MS }) return null
            val sorted = delays.sorted()
            val margin = max(180, sorted[1] / 3)
            if (sorted[2] - sorted[0] > margin * 2) return null
            val calibration = AudioCalibration(
                machineProfile,
                batProfile,
                (sorted[0] - margin).coerceAtLeast(MIN_TRAVEL_MS),
                (sorted[2] + margin).coerceAtMost(MAX_TRAVEL_MS),
                machine.zip(bat) { release, contact -> contact.timeNanos - release.timeNanos }.sorted()[1],
            )
            return calibration.takeIf {
                machine.all { sample -> it.classify(sample) == ImpactKind.MACHINE } &&
                    bat.all { sample -> it.classify(sample) == ImpactKind.BAT }
            }
        }

        private fun profile(samples: List<ImpactSample>): Profile? {
            val center = ImpactSample(
                0,
                samples.map { it.lowShare }.sorted()[1],
                samples.map { it.highShare }.sorted()[1],
                samples.map { it.tailShare }.sorted()[1],
            )
            val spread = samples.maxOf { it.distance(center) }
            if (spread > 0.90) return null
            return Profile(center, (spread * 1.3 + 0.25).coerceIn(0.58, 1.20))
        }
    }
}

/** Collect competing sounds within a trial so calibration can compare all three deliveries. */
internal class CalibrationTrial(
    private val readyAtRelease: (Long) -> Boolean = { true },
) {
    private data class Event(val sample: ImpactSample, val ready: Boolean)

    private val events = mutableListOf<Event>()
    private var crowded = false

    fun accept(sample: ImpactSample) {
        val ready = readyAtRelease(sample.timeNanos)
        val first = events.firstOrNull()?.sample?.timeNanos
        if (first == null && !ready) return
        if (first != null && sample.timeNanos - first > MAX_TRAVEL_MS * NANOS_PER_MS) return
        if (events.lastOrNull()?.let { sample.timeNanos <= it.sample.timeNanos } == true) return
        if (events.size < MAX_CALIBRATION_IMPULSES) {
            events.add(Event(sample, ready))
        } else {
            crowded = true
        }
    }

    fun finishThrough(timeNanos: Long, deadlineNanos: Long): List<CalibrationPair>? {
        val first = events.firstOrNull()?.sample?.timeNanos
        val end = first?.let { minOf(it + MAX_TRAVEL_MS * NANOS_PER_MS, deadlineNanos) } ?: deadlineNanos
        if (timeNanos <= end) return null
        if (crowded) return emptyList()
        return buildList {
            for ((index, event) in events.withIndex()) {
                if (!event.ready) continue
                val release = event.sample
                for (contactIndex in index + 1 until events.size) {
                    val contact = events[contactIndex].sample
                    val delay = contact.timeNanos - release.timeNanos
                    if (delay >= MIN_TRAVEL_MS * NANOS_PER_MS && release.distance(contact) >= 0.9) {
                        add(CalibrationPair(release, contact))
                    }
                }
            }
        }
    }
}

internal class ImpactPairDetector(
    private val calibration: AudioCalibration,
    private val readyAtRelease: (Long) -> Boolean = { true },
) {
    private var release: ImpactSample? = null
    private var latestContactNanos: Long? = null
    private var lastSampleNanos: Long? = null

    /** Call once all impulses starting before this timestamp have been analyzed. */
    fun takeUnpairedClick(timeNanos: Long): Long? {
        val pending = release ?: return null
        if (!calibration.isTooLate(timeNanos - pending.timeNanos)) return null
        release = null
        return pending.timeNanos.takeIf { calibration.isStrongMachine(pending) }
    }

    fun accept(sample: ImpactSample): ImpactPair? {
        val now = sample.timeNanos
        if (lastSampleNanos?.let { now <= it } == true) return null
        lastSampleNanos = now
        val lastContact = latestContactNanos
        if (lastContact != null && now - lastContact < PAIR_REFRACTORY_MS * NANOS_PER_MS) return null

        when (calibration.classify(sample)) {
            ImpactKind.MACHINE -> {
                // Keep the first release while its contact window is open. Echoes or
                // other machine-like transients must not move the timing reference.
                val pending = release
                if ((pending == null || calibration.isTooLate(now - pending.timeNanos)) && readyAtRelease(now)) {
                    release = sample
                }
            }
            ImpactKind.BAT -> {
                val pending = release ?: return null
                if (calibration.acceptsDelay(now - pending.timeNanos)) {
                    release = null
                    latestContactNanos = now
                    return ImpactPair(pending.timeNanos, now)
                }
            }
            null -> Unit
        }
        return null
    }
}

/**
 * Finds fast, isolated onsets in 16 kHz mono PCM. Only a few feature sums survive each
 * frame. Continuous loud audio, clipping and low-contrast peaks are rejected.
 */
internal class ImpulseDetector {
    private data class Candidate(
        val timeNanos: Long,
        val backgroundPower: Double,
        val backgroundLowPower: Double,
        val backgroundMidPower: Double,
        val backgroundHighPower: Double,
        var frameCount: Int = 0,
        var earlyPower: Double = 0.0,
        var latePower: Double = 0.0,
        var lowPower: Double = 0.0,
        var midPower: Double = 0.0,
        var highPower: Double = 0.0,
        var peak: Int = 0,
        var clipped: Int = 0,
    )

    private var nextSampleNanos: Long? = null
    private var previousRms = 0.0
    private var backgroundRms = 24.0
    private var backgroundLowPower = 0.0
    private var backgroundMidPower = 0.0
    private var backgroundHighPower = 0.0
    private var observedFrames = 0
    private var quietFrames = 0
    private var candidate: Candidate? = null

    private var samplesInFrame = 0
    private var frameNanos = 0L
    private var power = 0.0
    private var lowPower = 0.0
    private var midPower = 0.0
    private var highPower = 0.0
    private var peak = 0
    private var clipped = 0
    private var dc = 0.0
    private var slow = 0.0
    private var fast = 0.0

    fun accept(pcm: ShortArray, count: Int, firstSampleNanos: Long, onImpulse: (ImpactSample) -> Unit) {
        require(count in 0..pcm.size)
        if (count == 0) return
        // Never combine an incomplete window with samples from a restarted or interrupted stream.
        val expected = nextSampleNanos
        if (expected != null && abs(firstSampleNanos - expected) > NANOS_PER_SAMPLE) reset()
        nextSampleNanos = firstSampleNanos + count * NANOS_PER_SAMPLE
        for (index in 0 until count) {
            if (samplesInFrame == 0) frameNanos = firstSampleNanos + index * NANOS_PER_SAMPLE
            val input = pcm[index].toDouble()
            dc += (input - dc) * 0.02
            val signal = input - dc
            slow += (signal - slow) * 0.17
            fast += (signal - fast) * 0.53
            val mid = fast - slow
            val high = signal - fast
            power += signal * signal
            lowPower += slow * slow
            midPower += mid * mid
            highPower += high * high
            peak = max(peak, abs(signal).toInt())
            if (abs(input) >= 32_000) clipped++
            samplesInFrame++
            if (samplesInFrame == FRAME_SAMPLES) {
                finishFrame()?.let(onImpulse)
                samplesInFrame = 0
                power = 0.0
                lowPower = 0.0
                midPower = 0.0
                highPower = 0.0
                peak = 0
                clipped = 0
            }
        }
    }

    private fun reset() {
        previousRms = 0.0
        backgroundRms = 24.0
        backgroundLowPower = 0.0
        backgroundMidPower = 0.0
        backgroundHighPower = 0.0
        observedFrames = 0
        quietFrames = 0
        candidate = null
        samplesInFrame = 0
        power = 0.0
        lowPower = 0.0
        midPower = 0.0
        highPower = 0.0
        peak = 0
        clipped = 0
        dc = 0.0
        slow = 0.0
        fast = 0.0
    }

    private fun finishFrame(): ImpactSample? {
        val rms = sqrt(power / FRAME_SAMPLES)
        observedFrames++
        if (quietFrames > 0) quietFrames--

        val active = candidate ?: if (
            observedFrames > WARMUP_FRAMES && quietFrames == 0 &&
            rms >= max(80.0, backgroundRms * 2.65) && rms >= previousRms * 1.55 &&
            peak >= backgroundRms * 5.0
        ) {
            Candidate(
                frameNanos, backgroundRms * backgroundRms * FRAME_SAMPLES,
                backgroundLowPower, backgroundMidPower, backgroundHighPower,
            ).also { candidate = it }
        } else null

        previousRms = rms
        if (active == null) {
            updateBackground(rms)
            return null
        }
        if (active.frameCount < EARLY_FRAMES) active.earlyPower += power else active.latePower += power
        active.frameCount++
        active.lowPower += lowPower
        active.midPower += midPower
        active.highPower += highPower
        active.peak = max(active.peak, peak)
        active.clipped += clipped
        if (active.frameCount < IMPULSE_FRAMES) return null
        candidate = null
        quietFrames = 4
        return characterize(active)
    }

    private fun updateBackground(rms: Double) {
        // Rise slowly so a single stray peak cannot desensitize subsequent deliveries.
        val weight = when {
            observedFrames <= WARMUP_FRAMES -> 0.2
            rms < backgroundRms -> 0.08
            else -> 0.025
        }
        val limited = if (observedFrames <= WARMUP_FRAMES) rms else rms.coerceAtMost(backgroundRms * 2 + 20)
        backgroundRms = (backgroundRms + (limited - backgroundRms) * weight).coerceAtLeast(8.0)
        val powerScale = if (rms > limited) (limited / rms) * (limited / rms) else 1.0
        backgroundLowPower += (lowPower * powerScale - backgroundLowPower) * weight
        backgroundMidPower += (midPower * powerScale - backgroundMidPower) * weight
        backgroundHighPower += (highPower * powerScale - backgroundHighPower) * weight
    }

    private fun characterize(active: Candidate): ImpactSample? {
        val early = active.earlyPower
        val late = active.latePower
        val count = IMPULSE_FRAMES * FRAME_SAMPLES
        val earlySignal = early - active.backgroundPower * EARLY_FRAMES
        val lateSignal = (late - active.backgroundPower * (IMPULSE_FRAMES - EARLY_FRAMES)).coerceAtLeast(0.0)
        if (earlySignal < active.backgroundPower * EARLY_FRAMES * 2.4 ||
            earlySignal < lateSignal * 1.55 ||
            active.peak * active.peak.toDouble() < (early + late) / count * 6 || active.clipped > count / 20
        ) return null

        val low = (active.lowPower - active.backgroundLowPower * IMPULSE_FRAMES).coerceAtLeast(0.0)
        val mid = (active.midPower - active.backgroundMidPower * IMPULSE_FRAMES).coerceAtLeast(0.0)
        val high = (active.highPower - active.backgroundHighPower * IMPULSE_FRAMES).coerceAtLeast(0.0)
        val bands = low + mid + high
        if (bands <= 0) return null
        return ImpactSample(active.timeNanos, low / bands, high / bands, lateSignal / (earlySignal + lateSignal))
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val NANOS_PER_SAMPLE = 1_000_000_000L / SAMPLE_RATE
        const val LOOKBACK_NANOS = 40 * NANOS_PER_MS
        private const val FRAME_SAMPLES = SAMPLE_RATE / 200 // 5 ms
        private const val EARLY_FRAMES = 3
        private const val IMPULSE_FRAMES = 8
        private const val WARMUP_FRAMES = 12
    }
}
