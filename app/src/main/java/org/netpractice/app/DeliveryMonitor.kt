package org.netpractice.app

import android.view.TextureView

/** All callbacks run on main. A new calibration learns only from this camera position and session. */
internal class DeliveryMonitor(
    preview: TextureView,
    private val gate: DeliveryGate,
    private val onStatus: (String, String) -> Unit,
    private val onFailure: (String) -> Unit,
    private val onMark: (Long, Long?) -> Unit,
    private val humanBowler: Boolean = false,
    wicket: Wicket? = null,
    private val log: DiagnosticLog? = null,
    private val onTrialDelivery: () -> Unit,
) : AudioMonitor.Listener {
    private var stanceText = "Preparing camera"
    private var audioText = if (humanBowler) "Waiting for stance" else "Mic starts after stance setup"
    private var inStance = false
    private var lastObservation = false
    private var audioStarted = false
    private var micReady = false
    private var sampling = false
    private var calibrated = false
    var travelNanos = 0L
        private set
    private var closed = false
    private val trials = mutableListOf<List<CalibrationPair>>()
    private val microphone = AudioMonitor(this, gate::inStanceAt)
    private val stance = StanceMonitor(preview, {
        stanceText = it
        onStatus(stanceText, audioText)
    }, { timeNanos, observed, ready ->
        // Both status lines should hold together through a momentary occlusion.
        // Trigger eligibility always uses the original, unsmoothed observation.
        gate.stanceChanged(timeNanos, observed)
        val changed = inStance != ready
        inStance = ready
        if (ready && !humanBowler && !audioStarted) {
            audioStarted = true
            microphone.start()
        }
        if (lastObservation != observed) {
            lastObservation = observed
            log?.log(if (observed) DiagnosticEvent.STANCE_SEEN else DiagnosticEvent.STANCE_NOT_SEEN, nanos = timeNanos)
        }
        if (changed) update()
    }, onFailure, wicket, if (humanBowler) ::onSwing else null)

    fun start() = stance.start()

    // Keep microphone trials and timing calibration across a framing change.
    fun align(wicket: Wicket?) = stance.align(wicket)
    fun framing(active: Boolean, wicket: Wicket?) = stance.framing(active, wicket)

    fun close() {
        if (closed) return
        closed = true
        gate.stanceChanged(System.nanoTime(), false)
        stance.close()
        microphone.close()
        trials.clear()
    }

    private fun update(retry: Boolean = false) {
        if (closed) return
        audioText = when {
            humanBowler -> if (inStance) "Watching for a swing" else "Waiting for stance"
            !audioStarted -> "Mic starts after stance setup"
            !micReady -> "Opening mic…"
            !inStance -> "Waiting for stance"
            calibrated -> "Listening for click + hit"
            else -> {
                if (!sampling) {
                    sampling = true
                    microphone.sampleTrial()
                }
                val prompt = if (retry) "Play another clear delivery" else "Play a delivery"
                "$prompt · ${trials.size + 1} of $CALIBRATION_TRIAL_COUNT"
            }
        }
        onStatus(stanceText, audioText)
    }

    private fun onSwing(releaseNanos: Long, estimateNanos: Long) {
        travelNanos = estimateNanos - releaseNanos
        onMark(releaseNanos, null)
    }

    override fun onAudioReady() {
        log?.log(DiagnosticEvent.MIC_READY)
        micReady = true
        update()
    }

    override fun onAudioFailed(message: String) = onFailure(message)

    override fun onCalibrationTrial(pairs: List<CalibrationPair>) {
        sampling = false
        log?.log(DiagnosticEvent.MIC_TRIAL, if (pairs.isEmpty()) "No clear click and hit" else "${pairs.size} possible pairs")
        if (pairs.isEmpty()) {
            update(retry = true)
            return
        }
        onTrialDelivery()
        trials.add(pairs)
        if (trials.size == CALIBRATION_TRIAL_COUNT) {
            val profile = AudioCalibration.fromTrials(trials)
            if (profile == null) {
                trials.removeAt(0)
                update(retry = true)
                return
            }
            travelNanos = profile.travelNanos
            log?.log(DiagnosticEvent.CALIBRATION, "Machine ready. Travel ${travelNanos / NANOS_PER_MS} ms")
            trials.clear()
            calibrated = true
            microphone.useCalibration(profile)
        }
        update()
    }

    override fun onImpact(pair: ImpactPair) = onMark(pair.machineTimeNanos, pair.batTimeNanos)
    override fun onUnpairedClick(machineTimeNanos: Long) = onMark(machineTimeNanos, null)
}
