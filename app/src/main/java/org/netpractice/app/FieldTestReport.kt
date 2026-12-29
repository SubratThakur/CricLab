package org.netpractice.app

import kotlin.math.abs

internal const val FIELD_TEST_WINDOW_MS = 1_250L
internal val fieldTestShots: List<String> get() = matchStrokes

internal data class FieldTestSetup(val epochMillis: Long, val device: String, val requestedFps: Int?, val deliverySource: String)
internal data class FieldTestPrediction(val shot: String?)
internal data class FieldTestObservation(val number: Int, val atNanos: Long, val expected: String?)
internal enum class FieldTestOutcome(val code: String, val recorded: Boolean) {
    SAVED("saved", true), RECOVERED("recovered", true), FAILED("failed", false), UNFINISHED("unfinished", false)
}

internal data class FieldTestAttempt(
    val clip: String, val eventNanos: Long, val triggeredNanos: Long, val savedAtNanos: Long?,
    val source: String, val outcome: FieldTestOutcome
) {
    val saveLatencyMs get() = savedAtNanos?.let { (it - triggeredNanos) / NANOS_PER_MS }
}

internal enum class FieldTestShotResult(val code: String) {
    UNREVIEWED("expected_shot_missing"), PENDING("awaiting_analysis"), UNCLASSIFIED("unclassified"),
    CORRECT("correct"), INCORRECT("incorrect")
}

internal data class FieldTestDelivery(
    val observation: FieldTestObservation, val clips: List<FieldTestAttempt>, val prediction: FieldTestPrediction?
) {
    val primary get() = clips.firstOrNull()
    val shotResult: FieldTestShotResult? get() = when {
        primary == null -> null
        observation.expected == null -> FieldTestShotResult.UNREVIEWED
        prediction == null -> FieldTestShotResult.PENDING
        prediction.shot == null -> FieldTestShotResult.UNCLASSIFIED
        prediction.shot == observation.expected -> FieldTestShotResult.CORRECT
        else -> FieldTestShotResult.INCORRECT
    }

    fun eventOffsetMs(attempt: FieldTestAttempt) = (attempt.eventNanos - observation.atNanos) / NANOS_PER_MS
    fun triggerDelayMs(attempt: FieldTestAttempt) = (attempt.triggeredNanos - observation.atNanos) / NANOS_PER_MS
}

internal data class FieldTestReport(
    val setup: FieldTestSetup, val originNanos: Long, val deliveries: List<FieldTestDelivery>,
    val unpaired: List<FieldTestAttempt>, val unsuccessful: List<FieldTestAttempt>,
    val predictions: Map<String, FieldTestPrediction>
) {
    val missed = deliveries.count { it.primary == null }
    val matched = deliveries.size - missed
    val duplicates = deliveries.sumOf { (it.clips.size - 1).coerceAtLeast(0) }
    val correct = deliveries.count { it.shotResult == FieldTestShotResult.CORRECT }
    val incorrect = deliveries.count { it.shotResult == FieldTestShotResult.INCORRECT }
    val unreviewed = deliveries.count { it.observation.expected == null }
    val awaitingAnalysis = deliveries.count { it.primary != null && it.prediction == null }
    val unclassified = deliveries.count { it.prediction != null && it.prediction.shot == null }
    private val triggerDelays = deliveries.mapNotNull { delivery -> delivery.primary?.let(delivery::triggerDelayMs) }
    private val saveLatencies = deliveries.mapNotNull { it.primary?.saveLatencyMs }
    val medianTriggerDelayMs = triggerDelays.median()
    val medianSaveLatencyMs = saveLatencies.median()

    fun sessionMs(atNanos: Long) = (atNanos - originNanos) / NANOS_PER_MS

    fun csv(): String = buildString {
        fun row(vararg values: Any?) {
            append(List(18) { csvValue(values.getOrNull(it)) }.joinToString(","))
            append("\r\n")
        }
        row("row_type", "metric", "value", "delivery", "observer_ms", "expected_shot", "clip", "source",
            "capture_status", "event_ms", "trigger_ms", "save_ms", "event_offset_ms", "trigger_delay_ms",
            "save_latency_ms", "prediction_status", "predicted_shot", "shot_result")
        row("summary", "session_start_epoch_ms", setup.epochMillis)
        row("summary", "device", setup.device)
        row("summary", "requested_fps", setup.requestedFps)
        row("summary", "delivery_source", setup.deliverySource)
        row("summary", "match_window_ms", FIELD_TEST_WINDOW_MS)
        row("summary", "observed", deliveries.size)
        row("summary", "matched", matched)
        row("summary", "missed", missed)
        row("summary", "duplicate_clips", duplicates)
        row("summary", "unpaired_clips", unpaired.size)
        row("summary", "failed_attempts", unsuccessful.count { it.outcome == FieldTestOutcome.FAILED })
        row("summary", "unfinished_attempts", unsuccessful.count { it.outcome == FieldTestOutcome.UNFINISHED })
        row("summary", "correct_shots", correct)
        row("summary", "incorrect_shots", incorrect)
        row("summary", "observations_missing_shot_label", unreviewed)
        row("summary", "matched_awaiting_analysis", awaitingAnalysis)
        row("summary", "matched_unclassified", unclassified)
        row("summary", "trigger_delay_median_ms", medianTriggerDelayMs)
        row("summary", "trigger_delay_max_ms", triggerDelays.maxOrNull())
        row("summary", "save_latency_median_ms", medianSaveLatencyMs)
        row("summary", "save_latency_max_ms", saveLatencies.maxOrNull())

        fun capture(type: String, clip: FieldTestAttempt, delivery: FieldTestDelivery? = null) {
            val prediction = predictions[clip.clip].takeIf { clip.outcome.recorded }
            val predictionStatus = when {
                !clip.outcome.recorded -> null
                prediction == null -> "awaiting_analysis"
                prediction.shot == null -> "unclassified"
                else -> "classified"
            }
            val observation = delivery?.observation
            row(type, null, null, observation?.number, observation?.let { sessionMs(it.atNanos) },
                observation?.expected, clip.clip, clip.source, clip.outcome.code, sessionMs(clip.eventNanos),
                sessionMs(clip.triggeredNanos), clip.savedAtNanos?.let(::sessionMs), delivery?.eventOffsetMs(clip),
                delivery?.triggerDelayMs(clip), clip.saveLatencyMs, predictionStatus, prediction?.shot,
                delivery?.shotResult?.code.takeIf { type == "matched_delivery" })
        }

        deliveries.forEach { delivery ->
            if (delivery.clips.isEmpty()) {
                val observation = delivery.observation
                row("missed_delivery", null, null, observation.number, sessionMs(observation.atNanos), observation.expected)
            }
            delivery.clips.forEachIndexed { index, clip ->
                capture(if (index == 0) "matched_delivery" else "duplicate_clip", clip, delivery)
            }
        }
        unpaired.forEach { capture("unpaired_clip", it) }
        unsuccessful.forEach { capture("unsuccessful_attempt", it) }
    }
}

/** Use the closest observer mark for each clip. A second clip cannot fill a farther marker's gap. */
internal fun fieldTestReport(
    setup: FieldTestSetup, originNanos: Long, observations: List<FieldTestObservation>,
    attempts: List<FieldTestAttempt>, predictions: Map<String, FieldTestPrediction>
): FieldTestReport {
    val marks = observations.sortedWith(compareBy(FieldTestObservation::atNanos, FieldTestObservation::number))
    val nearest = mutableMapOf<Int, MutableList<FieldTestAttempt>>()
    val unpaired = mutableListOf<FieldTestAttempt>()
    val unsuccessful = mutableListOf<FieldTestAttempt>()
    for (attempt in attempts.sortedWith(compareBy(FieldTestAttempt::triggeredNanos, FieldTestAttempt::clip))) {
        if (!attempt.outcome.recorded) {
            unsuccessful.add(attempt)
            continue
        }
        val position = marks.binarySearchBy(attempt.eventNanos, selector = FieldTestObservation::atNanos)
        val index = if (position >= 0) position else -position - 1
        val closest = listOfNotNull(marks.getOrNull(index - 1), marks.getOrNull(index))
            .minByOrNull { abs(it.atNanos - attempt.eventNanos) }
        if (closest != null && abs(closest.atNanos - attempt.eventNanos) <= FIELD_TEST_WINDOW_MS * NANOS_PER_MS) {
            nearest.getOrPut(closest.number, ::mutableListOf).add(attempt)
        } else unpaired.add(attempt)
    }
    val deliveries = observations.map { observation ->
        val clips = nearest[observation.number].orEmpty().sortedBy { abs(it.eventNanos - observation.atNanos) }
        FieldTestDelivery(observation, clips, clips.firstOrNull()?.let { predictions[it.clip] })
    }
    return FieldTestReport(setup, originNanos, deliveries, unpaired, unsuccessful, predictions)
}

private fun List<Long>.median(): Long? {
    if (isEmpty()) return null
    val ordered = sorted()
    val middle = size / 2
    return if (size % 2 == 0) (ordered[middle - 1] + ordered[middle]) / 2 else ordered[middle]
}

private fun csvValue(value: Any?): String {
    val text = value?.toString().orEmpty()
    if (value is Number || text.isEmpty()) return text
    val safe = if (text.trimStart().firstOrNull() in listOf('=', '+', '-', '@')) "'$text" else text
    return "\"${safe.replace("\"", "\"\"")}\""
}
